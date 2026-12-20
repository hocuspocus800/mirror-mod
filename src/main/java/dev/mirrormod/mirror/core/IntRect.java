package dev.mirrormod.mirror.core;

/**
 * A rectangle in whole framebuffer pixels: the pixels {@code x .. x + width - 1} by {@code y .. y + height - 1}.
 */
public record IntRect(int x, int y, int width, int height) {
	/** One past the last column. */
	public int right() {
		return x + width;
	}

	/** One past the last row. */
	public int bottom() {
		return y + height;
	}

	/** True when the point (framebuffer pixels, fractional allowed) lies inside. */
	public boolean contains(double px, double py) {
		return px >= x && px < right() && py >= y && py < bottom();
	}

	/** The x of a corner's outer edge: {@link #x()} for left corners, {@link #right()} for right ones. */
	public int cornerX(Corner corner) {
		return corner.isLeft() ? x : right();
	}

	/** The y of a corner's outer edge: {@link #y()} for top corners, {@link #bottom()} for bottom ones. */
	public int cornerY(Corner corner) {
		return corner.isTop() ? y : bottom();
	}
}
