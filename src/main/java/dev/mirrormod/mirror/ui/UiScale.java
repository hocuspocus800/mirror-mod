package dev.mirrormod.mirror.ui;

/**
 * The Mirror UI scale rule: design values are pixels at UI scale 1.0 in a 1920 x 1080 framebuffer.
 * {@code s = framebufferHeight / 1080}, rounded to the nearest 0.25 and at least 1 ({@link #base}), then shrunk just
 * enough that the settings panel and its 24 margins fit the framebuffer in both directions ({@link #forFramebuffer});
 * only then can {@code s} fall below 1, e.g. 480 / 623 in the default 854 x 480 window.
 * Minecraft's GUI Scale plays no part.
 *
 * <p>Pure Java.
 */
public final class UiScale {
	public static final int DESIGN_HEIGHT = 1080;
	/** The settings panel in design pixels. */
	public static final int PANEL_WIDTH = 360;
	public static final int PANEL_HEIGHT = 575;
	/** Screen margin around the panel in design pixels (the panel sits 24 from the right edge). */
	public static final int MARGIN = 24;

	private UiScale() {
	}

	/** {@code max(1, round(fbHeight / 1080 * 4) / 4)}. */
	public static float base(int framebufferHeight) {
		float raw = framebufferHeight / (float) DESIGN_HEIGHT;
		float rounded = Math.round(raw * 4f) / 4f;
		return Math.max(1f, rounded);
	}

	/**
	 * The UI scale for a framebuffer: {@link #base} of the height, then the largest scale at or below it at which
	 * the panel plus a 24 margin on each side ({@code 408 x 623} design pixels) fits in {@code fbWidth x fbHeight}.
	 * The result is not rounded after the shrink: {@code 854 x 480} gives exactly {@code 480 / 623}.
	 */
	public static float forFramebuffer(int fbWidth, int fbHeight) {
		if (fbWidth <= 0 || fbHeight <= 0) {
			throw new IllegalArgumentException("Framebuffer size must be positive: " + fbWidth + "x" + fbHeight);
		}
		float fitW = fbWidth / (float) (PANEL_WIDTH + 2 * MARGIN);
		float fitH = fbHeight / (float) (PANEL_HEIGHT + 2 * MARGIN);
		return Math.min(base(fbHeight), Math.min(fitW, fitH));
	}

	/** A design coordinate or length scaled and snapped to a whole framebuffer pixel. */
	public static int px(double designValue, float s) {
		return (int) Math.round(designValue * s);
	}

	/** A hairline or stroke width: scaled, rounded, never below 1 pixel. */
	public static int stroke(double designWidth, float s) {
		return Math.max(1, (int) Math.round(designWidth * s));
	}

	/** "1.0", "1.25", "1.5", "2.0": for labels and logs. */
	public static String format(float s) {
		return Float.toString(s);
	}
}
