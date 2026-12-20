package dev.mirrormod.mirror.core;

/**
 * A snap guide to draw while the mirror is snapped to a screen line.
 *
 * @param orientation {@link Orientation#VERTICAL} for a line at {@code x = position} running the full screen height,
 *                    {@link Orientation#HORIZONTAL} for a line at {@code y = position} running the full width
 * @param position    the pixel column (vertical) or row (horizontal) of the line, in framebuffer pixels
 */
public record Guide(Orientation orientation, int position) {
	public enum Orientation {
		VERTICAL,
		HORIZONTAL
	}

	public static Guide vertical(int x) {
		return new Guide(Orientation.VERTICAL, x);
	}

	public static Guide horizontal(int y) {
		return new Guide(Orientation.HORIZONTAL, y);
	}
}
