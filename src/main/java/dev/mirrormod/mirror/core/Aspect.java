package dev.mirrormod.mirror.core;

/**
 * A width-to-height ratio, kept as a reduced fraction so that heights computed from widths are exact. With a
 * {@code double} ratio, 936 at 16:9 could land on either side of 526.5; here it is exactly 526.5 and rounds half up to
 * 527.
 *
 * <p>Pure Java.
 *
 * @param width  the width part, reduced (1920 x 1080 becomes 16:9)
 * @param height the height part, reduced
 */
public record Aspect(int width, int height) {
	/** The mirror's aspect until a window is picked. */
	public static final Aspect DEFAULT = new Aspect(16, 9);

	public Aspect {
		if (width <= 0 || height <= 0) {
			throw new IllegalArgumentException("aspect sides must be positive: " + width + ":" + height);
		}
		int divisor = gcd(width, height);
		width /= divisor;
		height /= divisor;
	}

	/** The aspect of a {@code width x height} picture, or {@code fallback} when a side is unknown (0 or less). */
	public static Aspect of(int width, int height, Aspect fallback) {
		return width > 0 && height > 0 ? new Aspect(width, height) : fallback;
	}

	/** Width divided by height. */
	public double ratio() {
		return (double) width / height;
	}

	/** The height for a picture {@code w} wide: {@code w / ratio} rounded half up, at least 1. */
	public int heightFor(int w) {
		// round(w * height / width) = floor((2 * w * height + width) / (2 * width)), exact in long arithmetic.
		long rounded = Math.floorDiv(2L * w * height + width, 2L * width);
		return (int) Math.max(1, rounded);
	}

	/**
	 * The width (at least 1) whose {@link #heightFor height} is closest to {@code h}. For aspects of 1 or wider every
	 * height is reachable exactly; for tall aspects a height step is more than one pixel, so this can be off by one.
	 */
	public int widthFor(int h) {
		int guess = (int) Math.max(1, Math.floorDiv(2L * h * width + height, 2L * height));
		int best = guess;
		for (int w = Math.max(1, guess - 1); w <= guess + 1; w++) {
			if (Math.abs(heightFor(w) - h) < Math.abs(heightFor(best) - h)) {
				best = w;
			}
		}
		return best;
	}

	/**
	 * The widest width, at most {@code maxWidth}, whose {@link #heightFor height} is at most {@code maxHeight};
	 * 0 when either limit is below 1.
	 */
	public int maxWidthWithin(int maxWidth, int maxHeight) {
		if (maxWidth < 1 || maxHeight < 1) {
			return 0;
		}
		// heightFor(w) <= H  <=>  w * height / width < H + 0.5  <=>  2 * w * height < (2H + 1) * width.
		long byHeight = ((2L * maxHeight + 1) * width - 1) / (2L * height);
		return (int) Math.min(maxWidth, byHeight);
	}

	private static int gcd(int a, int b) {
		while (b != 0) {
			int t = a % b;
			a = b;
			b = t;
		}
		return a;
	}
}
