package dev.mirrormod.mirror.pattern;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

import dev.mirrormod.mirror.pattern.PatternLayout.Box;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;

/**
 * Checks a picture of the test pattern (for example a captured frame, or the mirror's rectangle in a game screenshot):
 * the quadrant colours (catches a red/blue swap), the orientation (catches a vertical flip), alpha (catches the 0 alpha
 * GDI leaves) and the counter strip, each with a reason when it fails. Each of those three defects fails exactly its
 * own check: the counter sits on the middle line and reads the same flipped, and colour matching ignores alpha.
 *
 * <p>Tolerant of what happens between capture and screen: integer area downscales, bilinear scaling and small colour
 * shifts (each channel may be off by {@value #COLOUR_TOLERANCE}). Pure Java; reads pixels only, never changes them.
 */
public final class PatternCheck {
	/** Largest per-channel difference at which a quadrant still counts as its expected colour. */
	public static final int COLOUR_TOLERANCE = 40;
	/** Smallest brightness gap between the strip's white and black reference cells. */
	private static final double MIN_CONTRAST = 96;
	/** A data cell within this fraction of the gap around the threshold is unclear. */
	private static final double UNCLEAR_FRACTION = 0.3;

	public enum Check {
		QUADRANTS,
		ORIENTATION,
		ALPHA,
		COUNTER
	}

	/** One check's verdict; {@code reason} says what was seen. */
	public record Outcome(Check check, boolean passed, String reason) {
	}

	/** Where the pattern lies inside a larger picture, in pixels. */
	public record Region(int x, int y, int width, int height) {
	}

	/**
	 * @param outcomes one per {@link Check}, in that order
	 * @param counter  the decoded counter ({@code counter mod 65536} of the frame that was drawn), if the strip read
	 */
	public record Result(List<Outcome> outcomes, OptionalInt counter) {
		public Outcome outcome(Check check) {
			return outcomes.get(check.ordinal());
		}

		public boolean passed(Check check) {
			return outcome(check).passed();
		}

		public boolean allPassed() {
			return outcomes.stream().allMatch(Outcome::passed);
		}

		/** One line, e.g. {@code "quadrants ok, orientation ok, alpha FAILED (alpha is 0 ...), counter ok (counter 17)"}. */
		public String describe() {
			List<String> parts = new ArrayList<>();
			for (Outcome o : outcomes) {
				parts.add(o.check().name().toLowerCase(Locale.ROOT) + (o.passed() ? " ok" : " FAILED") + " (" + o.reason() + ")");
			}
			return String.join(", ", parts);
		}
	}

	private PatternCheck() {
	}

	/** Checks a whole picture of tightly packed R, G, B, A bytes from index 0 (a {@code Frame}'s layout). */
	public static Result verifyRgba(ByteBuffer rgba, int width, int height) {
		return verifyRgba(rgba, width, height, new Region(0, 0, width, height));
	}

	/** Checks {@code region} of a {@code bufferWidth x bufferHeight} picture of R, G, B, A bytes from index 0. */
	public static Result verifyRgba(ByteBuffer rgba, int bufferWidth, int bufferHeight, Region region) {
		return verify(rgbaReader(rgba, bufferWidth, bufferHeight), bufferWidth, bufferHeight, region);
	}

	/** Checks a whole picture of {@code 0xAARRGGBB} ints. */
	public static Result verifyArgb(int[] argb, int width, int height) {
		return verifyArgb(argb, width, height, new Region(0, 0, width, height));
	}

	/** Checks {@code region} of a {@code bufferWidth x bufferHeight} picture of {@code 0xAARRGGBB} ints. */
	public static Result verifyArgb(int[] argb, int bufferWidth, int bufferHeight, Region region) {
		return verify(argbReader(argb, bufferWidth, bufferHeight), bufferWidth, bufferHeight, region);
	}

	/**
	 * Finds the pattern inside a picture that shows more than the pattern, such as a captured window with its title
	 * bar and borders: the bounding box of pattern-coloured pixels on the lines at a quarter and three quarters of the
	 * width and height. Works flipped and with red and blue swapped. Empty if no pattern is found.
	 */
	public static Optional<Region> locateRgba(ByteBuffer rgba, int width, int height) {
		return locate(rgbaReader(rgba, width, height), width, height);
	}

	/** {@link #locateRgba} for {@code 0xAARRGGBB} ints. */
	public static Optional<Region> locateArgb(int[] argb, int width, int height) {
		return locate(argbReader(argb, width, height), width, height);
	}

	@FunctionalInterface
	private interface Reader {
		/** The pixel at (x, y) as {@code 0xAARRGGBB}. */
		int argb(int x, int y);
	}

	private static Reader rgbaReader(ByteBuffer rgba, int width, int height) {
		if (rgba.capacity() < (long) width * height * 4) {
			throw new IllegalArgumentException("Buffer too small for " + width + " x " + height);
		}
		return (x, y) -> {
			int i = (y * width + x) * 4;
			return (rgba.get(i + 3) & 0xFF) << 24 | (rgba.get(i) & 0xFF) << 16 | (rgba.get(i + 1) & 0xFF) << 8
					| (rgba.get(i + 2) & 0xFF);
		};
	}

	private static Reader argbReader(int[] argb, int width, int height) {
		if (argb.length < width * height) {
			throw new IllegalArgumentException("Array too small for " + width + " x " + height);
		}
		return (x, y) -> argb[y * width + x];
	}

	private static Result verify(Reader reader, int bufferWidth, int bufferHeight, Region region) {
		if (region.x() < 0 || region.y() < 0 || region.x() + region.width() > bufferWidth
				|| region.y() + region.height() > bufferHeight) {
			throw new IllegalArgumentException("Region " + region + " outside " + bufferWidth + " x " + bufferHeight);
		}
		if (region.width() < 8 || region.height() < 8) {
			String reason = "picture too small (" + region.width() + " x " + region.height() + ")";
			List<Outcome> outcomes = new ArrayList<>();
			for (Check c : Check.values()) {
				outcomes.add(new Outcome(c, false, reason));
			}
			return new Result(List.copyOf(outcomes), OptionalInt.empty());
		}
		Reader local = (x, y) -> reader.argb(region.x() + x, region.y() + y);
		PatternLayout layout = new PatternLayout(region.width(), region.height());
		Sample[] quadrants = new Sample[Quadrant.values().length];
		for (Quadrant q : Quadrant.values()) {
			quadrants[q.ordinal()] = Sample.of(local, layout.quadrantSample(q));
		}
		boolean identity = matches(quadrants, false, false);
		boolean swapped = matches(quadrants, true, false);
		boolean flipped = matches(quadrants, false, true);
		boolean flippedSwapped = matches(quadrants, true, true);

		Outcome colours;
		if (identity || flipped) {
			colours = new Outcome(Check.QUADRANTS, true, "four colours as drawn");
		} else if (swapped || flippedSwapped) {
			colours = new Outcome(Check.QUADRANTS, false, "red and blue are swapped (BGRA read as RGBA)");
		} else {
			colours = new Outcome(Check.QUADRANTS, false, "colours do not match: " + describeColours(quadrants));
		}
		Outcome orientation;
		if (identity || swapped) {
			orientation = new Outcome(Check.ORIENTATION, true, "right way up");
		} else if (flipped || flippedSwapped) {
			orientation = new Outcome(Check.ORIENTATION, false, "upside down (rows in reverse order)");
		} else {
			orientation = new Outcome(Check.ORIENTATION, false, "cannot tell: quadrant colours not recognised");
		}
		int minAlpha = 255;
		for (Sample s : quadrants) {
			minAlpha = Math.min(minAlpha, s.minAlpha);
		}
		Outcome alpha = minAlpha == 255
				? new Outcome(Check.ALPHA, true, "opaque")
				: new Outcome(Check.ALPHA, false, minAlpha == 0
						? "alpha is 0: the picture would be invisible"
						: "alpha is " + minAlpha + ", expected 255");
		CounterRead counter = readCounter(local, layout);
		return new Result(List.of(colours, orientation, alpha, counter.outcome), counter.value);
	}

	private record CounterRead(Outcome outcome, OptionalInt value) {
		static CounterRead failed(String reason) {
			return new CounterRead(new Outcome(Check.COUNTER, false, reason), OptionalInt.empty());
		}
	}

	private static CounterRead readCounter(Reader reader, PatternLayout layout) {
		double white = Sample.of(reader, layout.cellSample(0)).luminance();
		double black = Sample.of(reader, layout.cellSample(1)).luminance();
		double gap = white - black;
		if (gap < MIN_CONTRAST) {
			return CounterRead.failed(String.format(Locale.ROOT,
					"strip not found (reference cells: white %.0f, black %.0f)", white, black));
		}
		double threshold = (white + black) / 2;
		boolean[] cells = new boolean[CounterCode.CELLS];
		for (int i = 0; i < CounterCode.CELLS; i++) {
			double level = Sample.of(reader, layout.cellSample(i)).luminance();
			if (Math.abs(level - threshold) < gap * UNCLEAR_FRACTION) {
				return CounterRead.failed(String.format(Locale.ROOT,
						"cell %d unclear (level %.0f between black %.0f and white %.0f)", i, level, black, white));
			}
			cells[i] = level > threshold;
		}
		OptionalInt value = CounterCode.decode(cells);
		if (value.isEmpty()) {
			return CounterRead.failed("check bits do not match");
		}
		return new CounterRead(new Outcome(Check.COUNTER, true, "counter " + value.getAsInt()), value);
	}

	private static boolean matches(Sample[] observed, boolean swapRedBlue, boolean flip) {
		for (Quadrant q : Quadrant.values()) {
			int expected = (flip ? q.flipped() : q).rgb();
			if (swapRedBlue) {
				expected = swapRedBlue(expected);
			}
			if (!observed[q.ordinal()].near(expected)) {
				return false;
			}
		}
		return true;
	}

	private static String describeColours(Sample[] observed) {
		List<String> parts = new ArrayList<>();
		for (Quadrant q : Quadrant.values()) {
			parts.add(String.format(Locale.ROOT, "%s #%06X (expected #%06X)", q.name().toLowerCase(Locale.ROOT).replace('_', '-'),
					observed[q.ordinal()].rgb(), q.rgb()));
		}
		return String.join(", ", parts);
	}

	private static Optional<Region> locate(Reader reader, int width, int height) {
		int left = width;
		int right = -1;
		int top = height;
		int bottom = -1;
		for (int y : new int[] {height / 4, height * 3 / 4}) {
			for (int x = 0; x < width; x++) {
				if (isPatternColour(reader.argb(x, y))) {
					left = Math.min(left, x);
					right = Math.max(right, x);
				}
			}
		}
		for (int x : new int[] {width / 4, width * 3 / 4}) {
			for (int y = 0; y < height; y++) {
				if (isPatternColour(reader.argb(x, y))) {
					top = Math.min(top, y);
					bottom = Math.max(bottom, y);
				}
			}
		}
		if (right - left + 1 < 8 || bottom - top + 1 < 8) {
			return Optional.empty();
		}
		return Optional.of(new Region(left, top, right - left + 1, bottom - top + 1));
	}

	private static boolean isPatternColour(int argb) {
		for (Quadrant q : Quadrant.values()) {
			if (near(argb, q.rgb()) || near(argb, swapRedBlue(q.rgb()))) {
				return true;
			}
		}
		return false;
	}

	private static boolean near(int argb, int rgb) {
		return Math.abs(((argb >>> 16) & 0xFF) - ((rgb >>> 16) & 0xFF)) <= COLOUR_TOLERANCE
				&& Math.abs(((argb >>> 8) & 0xFF) - ((rgb >>> 8) & 0xFF)) <= COLOUR_TOLERANCE
				&& Math.abs((argb & 0xFF) - (rgb & 0xFF)) <= COLOUR_TOLERANCE;
	}

	static int swapRedBlue(int rgb) {
		return (rgb & 0x00FF00) | ((rgb >>> 16) & 0xFF) | ((rgb & 0xFF) << 16);
	}

	/** Mean colour and smallest alpha of a box. */
	private record Sample(double r, double g, double b, int minAlpha) {
		static Sample of(Reader reader, Box box) {
			long r = 0, g = 0, b = 0;
			int minAlpha = 255;
			for (int y = box.top(); y < box.bottom(); y++) {
				for (int x = box.left(); x < box.right(); x++) {
					int p = reader.argb(x, y);
					minAlpha = Math.min(minAlpha, p >>> 24);
					r += (p >>> 16) & 0xFF;
					g += (p >>> 8) & 0xFF;
					b += p & 0xFF;
				}
			}
			double n = (double) box.width() * box.height();
			return new Sample(r / n, g / n, b / n, minAlpha);
		}

		double luminance() {
			return (r + g + b) / 3;
		}

		int rgb() {
			return (int) Math.round(r) << 16 | (int) Math.round(g) << 8 | (int) Math.round(b);
		}

		boolean near(int expected) {
			return PatternCheck.near(rgb(), expected);
		}
	}
}
