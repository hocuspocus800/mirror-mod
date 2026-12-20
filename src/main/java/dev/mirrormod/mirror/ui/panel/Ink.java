package dev.mirrormod.mirror.ui.panel;

import java.awt.Font;
import java.awt.font.TextLayout;

import dev.mirrormod.mirror.ui.raster.TextShaper;
import dev.mirrormod.mirror.ui.raster.TextStyles.TextStyle;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * Text placement shared by the painters: Figma line boxes and alignment.
 *
 * <p>Figma sizes an auto-width ("hug") text node to its advance rounded up to a whole pixel, and auto layout places
 * that node, not the glyphs: a right-aligned value with an advance of 28.8 starts at {@code right - 29}, a centred
 * label at {@code (box - ceil(advance)) / 2}. {@link Align#RIGHT} and {@link Align#CENTER} do the same (placing by
 * the exact advance instead is off by a consistent 0.2 to 0.7 px). Lines centred inside a fixed-width text
 * box ({@code text-align: center}) use their exact advance: {@link Align#CENTER_LINE}.
 */
final class Ink {
	enum Align {
		/** At the box's left edge (fill-width nodes, padding-placed nodes). */
		LEFT,
		/** A hug node centred in the box. */
		CENTER,
		/** A hug node at the box's right edge. */
		RIGHT,
		/** A line centred in a fixed-width text box. */
		CENTER_LINE
	}

	private Ink() {
	}

	/**
	 * Draws one line of {@code text} in {@code style} at scale {@code s} inside {@code box}: vertically by the line
	 * box rule (glyphs centred in {@code style.lineHeight * s} from {@code box.y}, baseline on a whole pixel),
	 * horizontally aligned within {@code box.x .. box.right}. Glyph positions stay fractional, as in Figma.
	 * Returns the advance width.
	 */
	static float text(UiCanvas c, TextShaper shaper, TextStyle style, float s, String text, Rect box, Align align,
			int argb) {
		String shown = style.apply(text);
		if (shown.isEmpty()) {
			return 0f;
		}
		Font font = style.font(s);
		TextLayout layout = shaper.layout(shown, font);
		float w = layout.getAdvance();
		float hug = (float) Math.ceil(w - 1e-3f);
		float x = switch (align) {
			case LEFT -> box.x();
			case CENTER -> box.x() + (box.w() - hug) / 2f;
			case RIGHT -> box.right() - hug;
			case CENTER_LINE -> box.x() + (box.w() - w) / 2f;
		};
		c.drawText(layout, x, c.baselineInLineBox(font, box.y(), style.lineHeight(s)), argb);
		return w;
	}

	/** {@link #text} after truncating with an ellipsis to the box width (CSS {@code text-overflow: ellipsis}). */
	static float fitted(UiCanvas c, TextShaper shaper, TextStyle style, float s, String text, Rect box, Align align,
			int argb) {
		String fitted = shaper.ellipsize(style.apply(text), style.font(s), box.w());
		return text(c, shaper, style, s, fitted, box, align, argb);
	}
}
