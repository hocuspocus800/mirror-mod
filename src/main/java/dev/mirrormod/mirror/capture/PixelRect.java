package dev.mirrormod.mirror.capture;

/**
 * An axis-aligned rectangle of whole pixels: {@code x, y} is the top-left corner (may be negative in screen space),
 * the right and bottom edges are exclusive.
 */
public record PixelRect(int x, int y, int width, int height) {
	public PixelRect {
		if (width < 0 || height < 0) {
			throw new IllegalArgumentException("Negative size: " + width + " x " + height);
		}
	}

	/** From edge coordinates as Win32 {@code RECT} has them (right and bottom exclusive); an inverted rect is empty. */
	public static PixelRect ofEdges(int left, int top, int right, int bottom) {
		return new PixelRect(left, top, Math.max(0, right - left), Math.max(0, bottom - top));
	}

	/** Exclusive right edge. */
	public int right() {
		return x + width;
	}

	/** Exclusive bottom edge. */
	public int bottom() {
		return y + height;
	}

	public boolean isEmpty() {
		return width == 0 || height == 0;
	}

	/** True when this rectangle lies inside {@code 0..width x 0..height}. */
	public boolean fitsIn(int areaWidth, int areaHeight) {
		return x >= 0 && y >= 0 && right() <= areaWidth && bottom() <= areaHeight;
	}
}
