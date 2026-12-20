package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.core.Corner;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

class ChromePainterTest {
	private final ChromePainter chrome = new ChromePainter(1f);

	@Test
	void outlineAndShadowLineAroundTheMirror() {
		// Mirror at (24, 24), 640 x 360: accent x 22..24 and 664..666, y 22..24 and 384..386; shadow x 21, 666, y 21, 386.
		List<ChromePainter.Fill> fills = chrome.outline(new Rect(24, 24, 640, 360));
		int shadow = Tokens.COLOR_FRAME_OUTLINE_SHADOW, accent = Tokens.COLOR_ACCENT;
		assertEquals(List.of(
				new ChromePainter.Fill(new Rect(21, 21, 646, 1), shadow),
				new ChromePainter.Fill(new Rect(21, 386, 646, 1), shadow),
				new ChromePainter.Fill(new Rect(21, 22, 1, 364), shadow),
				new ChromePainter.Fill(new Rect(666, 22, 1, 364), shadow),
				new ChromePainter.Fill(new Rect(22, 22, 644, 2), accent),
				new ChromePainter.Fill(new Rect(22, 384, 644, 2), accent),
				new ChromePainter.Fill(new Rect(22, 24, 2, 360), accent),
				new ChromePainter.Fill(new Rect(664, 24, 2, 360), accent)), fills);
		for (int i = 0; i < fills.size(); i++) {
			for (int j = i + 1; j < fills.size(); j++) {
				assertTrue(fills.get(i).rect().intersect(fills.get(j).rect()).isEmpty(), "no overlap, no double blending");
			}
		}
	}

	@Test
	void handlesCentredOnTheOutline() {
		Rect mirror = new Rect(24, 24, 640, 360);
		assertEquals(new Rect(16, 16, 14, 14), chrome.handleRect(Corner.TL, mirror, false));
		assertEquals(new Rect(658, 16, 14, 14), chrome.handleRect(Corner.TR, mirror, false));
		assertEquals(new Rect(16, 378, 14, 14), chrome.handleRect(Corner.BL, mirror, false));
		assertEquals(new Rect(658, 378, 14, 14), chrome.handleRect(Corner.BR, mirror, false));
		Rect resized = new Rect(24, 24, 936, 527);
		assertEquals(new Rect(952, 543, 18, 18), chrome.handleRect(Corner.BR, resized, true));
		assertEquals(new Rect(954, 16, 14, 14), chrome.handleRect(Corner.TR, resized, false));
		assertEquals(new Rect(16, 545, 14, 14), chrome.handleRect(Corner.BL, resized, false));
		ChromePainter two = new ChromePainter(2f);
		assertEquals(new Rect(48 - 2 - 14, 48 - 2 - 14, 28, 28), two.handleRect(Corner.TL, new Rect(48, 48, 1280, 720), false));
	}

	@Test
	void handleImages() {
		UiCanvas rest = chrome.handle(false);
		assertSame(rest, chrome.handle(false), "cached");
		assertEquals(14, rest.width());
		assertEquals(Tokens.COLOR_WHITE, rest.pixels()[7 * 14 + 7], "rest body white");
		assertEquals(Tokens.COLOR_ACCENT, rest.pixels()[7 * 14 + 2], "rest border accent, 2 px inside the body");
		assertEquals(0x80, rest.pixels()[7 * 14] >>> 24, 1, "ring: black 50%");
		UiCanvas active = chrome.handle(true);
		assertEquals(18, active.width());
		assertEquals(Tokens.COLOR_ACCENT, active.pixels()[9 * 18 + 9], "active body accent");
		assertEquals(Tokens.COLOR_WHITE, active.pixels()[9 * 18 + 2], "active border white");
		assertEquals(0x80, active.pixels()[9 * 18] >>> 24, 1);
		assertEquals(36, new ChromePainter(2f).handle(true).width());
	}
}
