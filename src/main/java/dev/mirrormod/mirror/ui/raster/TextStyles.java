package dev.mirrormod.mirror.ui.raster;

import java.awt.Font;
import java.util.List;
import java.util.Locale;

import dev.mirrormod.mirror.ui.raster.UiFonts.Face;

/**
 * The design's {@code Mirror/…} text styles, one constant per style, named after it: {@code Mirror/Body medium} is
 * {@link #BODY_MEDIUM}. A change to a style in the design maps to one constant here.
 */
public final class TextStyles {
	private TextStyles() {
	}

	/**
	 * A text style in design pixels.
	 *
	 * @param figmaName            the Figma style name, e.g. {@code Mirror/Label}
	 * @param face                 the bundled font face (family + weight)
	 * @param size                 font size
	 * @param lineHeight           line box height; glyphs are centred in it ({@link UiCanvas#baselineInLineBox})
	 * @param letterSpacingPercent Figma letter spacing in percent of the font size
	 * @param upperCase            the text is shown in upper case (Figma's upper-case text case)
	 */
	public record TextStyle(String figmaName, Face face, float size, float lineHeight, float letterSpacingPercent,
			boolean upperCase) {
		/** The font at UI scale {@code s}: {@code size * s} pixels per em, letter spacing as tracking in em. */
		public Font font(float s) {
			return UiFonts.get(face, size * s, letterSpacingPercent / 100f);
		}

		/** Line box height in framebuffer pixels at scale {@code s} (not rounded). */
		public float lineHeight(float s) {
			return lineHeight * s;
		}

		/** Letter spacing in framebuffer pixels at scale {@code s}, e.g. 6% of 11 px = 0.66 px at s = 1. */
		public float letterSpacingPx(float s) {
			return size * s * letterSpacingPercent / 100f;
		}

		/** The string as this style shows it (upper-cased with the root locale where the style says so). */
		public String apply(String text) {
			return upperCase ? text.toUpperCase(Locale.ROOT) : text;
		}
	}

	/** {@code Mirror/Body}: Geist Regular 13/18. Mirror empty-state body. */
	public static final TextStyle BODY = new TextStyle("Mirror/Body", Face.REGULAR, 13, 18, 0, false);
	/** {@code Mirror/Body medium}: Geist Medium 13/16. List row title, button label. */
	public static final TextStyle BODY_MEDIUM = new TextStyle("Mirror/Body medium", Face.MEDIUM, 13, 16, 0, false);
	/** {@code Mirror/Caption}: Geist Regular 11/14. List row app name. */
	public static final TextStyle CAPTION = new TextStyle("Mirror/Caption", Face.REGULAR, 11, 14, 0, false);
	/** {@code Mirror/Empty title}: Geist SemiBold 13/18. List message title. */
	public static final TextStyle EMPTY_TITLE = new TextStyle("Mirror/Empty title", Face.SEMIBOLD, 13, 18, 0, false);
	/** {@code Mirror/Hint}: Geist Regular 12/17. Footer hint, "Close", list message body. */
	public static final TextStyle HINT = new TextStyle("Mirror/Hint", Face.REGULAR, 12, 17, 0, false);
	/** {@code Mirror/Label}: Geist SemiBold 11/20, +6%, upper case. Section labels. */
	public static final TextStyle LABEL = new TextStyle("Mirror/Label", Face.SEMIBOLD, 11, 20, 6, true);
	/** {@code Mirror/Mono detail}: Geist Mono Regular 11/14. Status line detail. */
	public static final TextStyle MONO_DETAIL = new TextStyle("Mirror/Mono detail", Face.MONO, 11, 14, 0, false);
	/** {@code Mirror/Mono keycap}: Geist Mono Regular 11/17. Key cap text. */
	public static final TextStyle MONO_KEYCAP = new TextStyle("Mirror/Mono keycap", Face.MONO, 11, 17, 0, false);
	/** {@code Mirror/Mono value}: Geist Mono Regular 12/16. Opacity and size values, size badge. */
	public static final TextStyle MONO_VALUE = new TextStyle("Mirror/Mono value", Face.MONO, 12, 16, 0, false);
	/** {@code Mirror/Status}: Geist Regular 12/16. Status line label. */
	public static final TextStyle STATUS = new TextStyle("Mirror/Status", Face.REGULAR, 12, 16, 0, false);
	/** {@code Mirror/Tile letter}: Geist SemiBold 13/16. List row tile letter. */
	public static final TextStyle TILE_LETTER = new TextStyle("Mirror/Tile letter", Face.SEMIBOLD, 13, 16, 0, false);
	/** {@code Mirror/Title}: Geist SemiBold 15/20, -1%. Panel title, mirror empty-state title. */
	public static final TextStyle TITLE = new TextStyle("Mirror/Title", Face.SEMIBOLD, 15, 20, -1, false);

	/** Every style above, for tests and pre-warming. */
	public static final List<TextStyle> ALL = List.of(BODY, BODY_MEDIUM, CAPTION, EMPTY_TITLE, HINT, LABEL,
			MONO_DETAIL, MONO_KEYCAP, MONO_VALUE, STATUS, TILE_LETTER, TITLE);
}
