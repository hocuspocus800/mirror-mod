package dev.mirrormod.mirror.ui.raster;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.util.List;

/**
 * The four Mirror icons, redrawn from their SVG path data. Java has no SVG renderer and the mod bundles none; the
 * path strings below are the icons' SVG path data verbatim, parsed by {@link SvgPath}, so a re-exported icon maps to
 * one place.
 *
 * <p>Every icon is strokes only ({@code fill="none"}), one color per icon. Each path is stroked separately with its
 * own width, cap and join (SVG's default miter limit 4) and filled with source-over, as an SVG renderer would.
 */
public final class Icons {
	private Icons() {
	}

	/**
	 * One stroked SVG path: {@code d} verbatim from the SVG, {@code path} parsed from it (viewBox units, never
	 * modified). {@code cap}/{@code join} are {@link BasicStroke} constants.
	 */
	public record IconStroke(String d, Path2D path, float width, int cap, int join) {
		public IconStroke(String d, float width, int cap, int join) {
			this(d, SvgPath.parse(d), width, cap, join);
		}
	}

	/**
	 * An icon: a square viewBox of {@code size} design pixels (the SVGs' width equals their viewBox) and its strokes.
	 */
	public record Icon(String name, int size, List<IconStroke> strokes) {
		/**
		 * Draws the icon with its top-left corner at ({@code x}, {@code y}) framebuffer pixels, scaled by {@code s}
		 * (so it covers {@code size * s} pixels), in {@code argb}.
		 */
		public void draw(UiCanvas canvas, double x, double y, double s, int argb) {
			Graphics2D g = canvas.graphics();
			g.setColor(new Color(argb, true));
			for (Shape outline : outlines(x, y, s)) {
				g.fill(outline);
			}
		}

		/** The filled outlines of the strokes at that position and scale, one per path. */
		public List<Shape> outlines(double x, double y, double s) {
			AffineTransform at = new AffineTransform(s, 0, 0, s, x, y);
			return strokes.stream()
					.map(st -> new BasicStroke((float) (st.width() * s), st.cap(), st.join(), SVG_MITER_LIMIT)
							.createStrokedShape(at.createTransformedShape(st.path())))
					.toList();
		}
	}

	/** SVG's default {@code stroke-miterlimit}. */
	private static final float SVG_MITER_LIMIT = 4f;

	private static final int BUTT = BasicStroke.CAP_BUTT;
	private static final int ROUND_CAP = BasicStroke.CAP_ROUND;
	private static final int MITER = BasicStroke.JOIN_MITER;
	private static final int ROUND_JOIN = BasicStroke.JOIN_ROUND;

	/** Close: 16 x 16, stroke 1.6, round caps. Default {@code color/muted}, hover {@code color/text}. */
	public static final Icon CLOSE = new Icon("close", 16, List.of(
			new IconStroke("M4 4L12 12M12 4L4 12", 1.6f, ROUND_CAP, MITER)));

	/** Refresh: 16 x 16, stroke 1.6, round caps and joins. Colors as {@link #CLOSE}. */
	public static final Icon REFRESH = new Icon("refresh", 16, List.of(
			new IconStroke("M14 8C14 9.18669 13.6481 10.3467 12.9888 11.3334C12.3295 12.3201 11.3925 13.0892 10.2961 13.5433"
					+ "C9.19974 13.9974 7.99334 14.1162 6.82946 13.8847C5.66557 13.6532 4.59647 13.0818 3.75736 12.2426"
					+ "C2.91824 11.4035 2.3468 10.3344 2.11529 9.17054C1.88378 8.00666 2.0026 6.80026 2.45672 5.7039"
					+ "C2.91085 4.60754 3.67988 3.67047 4.66658 3.01118C5.65327 2.35189 6.81331 2 8 2"
					+ "C9.68 2 11.2867 2.66667 12.4933 3.82667L14 5.33333", 1.6f, ROUND_CAP, ROUND_JOIN),
			new IconStroke("M14 2V5.33333H10.6667", 1.6f, ROUND_CAP, ROUND_JOIN)));

	/** Check: 16 x 16, stroke 1.8, round caps and joins, {@code color/accent}. */
	public static final Icon CHECK = new Icon("check", 16, List.of(
			new IconStroke("M3.5 8.5L6.5 11.5L12.5 4.5", 1.8f, ROUND_CAP, ROUND_JOIN)));

	/** Window: 32 x 32, stroke 2, {@code color/muted}. Mirror empty state. */
	public static final Icon WINDOW = new Icon("window", 32, List.of(
			new IconStroke("M7.33333 6H24.6667C25.5507 6 26.3986 6.35119 27.0237 6.97631C27.6488 7.60143 28 8.44928 28 9.33333"
					+ "V22.6667C28 23.5507 27.6488 24.3986 27.0237 25.0237C26.3986 25.6488 25.5507 26 24.6667 26H7.33333"
					+ "C6.44928 26 5.60143 25.6488 4.97631 25.0237C4.35119 24.3986 4 23.5507 4 22.6667V9.33333"
					+ "C4 8.44928 4.35119 7.60143 4.97631 6.97631C5.60143 6.35119 6.44928 6 7.33333 6Z", 2f, BUTT, ROUND_JOIN),
			new IconStroke("M4 12H28", 2f, BUTT, MITER)));

	/**
	 * Window at 28 x 28: the window icon as Figma exports it at that size (the 32 drawing scaled by 0.875,
	 * stroke 1.75), {@code color/muted}. List messages.
	 */
	public static final Icon WINDOW_28 = new Icon("window-28", 28, List.of(
			new IconStroke("M6.41667 5.25H21.5833C22.3569 5.25 23.0987 5.55729 23.6457 6.10427C24.1927 6.65125 24.5 7.39312 24.5 8.16667"
					+ "V19.8333C24.5 20.6069 24.1927 21.3487 23.6457 21.8957C23.0987 22.4427 22.3569 22.75 21.5833 22.75H6.41667"
					+ "C5.64312 22.75 4.90125 22.4427 4.35427 21.8957C3.80729 21.3487 3.5 20.6069 3.5 19.8333V8.16667"
					+ "C3.5 7.39312 3.80729 6.65125 4.35427 6.10427C4.90125 5.55729 5.64312 5.25 6.41667 5.25Z", 1.75f, BUTT, ROUND_JOIN),
			new IconStroke("M3.5 10.5H24.5", 1.75f, BUTT, MITER)));
}
