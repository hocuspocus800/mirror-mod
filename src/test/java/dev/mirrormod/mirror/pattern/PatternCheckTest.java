package dev.mirrormod.mirror.pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.FramePacker;
import dev.mirrormod.mirror.capture.PixelRect;
import dev.mirrormod.mirror.pattern.PatternCheck.Check;

/**
 * The test pattern through the whole capture-side pipeline: rendered (alpha 0, like GDI) → BGRA bytes → the capture
 * thread's crop + swizzle + area downscale ({@link FramePacker}) → GPU-style bilinear resampling → {@link PatternCheck}.
 */
class PatternCheckTest {
	private static final int W = 1920;
	private static final int H = 1080;

	/** The pattern at 1920 x 1080 showing {@code counter}, through FramePacker with factor {@code k}, as ARGB ints. */
	private static int[] captured(long counter, int k, Frame frame) {
		TestPattern pattern = new TestPattern(W, H);
		pattern.render(counter);
		ByteBuffer dib = Pictures.asBgraBytes(pattern.pixels());
		IntBuffer source = dib.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		new FramePacker().pack(source, W, new PixelRect(0, 0, W, H), k, frame);
		return Pictures.rgbaToArgb(frame.rgba(), frame.width(), frame.height());
	}

	private static void assertAllPass(PatternCheck.Result result, int expectedCounter) {
		assertTrue(result.allPassed(), result.describe());
		assertEquals(OptionalInt.of(expectedCounter), result.counter(), result.describe());
	}

	@Test
	void passesAfterAreaDownscaleByThreeAndBilinearTo640x360() {
		Frame frame = new Frame(0);
		int[] argb = captured(1234, 3, frame);
		assertEquals(640, frame.width());
		assertEquals(360, frame.height());
		assertAllPass(PatternCheck.verifyRgba(frame.rgba(), 640, 360), 1234);
		int[] screen = Pictures.bilinear(argb, 640, 360, 640, 360);
		assertAllPass(PatternCheck.verifyArgb(screen, 640, 360), 1234);
	}

	@Test
	void counterSurvivesAFourTimesAreaDownscalePlusBilinearScaling() {
		Frame frame = new Frame(0);
		int[] argb = captured(54321, 4, frame);
		assertEquals(480, frame.width());
		assertAllPass(PatternCheck.verifyArgb(Pictures.bilinear(argb, 480, 270, 640, 360), 640, 360), 54321);
		assertAllPass(PatternCheck.verifyArgb(Pictures.bilinear(argb, 480, 270, 333, 187), 333, 187), 54321);
	}

	@Test
	void passesAtSourceSizeAndWithBilinearShrinkingOnly() {
		Frame frame = new Frame(0);
		int[] argb = captured(7, 1, frame);
		assertAllPass(PatternCheck.verifyRgba(frame.rgba(), W, H), 7);
		assertAllPass(PatternCheck.verifyArgb(Pictures.bilinear(argb, W, H, 1100, 619), 1100, 619), 7);
	}

	@Test
	void counterDecodesModulo65536() {
		Frame frame = new Frame(0);
		int[] argb = captured(100_000, 3, frame);
		assertAllPass(PatternCheck.verifyArgb(argb, 640, 360), 100_000 & 0xFFFF);
	}

	@Test
	void redBlueSwapFailsTheQuadrantCheckOnly() {
		int[] argb = captured(99, 3, new Frame(0));
		PatternCheck.Result result = PatternCheck.verifyArgb(Pictures.swapRedBlue(argb), 640, 360);
		assertFalse(result.passed(Check.QUADRANTS));
		assertTrue(result.outcome(Check.QUADRANTS).reason().contains("red and blue are swapped"), result.describe());
		assertTrue(result.passed(Check.ORIENTATION), result.describe());
		assertTrue(result.passed(Check.ALPHA), result.describe());
		assertEquals(OptionalInt.of(99), result.counter());
	}

	@Test
	void verticalFlipFailsTheOrientationCheckOnly() {
		int[] argb = captured(4321, 3, new Frame(0));
		PatternCheck.Result result = PatternCheck.verifyArgb(Pictures.flipVertically(argb, 640, 360), 640, 360);
		assertFalse(result.passed(Check.ORIENTATION));
		assertTrue(result.outcome(Check.ORIENTATION).reason().contains("upside down"), result.describe());
		assertTrue(result.passed(Check.QUADRANTS), result.describe());
		assertTrue(result.passed(Check.ALPHA), result.describe());
		assertEquals(OptionalInt.of(4321), result.counter(), "the counter sits on the middle line and reads flipped too");
	}

	@Test
	void flippedAndSwappedFailsBothWithTheirReasons() {
		int[] argb = captured(5, 3, new Frame(0));
		PatternCheck.Result result = PatternCheck.verifyArgb(
				Pictures.swapRedBlue(Pictures.flipVertically(argb, 640, 360)), 640, 360);
		assertTrue(result.outcome(Check.QUADRANTS).reason().contains("swapped"), result.describe());
		assertTrue(result.outcome(Check.ORIENTATION).reason().contains("upside down"), result.describe());
	}

	@Test
	void lostAlphaFailsTheAlphaCheckOnly() {
		int[] argb = captured(8, 3, new Frame(0));
		PatternCheck.Result result = PatternCheck.verifyArgb(Pictures.withAlpha(argb, 0), 640, 360);
		assertFalse(result.passed(Check.ALPHA));
		assertTrue(result.outcome(Check.ALPHA).reason().contains("alpha is 0"), result.describe());
		assertTrue(result.passed(Check.QUADRANTS));
		assertTrue(result.passed(Check.ORIENTATION));
		assertTrue(result.passed(Check.COUNTER));
		PatternCheck.Result half = PatternCheck.verifyArgb(Pictures.withAlpha(argb, 128), 640, 360);
		assertTrue(half.outcome(Check.ALPHA).reason().contains("alpha is 128"), half.describe());
	}

	@Test
	void rawGdiBytesReadAsRgbaFailWithSwapAndAlpha() {
		TestPattern pattern = new TestPattern(640, 360);
		pattern.render(3);
		ByteBuffer dib = Pictures.asBgraBytes(pattern.pixels()); // B, G, R, 0: skip the conversion
		PatternCheck.Result result = PatternCheck.verifyRgba(dib, 640, 360);
		assertTrue(result.outcome(Check.QUADRANTS).reason().contains("swapped"), result.describe());
		assertTrue(result.outcome(Check.ALPHA).reason().contains("alpha is 0"), result.describe());
		assertTrue(result.passed(Check.ORIENTATION));
		assertEquals(OptionalInt.of(3), result.counter());
	}

	@Test
	void wrongPicturesFailWithReasons() {
		int[] grey = new int[320 * 180];
		Arrays.fill(grey, 0xFF808080);
		PatternCheck.Result result = PatternCheck.verifyArgb(grey, 320, 180);
		assertFalse(result.passed(Check.QUADRANTS));
		assertTrue(result.outcome(Check.QUADRANTS).reason().contains("do not match"), result.describe());
		assertTrue(result.outcome(Check.ORIENTATION).reason().contains("cannot tell"), result.describe());
		assertTrue(result.outcome(Check.COUNTER).reason().contains("strip not found"), result.describe());
		assertTrue(result.counter().isEmpty());
		PatternCheck.Result tiny = PatternCheck.verifyArgb(new int[16], 4, 4);
		assertFalse(tiny.passed(Check.ALPHA));
		assertTrue(tiny.outcome(Check.COUNTER).reason().contains("too small"));
	}

	@Test
	void aBlurredStripIsReadRightOrNotAtAll() {
		int[] argb = captured(777, 3, new Frame(0));
		// Blur far beyond any real pipeline (cells are 17 px wide): the value is right or the check fails, never wrong.
		boolean failedSomewhere = false;
		for (int radius = 1; radius <= 30; radius++) {
			PatternCheck.Result result = PatternCheck.verifyArgb(Pictures.boxBlurHorizontally(argb, 640, 360, radius), 640, 360);
			if (result.counter().isPresent()) {
				assertEquals(777, result.counter().getAsInt(), "radius " + radius);
			} else {
				failedSomewhere = true;
				assertFalse(result.passed(Check.COUNTER));
			}
		}
		assertTrue(failedSomewhere, "a strip blurred to grey must not decode");
	}

	@ParameterizedTest
	@CsvSource({"640, 360", "961, 541", "1280, 720", "960, 540", "2560, 1440", "320, 180", "800, 600"})
	void passesAtTheSizesTheTestWindowAndMirrorUse(int width, int height) {
		TestPattern pattern = new TestPattern(width, height);
		pattern.render(4242);
		int[] opaque = Pictures.withAlpha(pattern.pixels(), 255);
		assertAllPass(PatternCheck.verifyArgb(opaque, width, height), 4242);
	}

	@Test
	void checksARegionOfALargerPicture() {
		TestPattern pattern = new TestPattern(640, 360);
		pattern.render(31);
		int[] screen = embed(Pictures.withAlpha(pattern.pixels(), 255), 640, 360, 1000, 700, 123, 45, 0xFF336699);
		assertAllPass(PatternCheck.verifyArgb(screen, 1000, 700, new PatternCheck.Region(123, 45, 640, 360)), 31);
		ByteBuffer rgba = ByteBuffer.allocateDirect(1000 * 700 * 4);
		for (int i = 0; i < screen.length; i++) {
			int p = screen[i];
			rgba.put(i * 4, (byte) (p >>> 16)).put(i * 4 + 1, (byte) (p >>> 8)).put(i * 4 + 2, (byte) p).put(i * 4 + 3, (byte) (p >>> 24));
		}
		assertAllPass(PatternCheck.verifyRgba(rgba, 1000, 700, new PatternCheck.Region(123, 45, 640, 360)), 31);
	}

	@Test
	void locatesThePatternInACapturedWindowWithTitleBarAndBorder() {
		TestPattern pattern = new TestPattern(640, 360);
		pattern.render(12);
		// A Windows 11 window: 1 px border, 31 px title bar (light grey), the client area below.
		int[] window = embed(Pictures.withAlpha(pattern.pixels(), 255), 640, 360, 642, 392, 1, 31, 0xFFF3F3F3);
		for (int x = 0; x < 642; x++) {
			window[x] = 0xFF707070;
			window[391 * 642 + x] = 0xFF707070;
		}
		Optional<PatternCheck.Region> region = PatternCheck.locateArgb(window, 642, 392);
		assertEquals(Optional.of(new PatternCheck.Region(1, 31, 640, 360)), region);
		assertAllPass(PatternCheck.verifyArgb(window, 642, 392, region.get()), 12);
	}

	@Test
	void locatesFlippedAndSwappedPatternsToo() {
		TestPattern pattern = new TestPattern(640, 360);
		int[] window = embed(Pictures.swapRedBlue(Pictures.flipVertically(pattern.pixels(), 640, 360)), 640, 360, 700, 420,
				30, 40, 0xFF202020);
		assertEquals(Optional.of(new PatternCheck.Region(30, 40, 640, 360)), PatternCheck.locateArgb(window, 700, 420));
	}

	@Test
	void locateFindsNothingInAPictureWithoutThePattern() {
		int[] grey = new int[400 * 300];
		Arrays.fill(grey, 0xFF888888);
		assertTrue(PatternCheck.locateArgb(grey, 400, 300).isEmpty());
	}

	private static int[] embed(int[] picture, int width, int height, int outWidth, int outHeight, int x, int y, int background) {
		int[] out = new int[outWidth * outHeight];
		Arrays.fill(out, background);
		for (int row = 0; row < height; row++) {
			System.arraycopy(picture, row * width, out, (y + row) * outWidth + x, width);
		}
		return out;
	}
}
