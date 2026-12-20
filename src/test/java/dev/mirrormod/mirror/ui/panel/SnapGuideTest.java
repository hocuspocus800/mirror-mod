package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.raster.Tokens;

class SnapGuideTest {
	@Test
	void verticalBandAndLine() {
		SnapGuide.Guide g = SnapGuide.vertical(960, 1080, 1f);
		assertEquals(new Rect(959, 0, 3, 1080), g.band());
		assertEquals(new Rect(960, 0, 1, 1080), g.line());
		assertEquals(Tokens.COLOR_FRAME_GUIDE_EDGE, SnapGuide.BAND_COLOR);
		assertEquals(Tokens.COLOR_ACCENT, SnapGuide.LINE_COLOR);
	}

	@Test
	void horizontalIsTheSameRotatedAndBothScale() {
		SnapGuide.Guide h = SnapGuide.horizontal(540, 1920, 1f);
		assertEquals(new Rect(0, 539, 1920, 3), h.band());
		assertEquals(new Rect(0, 540, 1920, 1), h.line());
		SnapGuide.Guide v2 = SnapGuide.vertical(1920, 2160, 2f);
		assertEquals(new Rect(1918, 0, 6, 2160), v2.band());
		assertEquals(new Rect(1920, 0, 2, 2160), v2.line());
	}
}
