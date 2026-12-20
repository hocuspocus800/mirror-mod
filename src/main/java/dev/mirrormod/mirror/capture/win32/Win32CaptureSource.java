package dev.mirrormod.mirror.capture.win32;

import java.util.List;

import com.sun.jna.Native;

import dev.mirrormod.mirror.capture.CaptureLog;
import dev.mirrormod.mirror.capture.CaptureLoop;
import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.PlatformDiagnostics;
import dev.mirrormod.mirror.capture.WindowInfo;

/**
 * The Windows backend: {@link Win32WindowLister} for the list, a {@link CaptureLoop} running a {@link Win32Grabber} per
 * session. Documented Win32 APIs only; no DWM thumbnails, no input, no access to other processes' memory (the only
 * per-process call is {@code OpenProcess} with {@code PROCESS_QUERY_LIMITED_INFORMATION} to read the executable path).
 */
public final class Win32CaptureSource implements CaptureSource, PlatformDiagnostics {
	public static final String ID = "win32";

	private final Win32Api api;
	private final Win32WindowLister lister;
	private final CaptureLog log = new CaptureLog();

	private Win32CaptureSource(Win32Api api) {
		this.api = api;
		this.lister = new Win32WindowLister(api);
	}

	/** Binds the native layer. Throws (an {@link Error} or a runtime exception) if it cannot; see {@code CaptureSources}. */
	public static Win32CaptureSource load() {
		return new Win32CaptureSource(Win32Api.load());
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public boolean isAvailable() {
		return true;
	}

	@Override
	public String describe() {
		return "JNA " + Native.VERSION + ", " + String.join("/", Win32Api.LIBRARIES) + " bound";
	}

	@Override
	public List<WindowInfo> listWindows() {
		try {
			return lister.list();
		} catch (Throwable t) {
			log.warnOnce(t.getClass().getName(), "Mirror: listing windows failed", t);
			return List.of();
		}
	}

	@Override
	public CaptureSession open(WindowInfo window, CaptureSettings settings) {
		if (!ID.equals(window.sourceId())) {
			throw new IllegalArgumentException("Not a " + ID + " window: " + window.sourceId());
		}
		return CaptureLoop.start(window, settings, new Win32Grabber(api, window));
	}

	@Override
	public int gdiObjectCount() {
		try {
			return api.user32.GetGuiResources(api.kernel32.GetCurrentProcess(), Win32Api.GR_GDIOBJECTS);
		} catch (Throwable t) {
			log.warnOnce("GetGuiResources", "Mirror: GetGuiResources failed", t);
			return -1;
		}
	}

	@Override
	public int dpiForWindow(WindowInfo window) {
		return dpiForWindowHandle(window.handle());
	}

	@Override
	public int dpiForWindowHandle(long hwnd) {
		try {
			int dpi = api.user32.GetDpiForWindow(hwnd);
			return dpi > 0 ? dpi : -1;
		} catch (Throwable t) {
			log.warnOnce("GetDpiForWindow", "Mirror: GetDpiForWindow failed", t);
			return -1;
		}
	}

	@Override
	public int systemDpi() {
		try {
			int dpi = api.user32.GetDpiForSystem();
			return dpi > 0 ? dpi : -1;
		} catch (Throwable t) {
			log.warnOnce("GetDpiForSystem", "Mirror: GetDpiForSystem failed", t);
			return -1;
		}
	}

	@Override
	public String osVersion() {
		try {
			return Win32Environment.osVersion(api);
		} catch (Throwable t) {
			log.warnOnce("osVersion", "Mirror: reading the Windows version failed", t);
			return null;
		}
	}
}
