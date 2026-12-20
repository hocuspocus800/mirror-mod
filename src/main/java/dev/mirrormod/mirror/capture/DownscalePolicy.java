package dev.mirrormod.mirror.capture;

/**
 * When and how much the capture thread shrinks a frame: with display width {@code dw} and source width {@code sw},
 * {@code k = floor(sw / dw)}; for {@code k >= 2} the frame is published box-filtered at
 * {@code ceil(sw / k) x ceil(sh / k)}, otherwise at source size. GPU linear filtering does the rest.
 */
public final class DownscalePolicy {
	/**
	 * The largest factor used. The mirror is at least 160 px wide, so real factors stay far below this; the cap only
	 * bounds the per-block sums for a degenerate display size such as 1 px.
	 */
	public static final int MAX_FACTOR = 64;

	private DownscalePolicy() {
	}

	/** The integer downscale factor; 1 means "publish at source size" (also when the display size is unknown). */
	public static int factor(int sourceWidth, int displayWidth) {
		if (sourceWidth <= 0 || displayWidth <= 0) {
			return 1;
		}
		int k = sourceWidth / displayWidth;
		return k >= 2 ? Math.min(k, MAX_FACTOR) : 1;
	}

	/** {@code ceil(size / k)}. */
	public static int scaledSize(int size, int k) {
		return Math.ceilDiv(size, k);
	}
}
