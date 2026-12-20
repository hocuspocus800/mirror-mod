package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DownscalePolicyTest {
	@Test
	void noDownscaleWhenTheDisplaySizeIsUnknown() {
		assertEquals(1, DownscalePolicy.factor(1920, 0));
		assertEquals(1, DownscalePolicy.factor(1920, -5));
		assertEquals(1, DownscalePolicy.factor(0, 640));
	}

	@Test
	void noDownscaleUntilTheMirrorIsAtMostHalfTheSource() {
		assertEquals(1, DownscalePolicy.factor(1920, 1920));
		assertEquals(1, DownscalePolicy.factor(1920, 2560));
		assertEquals(1, DownscalePolicy.factor(1920, 961)); // floor(1.998) = 1
		assertEquals(2, DownscalePolicy.factor(1920, 960));
	}

	@Test
	void factorIsTheFloorOfTheRatio() {
		assertEquals(3, DownscalePolicy.factor(1920, 640));
		assertEquals(2, DownscalePolicy.factor(1920, 641));
		assertEquals(4, DownscalePolicy.factor(2560, 640));
		assertEquals(12, DownscalePolicy.factor(1920, 160));
	}

	@Test
	void factorIsCappedForDegenerateDisplaySizes() {
		assertEquals(DownscalePolicy.MAX_FACTOR, DownscalePolicy.factor(7680, 1));
	}

	@Test
	void scaledSizeRoundsUp() {
		assertEquals(640, DownscalePolicy.scaledSize(1920, 3));
		assertEquals(641, DownscalePolicy.scaledSize(1921, 3));
		assertEquals(360, DownscalePolicy.scaledSize(1080, 3));
		assertEquals(1, DownscalePolicy.scaledSize(1, 5));
	}
}
