package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

class BadgePainterTest {
	private final BadgePainter badge = new BadgePainter(1f, Samples.TEXT);

	@Test
	void hugsItsText() {
		String label = badge.label(936, 527);
		assertEquals("936 × 527", label);
		assertEquals(83, badge.width(label));
		assertEquals(26, badge.height());
		UiCanvas c = badge.paint(label);
		assertEquals(83, c.width());
		assertEquals(26, c.height());
		assertEquals(Tokens.COLOR_PANEL, c.pixels()[13 * 83 + 4], "opaque panel fill");
		assertEquals(UiCanvas.srcOver(Tokens.COLOR_BORDER_BADGE, Tokens.COLOR_PANEL), c.pixels()[13 * 83], "border");
		assertEquals(0, c.pixels()[0] >>> 24, 8, "rounded corner");
		assertEquals(98, badge.width(badge.label(1936, 1527)), "two more mono digits: ceil(11 * 7.2 + 18)");
		assertEquals(166, new BadgePainter(2f, Samples.TEXT).width(label));
	}
}
