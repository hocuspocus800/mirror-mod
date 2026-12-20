package dev.mirrormod.mirror.capture;

/**
 * Where the visible window lies inside a {@code PrintWindow} bitmap.
 *
 * <p>{@code PrintWindow} draws the whole window rectangle ({@code GetWindowRect}) into the bitmap, including the
 * invisible resize borders Windows 10 and 11 put around normal windows (and the part of a maximized window that hangs
 * off the monitor). {@code DWMWA_EXTENDED_FRAME_BOUNDS} is the rectangle the user actually sees. Both are in screen
 * coordinates; with the thread per-monitor-v2 DPI aware both are physical pixels. The crop is the visible rectangle
 * moved into bitmap coordinates (origin at the window rectangle's top-left) and clamped to the bitmap.
 */
public final class CropMath {
	private CropMath() {
	}

	/**
	 * @param windowRect  {@code GetWindowRect}, screen coordinates; its size is the bitmap size
	 * @param frameBounds {@code DWMWA_EXTENDED_FRAME_BOUNDS}, screen coordinates, or {@code null} if DWM did not answer
	 * @return the crop rectangle in bitmap coordinates; the whole bitmap when the frame bounds are missing, empty or do
	 *         not overlap the window rectangle
	 */
	public static PixelRect visibleCrop(PixelRect windowRect, PixelRect frameBounds) {
		int bw = windowRect.width();
		int bh = windowRect.height();
		PixelRect whole = new PixelRect(0, 0, bw, bh);
		if (frameBounds == null || frameBounds.isEmpty()) {
			return whole;
		}
		int left = clamp(frameBounds.x() - windowRect.x(), bw);
		int top = clamp(frameBounds.y() - windowRect.y(), bh);
		int right = clamp(frameBounds.right() - windowRect.x(), bw);
		int bottom = clamp(frameBounds.bottom() - windowRect.y(), bh);
		PixelRect crop = PixelRect.ofEdges(left, top, right, bottom);
		return crop.isEmpty() ? whole : crop;
	}

	private static int clamp(int value, int max) {
		return Math.max(0, Math.min(max, value));
	}
}
