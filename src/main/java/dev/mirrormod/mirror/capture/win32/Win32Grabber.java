package dev.mirrormod.mirror.capture.win32;

import java.nio.ByteOrder;
import java.nio.IntBuffer;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import dev.mirrormod.mirror.capture.CaptureLog;
import dev.mirrormod.mirror.capture.CropMath;
import dev.mirrormod.mirror.capture.DpiCrop;
import dev.mirrormod.mirror.capture.GrabResult;
import dev.mirrormod.mirror.capture.Grabber;
import dev.mirrormod.mirror.capture.PixelRect;
import dev.mirrormod.mirror.capture.WindowInfo;

/**
 * Captures one window with {@code PrintWindow(PW_RENDERFULLCONTENT)} into a 32-bit top-down DIB section that is reused
 * until the window's size changes, and hands its bits (BGRA, alpha undefined) straight to the capture loop's packing
 * pass, cropped to the visible frame ({@link CropMath}).
 *
 * <p>All calls happen on the session's capture thread (the memory DC belongs to the thread that created it). At the
 * first grab that thread is made per-monitor-v2 DPI aware, and the process's timer resolution is raised to 1 ms
 * ({@code timeBeginPeriod}, undone in {@link #close()}): the capture loop paces itself with {@code LockSupport.parkNanos},
 * which on Windows waits in whole timer ticks, 15.6 ms by default, and would turn 30 fps into uneven 21 to 28 fps.
 *
 * <p>Rules per grab: the window is gone ({@code !IsWindow}) or its handle now belongs to another process: closed;
 * minimized ({@code IsIconic}) or hidden ({@code !IsWindowVisible}, as apps that close to the tray do): paused, the
 * last frame stays; {@code PrintWindow} returns 0: failed, retried. A window drawn at a DPI other than its monitor's is
 * cropped as {@link DpiCrop} describes.
 */
final class Win32Grabber implements Grabber {
	private static final int TIMER_PERIOD_MS = 1;

	private final Win32Api api;
	private final long hwnd;
	private final long processId;
	private final CaptureLog log = new CaptureLog();
	private final int[] windowRect = new int[4];
	private final int[] dpiX = new int[1];
	private final int[] dpiY = new int[1];
	private final PointerByReference bitsOut = new PointerByReference();
	private final Memory bitmapInfo = new Memory(Win32Api.BITMAPINFO_SIZE);

	private boolean threadPrepared;
	private boolean timerRaised;
	private long memoryDc;
	private long originalBitmap;
	private long dib;
	private int dibWidth;
	private int dibHeight;
	private IntBuffer dibPixels;
	/** The DPI pair the bitmap was last filled with {@link DpiCrop#SENTINEL} for; 0 when it was not. */
	private long sentinelDpis;
	private boolean ownDpiLogged;

	Win32Grabber(Win32Api api, WindowInfo window) {
		this.api = api;
		this.hwnd = window.handle();
		this.processId = window.processId();
	}

	@Override
	public GrabResult grab() {
		if (!threadPrepared) {
			prepareThread();
		}
		if (!api.user32.IsWindow(hwnd)) {
			return GrabResult.CLOSED;
		}
		int[] pid = {0};
		if (api.user32.GetWindowThreadProcessId(hwnd, pid) == 0
				|| (processId != 0 && Integer.toUnsignedLong(pid[0]) != processId)) {
			// Handles are reused: a different process behind the same HWND means our window is gone.
			return GrabResult.CLOSED;
		}
		if (api.user32.IsIconic(hwnd) || !api.user32.IsWindowVisible(hwnd)) {
			// PrintWindow would give black or stale content (Chromium stops drawing hidden windows).
			return GrabResult.MINIMIZED;
		}
		if (!api.user32.GetWindowRect(hwnd, windowRect)) {
			return new GrabResult.Failed("GetWindowRect failed");
		}
		PixelRect window = PixelRect.ofEdges(windowRect[0], windowRect[1], windowRect[2], windowRect[3]);
		if (window.isEmpty()) {
			return new GrabResult.Failed("window has no area");
		}
		PixelRect crop = CropMath.visibleCrop(window, extendedFrameBounds(api, hwnd));

		int windowDpi = api.user32.GetDpiForWindow(hwnd);
		int monitorDpi = monitorDpi();
		int ownWidth = window.width();
		int ownHeight = window.height();
		boolean dpiScaled = false;
		if (DpiCrop.differs(windowDpi, monitorDpi)) {
			ownWidth = Math.max(1, DpiCrop.scaled(window.width(), windowDpi, monitorDpi));
			ownHeight = Math.max(1, DpiCrop.scaled(window.height(), windowDpi, monitorDpi));
			dpiScaled = ownWidth != window.width() || ownHeight != window.height();
		}
		int bitmapWidth = Math.max(window.width(), ownWidth);
		int bitmapHeight = Math.max(window.height(), ownHeight);
		GrabResult.Failed bitmapFailure = ensureBitmap(bitmapWidth, bitmapHeight);
		if (bitmapFailure != null) {
			return bitmapFailure;
		}
		long dpis = ((long) windowDpi << 32) | monitorDpi;
		if (dpiScaled && sentinelDpis != dpis) {
			DpiCrop.fill(dibPixels, dibWidth * dibHeight);
			sentinelDpis = dpis;
		}
		if (!api.user32.PrintWindow(hwnd, memoryDc, Win32Api.PW_RENDERFULLCONTENT)) {
			return new GrabResult.Failed("PrintWindow returned 0");
		}
		// GDI may batch drawing calls: make sure it finished writing the DIB before we read its bits.
		api.gdi32.GdiFlush();
		if (dpiScaled) {
			boolean smaller = windowDpi < monitorDpi;
			boolean untouched = DpiCrop.bandUntouched(dibPixels, dibWidth, Math.min(window.width(), ownWidth),
					Math.min(window.height(), ownHeight), bitmapWidth, bitmapHeight);
			if (DpiCrop.drewOwnDpiPicture(smaller, untouched)) {
				crop = DpiCrop.scale(crop, windowDpi, monitorDpi, ownWidth, ownHeight);
				if (crop.isEmpty()) {
					return new GrabResult.Failed("window has no area at its own DPI");
				}
				if (!ownDpiLogged) {
					ownDpiLogged = true;
					CaptureLog.LOG.info("Mirror: the captured window draws at {} DPI on a {} DPI monitor; mirroring its"
							+ " {} × {} picture", windowDpi, monitorDpi, crop.width(), crop.height());
				}
			}
		}
		return new GrabResult.Picture(dibPixels, dibWidth, dibHeight, crop);
	}

	/** Once per capture thread: per-monitor-v2 DPI awareness and a 1 ms timer resolution for the loop's waits. */
	private void prepareThread() {
		threadPrepared = true;
		Win32Dpi.enterPerMonitorV2(api, log);
		timerRaised = api.winmm.timeBeginPeriod(TIMER_PERIOD_MS) == Win32Api.TIMERR_NOERROR;
		if (!timerRaised) {
			log.warnOnce("timeBeginPeriod", "Mirror: could not raise the timer resolution; capture pacing may be uneven",
					null);
		}
	}

	/** The effective DPI of the monitor the window is on, or -1 if Windows does not say. */
	private int monitorDpi() {
		long monitor = api.user32.MonitorFromWindow(hwnd, Win32Api.MONITOR_DEFAULTTONEAREST);
		if (monitor == 0 || api.shcore.GetDpiForMonitor(monitor, Win32Api.MDT_EFFECTIVE_DPI, dpiX, dpiY) != Win32Api.S_OK) {
			return -1;
		}
		return dpiX[0];
	}

	/** The memory DC, and a DIB of exactly {@code width x height} selected into it; {@code null} when ready. */
	private GrabResult.Failed ensureBitmap(int width, int height) {
		if (memoryDc == 0) {
			memoryDc = api.gdi32.CreateCompatibleDC(0);
			if (memoryDc == 0) {
				return new GrabResult.Failed("CreateCompatibleDC failed");
			}
		}
		if (dib != 0 && dibWidth == width && dibHeight == height) {
			return null;
		}
		releaseDib();
		bitmapInfo.clear();
		bitmapInfo.setInt(0, Win32Api.BITMAPINFOHEADER_SIZE); // biSize
		bitmapInfo.setInt(4, width);                          // biWidth
		bitmapInfo.setInt(8, -height);                        // biHeight < 0: top-down rows
		bitmapInfo.setShort(12, (short) 1);                   // biPlanes
		bitmapInfo.setShort(14, (short) 32);                  // biBitCount
		bitmapInfo.setInt(16, Win32Api.BI_RGB);               // biCompression; the rest stays 0
		long bitmap = api.gdi32.CreateDIBSection(memoryDc, bitmapInfo, Win32Api.DIB_RGB_COLORS, bitsOut, 0, 0);
		Pointer bits = bitsOut.getValue();
		if (bitmap == 0 || bits == null) {
			if (bitmap != 0) {
				api.gdi32.DeleteObject(bitmap);
			}
			return new GrabResult.Failed("CreateDIBSection failed");
		}
		long previous = api.gdi32.SelectObject(memoryDc, bitmap);
		if (previous == 0) {
			api.gdi32.DeleteObject(bitmap);
			return new GrabResult.Failed("SelectObject failed");
		}
		if (originalBitmap == 0) {
			originalBitmap = previous; // the DC's initial 1 x 1 bitmap, put back before the DC is deleted
		}
		dib = bitmap;
		dibWidth = width;
		dibHeight = height;
		sentinelDpis = 0;
		// 32 bpp rows are DWORD aligned already: stride = width pixels.
		dibPixels = bits.getByteBuffer(0, (long) width * height * 4).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		return null;
	}

	private void releaseDib() {
		if (dib != 0) {
			api.gdi32.SelectObject(memoryDc, originalBitmap);
			api.gdi32.DeleteObject(dib);
			dib = 0;
			dibPixels = null;
		}
	}

	@Override
	public void close() {
		releaseDib();
		if (memoryDc != 0) {
			api.gdi32.DeleteDC(memoryDc);
			memoryDc = 0;
			originalBitmap = 0;
		}
		if (timerRaised) {
			api.winmm.timeEndPeriod(TIMER_PERIOD_MS);
			timerRaised = false;
		}
		bitmapInfo.close();
	}

	/** {@code DWMWA_EXTENDED_FRAME_BOUNDS} in screen coordinates, or {@code null} if DWM does not answer. */
	static PixelRect extendedFrameBounds(Win32Api api, long hwnd) {
		int[] rect = new int[4];
		if (api.dwmapi.DwmGetWindowAttribute(hwnd, Win32Api.DWMWA_EXTENDED_FRAME_BOUNDS, rect, 16) != Win32Api.S_OK) {
			return null;
		}
		return PixelRect.ofEdges(rect[0], rect[1], rect[2], rect[3]);
	}

	/** The size the user sees: the extended frame bounds, else the window rectangle, else {@code null}. */
	static PixelRect visibleBounds(Win32Api api, long hwnd) {
		PixelRect bounds = extendedFrameBounds(api, hwnd);
		if (bounds != null && !bounds.isEmpty()) {
			return bounds;
		}
		int[] rect = new int[4];
		return api.user32.GetWindowRect(hwnd, rect) ? PixelRect.ofEdges(rect[0], rect[1], rect[2], rect[3]) : null;
	}
}
