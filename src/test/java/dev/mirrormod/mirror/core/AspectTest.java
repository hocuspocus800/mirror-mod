package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AspectTest {
	@Test
	void reducesToLowestTerms() {
		assertEquals(Aspect.DEFAULT, new Aspect(1920, 1080));
		assertEquals(new Aspect(16, 10), new Aspect(1680, 1050));
		assertEquals(8, new Aspect(16, 10).width());
		assertEquals(5, new Aspect(16, 10).height());
		assertEquals(new Aspect(1, 1), new Aspect(500, 500));
	}

	@Test
	void rejectsNonPositiveSides() {
		assertThrows(IllegalArgumentException.class, () -> new Aspect(0, 9));
		assertThrows(IllegalArgumentException.class, () -> new Aspect(16, -1));
	}

	@Test
	void ofFallsBackWhenTheSizeIsUnknown() {
		Aspect fallback = new Aspect(4, 3);
		assertSame(fallback, Aspect.of(0, 1080, fallback));
		assertSame(fallback, Aspect.of(1920, 0, fallback));
		assertEquals(Aspect.DEFAULT, Aspect.of(1920, 1080, fallback));
	}

	@Test
	void heightRoundsHalfUp() {
		// A 936 px wide 16:9 mirror: 936 x 9 / 16 = 526.5, drawn as 527.
		assertEquals(527, Aspect.DEFAULT.heightFor(936));
		assertEquals(360, Aspect.DEFAULT.heightFor(640));
		assertEquals(480, Aspect.DEFAULT.heightFor(853)); // 479.81
		assertEquals(526, Aspect.DEFAULT.heightFor(935)); // 525.94
		assertEquals(1, new Aspect(300, 1).heightFor(100)); // never below 1
	}

	@Test
	void widthForHitsEveryHeightOfAWideAspectExactly() {
		for (int h = 1; h <= 1080; h++) {
			assertEquals(h, Aspect.DEFAULT.heightFor(Aspect.DEFAULT.widthFor(h)), "height " + h);
		}
		assertEquals(917, Aspect.DEFAULT.widthFor(516));
	}

	@Test
	void widthForTallAspectIsWithinOnePixel() {
		Aspect tall = new Aspect(9, 16);
		for (int h = 2; h <= 1080; h++) {
			assertTrue(Math.abs(tall.heightFor(tall.widthFor(h)) - h) <= 1, "height " + h);
		}
	}

	@Test
	void maxWidthWithinIsTheWidestThatFits() {
		assertEquals(1920, Aspect.DEFAULT.maxWidthWithin(1920, 1080));
		assertEquals(1878, Aspect.DEFAULT.maxWidthWithin(1896, 1056));
		assertEquals(1000, Aspect.DEFAULT.maxWidthWithin(1000, 1080));
		assertEquals(0, Aspect.DEFAULT.maxWidthWithin(0, 1080));
		assertEquals(0, Aspect.DEFAULT.maxWidthWithin(1920, 0));
		for (Aspect aspect : new Aspect[] {Aspect.DEFAULT, new Aspect(9, 16), new Aspect(4, 3), new Aspect(21, 9)}) {
			for (int maxHeight = 1; maxHeight <= 400; maxHeight++) {
				int w = aspect.maxWidthWithin(5000, maxHeight);
				assertTrue(aspect.heightFor(w) <= maxHeight, aspect + " " + maxHeight);
				assertTrue(aspect.heightFor(w + 1) > maxHeight, aspect + " " + maxHeight);
			}
		}
	}
}
