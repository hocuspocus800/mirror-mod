package dev.mirrormod.mirror.ui.panel;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.raster.Tokens;

/**
 * The snap guide shown while the mirror is snapped to a line: a band 3 px wide in {@code color/frame/guide-edge}
 * across the whole screen with a 1 px {@code color/accent} line in its middle (band x 959..962 and line x = 960 for
 * the line in pixel column 960 at s = 1). The horizontal guide is the same band rotated. Drawn above the game and
 * below the mirror and its chrome; fill {@link Guide#band()} first, then {@link Guide#line()}.
 */
public final class SnapGuide {
	public static final int BAND_COLOR = Tokens.COLOR_FRAME_GUIDE_EDGE;
	public static final int LINE_COLOR = Tokens.COLOR_ACCENT;

	/** The two rectangles of one guide, in framebuffer pixels. */
	public record Guide(Rect band, Rect line) {
	}

	private SnapGuide() {
	}

	/** A vertical guide for the snap line in pixel column {@code lineX}, the full {@code screenHeight} tall. */
	public static Guide vertical(int lineX, int screenHeight, float s) {
		int w = UiScale.stroke(1, s);
		return new Guide(new Rect(lineX - w, 0, 3 * w, screenHeight), new Rect(lineX, 0, w, screenHeight));
	}

	/** A horizontal guide for the snap line in pixel row {@code lineY}, the full {@code screenWidth} wide. */
	public static Guide horizontal(int lineY, int screenWidth, float s) {
		int h = UiScale.stroke(1, s);
		return new Guide(new Rect(0, lineY - h, screenWidth, 3 * h), new Rect(0, lineY, screenWidth, h));
	}
}
