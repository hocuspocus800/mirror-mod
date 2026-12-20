package dev.mirrormod.mirror.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UiScaleTest {
	@Test
	void roundsToQuarterAndNeverBelowOne() {
		assertEquals(1f, UiScale.base(480));   // default 854 x 480 window
		assertEquals(1f, UiScale.base(720));
		assertEquals(1f, UiScale.base(960));   // 0.89 -> 1.0
		assertEquals(1f, UiScale.base(1080));
		assertEquals(1f, UiScale.base(1200));  // 1.11 -> 1.0
		assertEquals(1.25f, UiScale.base(1350));
		assertEquals(1.25f, UiScale.base(1440)); // 1.33 -> 1.25
		assertEquals(1.5f, UiScale.base(1600));  // 1.48 -> 1.5
		assertEquals(2f, UiScale.base(2160));
	}

	@Test
	void snapsEdgesAndStrokes() {
		assertEquals(30, UiScale.px(24, 1.25f));
		assertEquals(1, UiScale.stroke(1, 1f));
		assertEquals(1, UiScale.stroke(1, 1.25f));
		assertEquals(2, UiScale.stroke(1, 1.5f));
		assertEquals("1.0", UiScale.format(1f));
		assertEquals("1.25", UiScale.format(1.25f));
	}

	@Test
	void forFramebufferShrinksOnlyWhenThePanelWouldNotFit() {
		assertEquals(1f, UiScale.forFramebuffer(1920, 1080));
		assertEquals(1.25f, UiScale.forFramebuffer(2560, 1440));
		assertEquals(2f, UiScale.forFramebuffer(3840, 2160));
		assertEquals(1f, UiScale.forFramebuffer(1708, 960)); // the default window on a Retina Mac
		assertEquals(1f, UiScale.forFramebuffer(1366, 768));
		assertEquals(1f, UiScale.forFramebuffer(1280, 720));
		assertEquals(480f / 623f, UiScale.forFramebuffer(854, 480), 1e-6); // the default 854 x 480 window
		assertEquals(0.7705, UiScale.forFramebuffer(854, 480), 1e-4);
		// Narrow windows shrink by width: 360 + 2 * 24 = 408.
		assertEquals(400f / 408f, UiScale.forFramebuffer(400, 1080), 1e-6);
		// Tall and narrow: the base would be 2, the width allows 1.5.
		assertEquals(612f / 408f, UiScale.forFramebuffer(612, 2160), 1e-6);
	}

	@Test
	void forFramebufferMakesThePanelAndMarginsFit() {
		for (int h = 300; h <= 2400; h += 7) {
			for (int w : new int[] {420, 854, 1280, 1920, 3840}) {
				float s = UiScale.forFramebuffer(w, h);
				assertTrue(623 * s <= h + 1e-3 && 408 * s <= w + 1e-3, w + "x" + h + " s=" + s);
				assertTrue(s <= UiScale.base(h));
			}
		}
		assertThrows(IllegalArgumentException.class, () -> UiScale.forFramebuffer(0, 480));
	}
}
