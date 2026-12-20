package dev.mirrormod.mirror.pattern;

/**
 * Where everything of the test pattern sits in a {@code width x height} picture. Shared by the painter
 * ({@link TestPattern}) and the checker ({@link PatternCheck}), so both agree at any size.
 *
 * <p>The picture is four solid quadrants with a dark band across the middle third. Inside the band: a binary counter
 * strip (left) and the counter in seven-segment digits (right), both centred on the horizontal middle line so a
 * vertical flip leaves them where they are and the counter still decodes; above the strip a few lines of small text and
 * below it groups of 1, 2 and 3 px line pairs, to judge sharpness by eye. Every coordinate is a fraction of the size,
 * except the text, which is drawn at fixed pixel sizes (lines that do not fit are left out).
 *
 * <p>Quadrant colours (sRGB): top-left red, top-right lime, bottom-left blue, bottom-right amber. Every colour has red
 * and blue far apart (a red/blue swap changes each one), the top and bottom colours of each side differ (a vertical flip
 * shows), and none of the swapped or flipped arrangements resembles another.
 */
public final class PatternLayout {
	/** Quadrant colours as {@code 0xRRGGBB}, indexed by {@link Quadrant#ordinal()}. */
	static final int[] QUADRANT_RGB = {0xE03030, 0xA0E020, 0x2080F0, 0xF0C020};
	static final int BAND_RGB = 0x202020;
	static final int WHITE_RGB = 0xFFFFFF;
	static final int BLACK_RGB = 0x000000;
	static final int TEXT_RGB = 0xE8E8E8;

	/** The four quadrants, in reading order. */
	public enum Quadrant {
		TOP_LEFT,
		TOP_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_RIGHT;

		/** The quadrant a vertical flip moves this one to. */
		Quadrant flipped() {
			return switch (this) {
				case TOP_LEFT -> BOTTOM_LEFT;
				case TOP_RIGHT -> BOTTOM_RIGHT;
				case BOTTOM_LEFT -> TOP_LEFT;
				case BOTTOM_RIGHT -> TOP_RIGHT;
			};
		}

		/** The colour drawn in this quadrant, {@code 0xRRGGBB}. */
		public int rgb() {
			return QUADRANT_RGB[ordinal()];
		}
	}

	/** An integer box, right and bottom edges exclusive. */
	record Box(int left, int top, int right, int bottom) {
		int width() {
			return right - left;
		}

		int height() {
			return bottom - top;
		}
	}

	final int width;
	final int height;
	final Box band;
	final Box strip;
	final Box digits;
	final Box text;
	final Box linePairs;

	PatternLayout(int width, int height) {
		if (width < 8 || height < 8) {
			throw new IllegalArgumentException("Pattern too small: " + width + " x " + height);
		}
		this.width = width;
		this.height = height;
		int bandTop = (int) Math.round(height / 3.0);
		int stripTop = (int) Math.round(height * 0.44);
		int digitsTop = (int) Math.round(height * 0.42);
		int margin = Math.max(2, (int) Math.round(height * 0.008));
		int left = (int) Math.round(width * 0.04);
		this.band = new Box(0, bandTop, width, height - bandTop);
		this.strip = new Box(left, stripTop, (int) Math.round(width * 0.64), height - stripTop);
		this.digits = new Box((int) Math.round(width * 0.68), digitsTop, (int) Math.round(width * 0.96), height - digitsTop);
		this.text = new Box(left, bandTop + margin, digits.right, Math.min(stripTop, digitsTop) - margin);
		this.linePairs = new Box(left, height - Math.min(stripTop, digitsTop) + margin, digits.right, height - bandTop - margin);
	}

	/** The solid part of a quadrant: its rectangle outside the band. */
	Box quadrant(Quadrant q) {
		int midX = width / 2;
		boolean leftSide = q == Quadrant.TOP_LEFT || q == Quadrant.BOTTOM_LEFT;
		boolean top = q == Quadrant.TOP_LEFT || q == Quadrant.TOP_RIGHT;
		return new Box(leftSide ? 0 : midX, top ? 0 : band.bottom, leftSide ? midX : width, top ? band.top : height);
	}

	/** Where the checker samples a quadrant's colour: the middle 40 % of its solid part, at least 1 x 1. */
	Box quadrantSample(Quadrant q) {
		return inner(quadrant(q), 0.3);
	}

	/** Cell {@code i} of the counter strip ({@link CounterCode#CELLS} cells, left to right). */
	Box cell(int i) {
		double cellWidth = strip.width() / (double) CounterCode.CELLS;
		return new Box(strip.left + (int) Math.round(i * cellWidth), strip.top,
				strip.left + (int) Math.round((i + 1) * cellWidth), strip.bottom);
	}

	/** Where the checker samples a cell: its middle half in both directions, at least 1 x 1. */
	Box cellSample(int i) {
		return inner(cell(i), 0.25);
	}

	/** {@code box} shrunk by {@code fraction} of its size on every side, keeping at least one pixel. */
	private static Box inner(Box box, double fraction) {
		int dx = (int) Math.floor(box.width() * fraction);
		int dy = (int) Math.floor(box.height() * fraction);
		int left = box.left + dx;
		int top = box.top + dy;
		return new Box(left, top, Math.max(left + 1, box.right - dx), Math.max(top + 1, box.bottom - dy));
	}
}
