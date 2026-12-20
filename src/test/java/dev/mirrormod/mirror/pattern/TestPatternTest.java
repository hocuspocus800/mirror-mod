package dev.mirrormod.mirror.pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.pattern.PatternLayout.Box;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;

class TestPatternTest {
	@Test
	void hasTheRequestedSizeAndGdiLikeAlpha() {
		TestPattern pattern = new TestPattern(1920, 1080);
		assertEquals(1920, pattern.width());
		assertEquals(1080, pattern.height());
		assertEquals(1920 * 1080, pattern.pixels().length);
		assertEquals(1920, pattern.image().getWidth());
		for (int p : new int[] {pattern.pixels()[0], pattern.pixels()[1920 * 1080 - 1]}) {
			assertEquals(0, p >>> 24, "alpha byte 0, like a GDI bitmap");
		}
	}

	@Test
	void quadrantCornersHaveTheirColours() {
		TestPattern pattern = new TestPattern(1920, 1080);
		int[] px = pattern.pixels();
		assertEquals(Quadrant.TOP_LEFT.rgb(), px[0]);
		assertEquals(Quadrant.TOP_RIGHT.rgb(), px[1919]);
		assertEquals(Quadrant.BOTTOM_LEFT.rgb(), px[1079 * 1920]);
		assertEquals(Quadrant.BOTTOM_RIGHT.rgb(), px[1079 * 1920 + 1919]);
	}

	@Test
	void coloursMakeEveryDefectVisible() {
		for (Quadrant q : Quadrant.values()) {
			int rgb = q.rgb();
			int red = rgb >>> 16;
			int blue = rgb & 0xFF;
			assertTrue(Math.abs(red - blue) > 2 * PatternCheck.COLOUR_TOLERANCE, q + ": red and blue far apart");
			assertNotEquals(rgb, q.flipped().rgb(), q + " differs from the quadrant a flip puts there");
		}
	}

	@Test
	void renderChangesOnlyTheCounterStripAndDigits() {
		TestPattern pattern = new TestPattern(960, 540);
		pattern.render(1);
		int[] before = pattern.pixels().clone();
		pattern.render(2);
		int[] after = pattern.pixels();
		PatternLayout layout = new PatternLayout(960, 540);
		int changed = 0;
		for (int y = 0; y < 540; y++) {
			for (int x = 0; x < 960; x++) {
				if (before[y * 960 + x] != after[y * 960 + x]) {
					changed++;
					assertTrue(inside(layout.strip, x, y) || inside(layout.digits, x, y), "changed outside at " + x + "," + y);
				}
			}
		}
		assertTrue(changed > 0);
	}

	@Test
	void drawsSomeTextAndLinePairsInTheBand() {
		TestPattern pattern = new TestPattern(1920, 1080);
		PatternLayout layout = new PatternLayout(1920, 1080);
		assertTrue(countNot(pattern.pixels(), 1920, layout.text, PatternLayout.BAND_RGB) > 500, "text drawn");
		assertTrue(countNot(pattern.pixels(), 1920, layout.linePairs, PatternLayout.BAND_RGB) > 5000, "line pairs drawn");
	}

	@Test
	void layoutIsSymmetricWhereTheCheckerLooksFlipped() {
		for (int h : new int[] {360, 361, 540, 1080, 1081}) {
			PatternLayout layout = new PatternLayout(640, h);
			assertEquals(h - layout.strip.bottom(), layout.strip.top(), "strip at " + h);
			assertEquals(h - layout.band.bottom(), layout.band.top(), "band at " + h);
			Box top = layout.quadrantSample(Quadrant.TOP_LEFT);
			Box bottom = layout.quadrantSample(Quadrant.BOTTOM_LEFT);
			assertEquals(h - bottom.bottom(), top.top(), "samples at " + h);
		}
	}

	@Test
	void rejectsTinySizes() {
		assertThrows(IllegalArgumentException.class, () -> new TestPattern(4, 100));
	}

	private static boolean inside(Box box, int x, int y) {
		return x >= box.left() && x < box.right() && y >= box.top() && y < box.bottom();
	}

	private static int countNot(int[] px, int width, Box box, int rgb) {
		int n = 0;
		for (int y = box.top(); y < box.bottom(); y++) {
			for (int x = box.left(); x < box.right(); x++) {
				if (px[y * width + x] != rgb) {
					n++;
				}
			}
		}
		return n;
	}
}
