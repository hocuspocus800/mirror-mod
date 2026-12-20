package dev.mirrormod.mirror.capture;

import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * Capturing a window whose own DPI differs from its monitor's.
 *
 * <p>A DPI-unaware window ({@code GetDpiForWindow} 96) on a 150 % monitor (144 DPI), or a system-aware one on a
 * monitor whose DPI is not the system DPI, draws itself at its own DPI, and DWM stretches that picture to the window's
 * physical size on screen. {@code PrintWindow} hands over the window's own picture, which is
 * {@code windowDpi / monitorDpi} of the physical size: smaller than the physical window rectangle in the first case
 * (WebRTC's GDI window capturer documents this, webrtc bug 8112), larger when the window's DPI is the higher one.
 *
 * <p>Which size {@code PrintWindow} really draws is not documented, so the grabber looks: it makes the bitmap as large
 * as the larger of the two sizes, fills it with {@link #SENTINEL} (alpha {@code 0x5A}, which no capture writes: GDI
 * leaves alpha 0, DWM writes 255), captures, and checks whether the band between the smaller and the larger size was
 * drawn over ({@link #bandUntouched}). The answer picks the crop: the physical one ({@link CropMath#visibleCrop}) or
 * the same rectangle scaled to the window's own DPI ({@link #scale}). The physical case is what happens for every
 * per-monitor-aware app (browsers, Electron, modern Windows apps), where both DPIs are equal and none of this runs.
 */
public final class DpiCrop {
	/** Fill value, read as {@code 0xAARRGGBB} from the BGRA bitmap. */
	public static final int SENTINEL = 0x5A12_3456;

	private DpiCrop() {
	}

	/** True when both DPIs are known (positive) and differ. */
	public static boolean differs(int windowDpi, int monitorDpi) {
		return windowDpi > 0 && monitorDpi > 0 && windowDpi != monitorDpi;
	}

	/** {@code value * num / den}, rounded half up; {@code value}, {@code num} and {@code den} must not be negative. */
	public static int scaled(int value, int num, int den) {
		if (value < 0 || num < 0 || den <= 0) {
			throw new IllegalArgumentException("scaled(" + value + ", " + num + ", " + den + ")");
		}
		return (int) ((2L * value * num + den) / (2L * den));
	}

	/**
	 * A rectangle in bitmap coordinates scaled by {@code num / den} (each edge rounded half up), clamped to
	 * {@code maxWidth x maxHeight}. Empty if nothing of it is left.
	 */
	public static PixelRect scale(PixelRect rect, int num, int den, int maxWidth, int maxHeight) {
		int left = Math.min(maxWidth, scaled(Math.max(0, rect.x()), num, den));
		int top = Math.min(maxHeight, scaled(Math.max(0, rect.y()), num, den));
		int right = Math.min(maxWidth, scaled(Math.max(0, rect.right()), num, den));
		int bottom = Math.min(maxHeight, scaled(Math.max(0, rect.bottom()), num, den));
		return PixelRect.ofEdges(left, top, right, bottom);
	}

	/** Sets the first {@code count} pixels to {@link #SENTINEL}. */
	public static void fill(IntBuffer pixels, int count) {
		int[] row = new int[Math.min(count, 4096)];
		Arrays.fill(row, SENTINEL);
		for (int i = 0; i < count; i += row.length) {
			pixels.put(i, row, 0, Math.min(row.length, count - i));
		}
	}

	/**
	 * Whether the band between a smaller and a larger picture size, both anchored at the top-left of a bitmap of
	 * {@code stride} pixels per row, still holds {@link #SENTINEL} everywhere it is probed: three points down the
	 * middle of the right-hand strip and three across the middle of the bottom strip (a strip of zero width or height
	 * has no probes). False if there is no band at all.
	 */
	public static boolean bandUntouched(IntBuffer pixels, int stride, int smallWidth, int smallHeight, int largeWidth,
			int largeHeight) {
		boolean probed = false;
		if (largeWidth > smallWidth) {
			int x = (smallWidth + largeWidth) / 2;
			for (int i = 1; i <= 3; i++) {
				int y = largeHeight * i / 4;
				if (pixels.get(y * stride + x) != SENTINEL) {
					return false;
				}
				probed = true;
			}
		}
		if (largeHeight > smallHeight) {
			int y = (smallHeight + largeHeight) / 2;
			for (int i = 1; i <= 3; i++) {
				int x = largeWidth * i / 4;
				if (pixels.get(y * stride + x) != SENTINEL) {
					return false;
				}
				probed = true;
			}
		}
		return probed;
	}

	/**
	 * Whether the window drew its own-DPI picture rather than one of its physical size, from {@link #bandUntouched}:
	 * when the own-DPI picture is the smaller one, an untouched band means it was drawn; when it is the larger one, a
	 * band drawn over means it was.
	 *
	 * @param scaledIsSmaller {@code windowDpi < monitorDpi}
	 */
	public static boolean drewOwnDpiPicture(boolean scaledIsSmaller, boolean bandUntouched) {
		return scaledIsSmaller == bandUntouched;
	}
}
