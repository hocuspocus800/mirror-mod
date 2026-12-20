package dev.mirrormod.mirror.ui.panel;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.Ink.Align;
import dev.mirrormod.mirror.ui.raster.TextShaper;
import dev.mirrormod.mirror.ui.raster.TextStyles;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * The size badge shown next to the cursor while a corner is dragged: "936 × 527" in {@code Mirror/Mono value}
 * on an opaque {@code color/panel} box with a 1 px {@code color/border/badge} inside border, radius 6. It hugs its
 * text: padding 4 8 inside the border (83 x 26 for "936 × 527" at s = 1). Where it goes is
 * {@link dev.mirrormod.mirror.core.MirrorGeometry#badgeRect}.
 *
 * <p>Pure Java; not thread-safe.
 */
public final class BadgePainter {
	private final float s;
	private final UiText text;
	private final TextShaper shaper = new TextShaper();

	public BadgePainter(float s, UiText text) {
		this.s = s;
		this.text = text;
	}

	/** The badge text for a mirror size in physical pixels. */
	public String label(int width, int height) {
		return text.get(UiText.Keys.BADGE_SIZE, width, height);
	}

	/** Badge width for {@code label}: text advance plus 2 x (1 + 8), rounded up so the text never clips. */
	public int width(String label) {
		return (int) Math.ceil(shaper.width(label, TextStyles.MONO_VALUE.font(s)) + 18 * s);
	}

	/** Badge height: 1 + 4 + 16 + 4 + 1. */
	public int height() {
		return UiScale.px(26, s);
	}

	/** A new canvas with the badge for {@code label}, exactly {@link #width} x {@link #height}. */
	public UiCanvas paint(String label) {
		UiCanvas c = new UiCanvas(width(label), height());
		c.fillRoundRectWithInsideStroke(0, 0, c.width(), c.height(), Tokens.RADIUS_ROW * s, Tokens.COLOR_PANEL,
				Tokens.COLOR_BORDER_BADGE, UiScale.stroke(1, s));
		Rect line = Rect.design(9, 5, 0, 16, s);
		Ink.text(c, shaper, TextStyles.MONO_VALUE, s, label, new Rect(line.x(), line.y(), c.width(), line.h()),
				Align.LEFT, Tokens.COLOR_TEXT);
		return c;
	}
}
