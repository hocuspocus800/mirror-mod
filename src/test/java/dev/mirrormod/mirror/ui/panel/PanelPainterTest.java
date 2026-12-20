package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.PanelModel.ListMode;
import dev.mirrormod.mirror.ui.panel.PanelModel.Row;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

class PanelPainterTest {
	private final PanelLayout layout = new PanelLayout(1f);
	private final PanelPainter painter = new PanelPainter(layout, Samples.TEXT);

	private int[] paint(PanelModel m) {
		try (UiCanvas c = painter.newCanvas()) {
			painter.paint(c, m);
			return c.pixels().clone();
		}
	}

	/** Pixel at panel-local (x, y) of a painted texture. */
	private int at(int[] px, int x, int y) {
		return px[(layout.textureOffsetY() + y) * layout.textureWidth() + layout.textureOffsetX() + x];
	}

	private static int over(int top, int bottom) {
		return UiCanvas.srcOver(top, bottom);
	}

	private static void assertColor(int expected, int actual, String what) {
		for (int shift = 0; shift <= 24; shift += 8) {
			int e = (expected >>> shift) & 0xFF, a = (actual >>> shift) & 0xFF;
			assertTrue(Math.abs(e - a) <= 1, what + String.format(": expected #%08x, got #%08x", expected, actual));
		}
	}

	@Test
	void fillsAndBordersFollowTheTokens() {
		int[] px = paint(Samples.settingsOpen());
		int list = over(Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_PANEL);
		assertColor(Tokens.COLOR_PANEL, at(px, 100, 40), "header");
		assertColor(over(Tokens.COLOR_BORDER_PANEL, Tokens.COLOR_PANEL), at(px, 0, 300), "panel border, over the fill");
		assertColor(over(Tokens.COLOR_BORDER_DIVIDER, Tokens.COLOR_PANEL), at(px, 100, 57), "header divider");
		assertColor(over(Tokens.COLOR_BORDER_DIVIDER, list), at(px, 17, 200), "list border over the list fill");
		assertColor(list, at(px, 100, 105), "list fill");
		assertColor(over(Tokens.COLOR_ACCENT_SOFT, list), at(px, 260, 110), "selected row");
		assertColor(over(Tokens.COLOR_SURFACE_ROW_HOVER, list), at(px, 260, 242), "hovered row 4");
		assertColor(list, at(px, 260, 154), "default row 2: no fill");
		assertColor(over(Tokens.COLOR_SURFACE_TILE, over(Tokens.COLOR_ACCENT_SOFT, list)), at(px, 34, 117), "tile on the selected row");
		assertColor(over(Tokens.COLOR_SCROLLBAR, list), at(px, 337, 200), "scrollbar thumb");
		assertColor(Tokens.COLOR_ACCENT, at(px, 270, 29), "toggle on");
		assertColor(Tokens.COLOR_TOGGLE_KNOB_ON, at(px, 293, 29), "knob on");
		assertColor(Tokens.COLOR_STATUS_LIVE, at(px, 20, 348), "live dot");
		assertColor(Tokens.COLOR_ACCENT, at(px, 100, 416), "slider fill");
		assertColor(Tokens.COLOR_WHITE, at(px, 335, 416), "slider thumb");
		assertColor(over(Tokens.COLOR_SURFACE_BUTTON, Tokens.COLOR_PANEL), at(px, 30, 494), "reset fill");
		assertColor(over(Tokens.COLOR_BORDER_BUTTON, over(Tokens.COLOR_SURFACE_BUTTON, Tokens.COLOR_PANEL)), at(px, 100, 476), "reset border");
		assertColor(over(Tokens.COLOR_BORDER_KEYCAP, Tokens.COLOR_PANEL), at(px, 273, 550), "key cap border");
		assertColor(Tokens.COLOR_PANEL, at(px, 275, 550), "key cap has no fill");
		assertEquals(0xFF, at(px, 180, 0) >>> 24, "panel edge opaque");
	}

	@Test
	void shadowSurroundsThePanelInsideTheTexture() {
		int[] px = paint(Samples.settingsOpen());
		int w = layout.textureWidth();
		assertEquals(0, px[0], "texture corner: nothing");
		int below = px[(layout.textureOffsetY() + 575 + 16) * w + layout.textureOffsetX() + 180] >>> 24;
		int above = px[(layout.textureOffsetY() - 8) * w + layout.textureOffsetX() + 180] >>> 24;
		int left = px[(layout.textureOffsetY() + 300) * w + layout.textureOffsetX() - 8] >>> 24;
		assertTrue(below > left && left > above && above > 0, "offset (0, 16): " + below + " > " + left + " > " + above);
		assertTrue(below < 0x73, "never darker than the 45% shadow colour");
		for (int p : px) {
			assertTrue((p & 0xFFFFFF) == 0 || (p >>> 24) > 0, "premultiplied: no colour without alpha");
		}
	}

	@Test
	void repaintsAreDeterministicAndOnlyTouchWhatChanged() {
		int[] a = paint(Samples.settingsOpen());
		assertArrayEquals(a, paint(Samples.settingsOpen()), "same model, same pixels (and the cached shadow holds)");
		int[] b = paint(Samples.settingsOpen().withHover(PanelTarget.NONE));
		Rect row4 = layout.row(3, 0);
		for (int y = 0; y < 575; y++) {
			for (int x = 0; x < 360; x++) {
				if (!row4.contains(x, y)) {
					assertEquals(at(a, x, y), at(b, x, y), "unhovering row 4 changed (" + x + ", " + y + ")");
				}
			}
		}
		assertNotEquals(at(a, 260, 242), at(b, 260, 242));
	}

	@Test
	void preparingAheadGivesTheSamePixels() {
		PanelPainter prepared = new PanelPainter(layout, Samples.TEXT);
		prepared.prepare();
		prepared.prepare(); // twice is harmless
		try (UiCanvas c = prepared.newCanvas()) {
			prepared.paint(c, Samples.settingsOpen());
			assertArrayEquals(paint(Samples.settingsOpen()), c.pixels());
		}
	}

	@Test
	void theThumbShadowStopsAtTheOpacitySectionsEdges() {
		// At 100 % the thumb ends at the section's right edge (x 343) and its shadow would hang below y 426.
		int[] px = paint(Samples.settingsOpen());
		Rect thumb = layout.sliderThumb(layout.slider(), 100);
		Rect section = layout.opacitySection();
		assertEquals(section.right(), thumb.right());
		int cx = thumb.x() + thumb.w() / 2;
		assertTrue((at(px, cx, section.bottom() - 1) & 0xFF) < (Tokens.COLOR_PANEL & 0xFF),
				"inside the section the shadow shows under the thumb");
		for (int y = section.bottom(); y < section.bottom() + 8; y++) {
			assertColor(Tokens.COLOR_PANEL, at(px, cx, y), "below the section, y " + y);
		}
		for (int y = thumb.y(); y < thumb.bottom(); y++) {
			assertColor(Tokens.COLOR_PANEL, at(px, section.right(), y), "right of the section, y " + y);
		}
	}

	@Test
	void resetHasDefaultHoverAndPressedLooks() {
		PanelModel m = Samples.settingsOpen().withHover(PanelTarget.NONE);
		int base = at(paint(m), 30, 494);
		int hover = at(paint(m.withHover(PanelTarget.RESET)), 30, 494);
		int pressed = at(paint(m.withHover(PanelTarget.RESET).withPressed(PanelTarget.RESET)), 30, 494);
		int pressedOutside = at(paint(m.withPressed(PanelTarget.RESET)), 30, 494);
		assertColor(over(Tokens.COLOR_SURFACE_BUTTON_HOVER, Tokens.COLOR_PANEL), hover, "hover");
		assertColor(over(Tokens.COLOR_SURFACE_BUTTON_PRESSED, Tokens.COLOR_PANEL), pressed, "pressed");
		assertEquals(pressed, pressedOutside, "pressed shows while held, wherever the pointer is");
		assertTrue((base & 0xFF) < (hover & 0xFF) && (hover & 0xFF) < (pressed & 0xFF));
	}

	@Test
	void closeAndRefreshHover() {
		PanelModel m = Samples.settingsOpen().withHover(PanelTarget.NONE);
		assertColor(Tokens.COLOR_PANEL, at(paint(m), 320, 17), "close default: no fill");
		assertColor(over(Tokens.COLOR_SURFACE_ICON_HOVER, Tokens.COLOR_PANEL), at(paint(m.withHover(PanelTarget.CLOSE)), 320, 17), "close hover");
		assertColor(Tokens.COLOR_PANEL, at(paint(m), 318, 73), "refresh default: no fill");
		assertColor(over(Tokens.COLOR_SURFACE_ICON_HOVER, Tokens.COLOR_PANEL), at(paint(m.withHover(PanelTarget.REFRESH)), 318, 73), "refresh hover");
	}

	@Test
	void toggleOff() {
		int[] px = paint(Samples.settingsOpen().withMirrorEnabled(false));
		assertColor(over(Tokens.COLOR_TOGGLE_TRACK_OFF, Tokens.COLOR_PANEL), at(px, 300, 29), "track off");
		assertColor(Tokens.COLOR_TOGGLE_KNOB_OFF, at(px, 277, 29), "knob off, left");
	}

	@Test
	void sizeValueTurnsAccentWhileResizing() {
		Rect value = layout.sizeValue();
		int bluish = 0, bluishNormal = 0;
		int[] normal = paint(Samples.settingsOpen());
		int[] accent = paint(Samples.resizing());
		for (int y = value.y(); y < value.bottom(); y++) {
			for (int x = value.x() - 10; x < value.right(); x++) {
				int a = at(accent, x, y), n = at(normal, x, y);
				if ((a & 0xFF) - ((a >> 16) & 0xFF) > 60) {
					bluish++;
				}
				if ((n & 0xFF) - ((n >> 16) & 0xFF) > 60) {
					bluishNormal++;
				}
			}
		}
		assertTrue(bluish > 20 && bluishNormal == 0, bluish + " / " + bluishNormal);
	}

	@Test
	void longTitlesAreTruncatedInsideTheirColumn() {
		Row longRow = new Row("V", "A very long window title that goes on and on and on and on — and on", "An app name that is also far too long to fit");
		PanelModel m = Samples.settingsOpen().withHover(PanelTarget.NONE).withList(ListMode.ROWS, List.of(longRow, longRow), 0);
		int[] px = paint(m);
		int list = over(Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_PANEL);
		Rect selected = layout.row(0, 0), plain = layout.row(1, 0);
		int selectedFill = at(px, 290, selected.y() + 3);
		for (int y = plain.y(); y < plain.bottom(); y++) {
			for (int x = layout.rowTitle(plain, false).right() + 1; x < plain.right(); x++) {
				assertColor(list, at(px, x, y), "nothing right of the default row's text column");
			}
		}
		Rect check = layout.rowCheck(selected);
		for (int y = selected.y() + 1; y < selected.bottom() - 1; y++) {
			for (int x = layout.rowTitle(selected, true).right() + 1; x < check.x() - 1; x++) {
				assertColor(selectedFill, at(px, x, y), "the selected row's text stops before the check");
			}
		}
		int checkInk = 0;
		for (int y = check.y(); y < check.bottom(); y++) {
			for (int x = check.x(); x < check.right(); x++) {
				if (at(px, x, y) == Tokens.COLOR_ACCENT) {
					checkInk++;
				}
			}
		}
		assertTrue(checkInk > 3, "check drawn: " + checkInk);
	}

	@Test
	void noScrollbarWithFiveRowsOrFewer() {
		PanelModel m = Samples.settingsOpen().withList(ListMode.ROWS, Samples.SCREEN_ROWS.subList(0, 5), 0);
		int list = over(Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_PANEL);
		int[] px = paint(m);
		for (int y = 108; y < 326; y++) {
			assertColor(list, at(px, 337, y), "no thumb at y " + y);
		}
	}

	@Test
	void scrolledListShowsLaterRowsClipped() {
		PanelModel m = Samples.settingsOpen().withHover(PanelTarget.NONE).withScrollPx(22);
		int[] px = paint(m);
		int list = over(Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_PANEL);
		assertColor(list, at(px, 260, 105), "rows clipped above the rows' area");
		assertColor(over(Tokens.COLOR_ACCENT_SOFT, list), at(px, 260, 108), "the selected row scrolled half out");
		assertColor(list, at(px, 260, 329), "rows clipped below the rows' area");
		assertTrue(layout.scrollThumb(7, 22).y() > 108);
		assertColor(over(Tokens.COLOR_SCROLLBAR, list), at(px, 337, layout.scrollThumb(7, 22).y() + 2), "thumb moved");
	}

	@Test
	void messagesReplaceTheList() {
		for (PanelModel m : List.of(Samples.noWindows(), Samples.unavailableList())) {
			int[] px = paint(m);
			int list = over(Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_PANEL);
			assertColor(list, at(px, 34, 120), "no tile where row 1 would be");
			int ink = 0;
			for (int y = 150; y < 280; y++) {
				for (int x = 30; x < 330; x++) {
					if (at(px, x, y) != list) {
						ink++;
					}
				}
			}
			assertTrue(ink > 500, m.listMode() + " message drawn: " + ink);
		}
	}

	@Test
	void paintsAtOtherScalesWithCrispHairlines() {
		for (float s : new float[] {UiScale.forFramebuffer(854, 480), 1.25f, 2f}) {
			PanelLayout l = new PanelLayout(s);
			PanelPainter p = new PanelPainter(l, Samples.TEXT);
			try (UiCanvas c = p.newCanvas()) {
				p.paint(c, Samples.settingsOpen());
				int divider = over(Tokens.COLOR_BORDER_DIVIDER, Tokens.COLOR_PANEL);
				Rect d = l.headerDivider();
				for (int y = d.y(); y < d.bottom(); y++) {
					for (int x = d.x() + 20; x < d.right() - 20; x++) {
						assertColor(divider, c.pixels()[(l.textureOffsetY() + y) * c.width() + l.textureOffsetX() + x],
								"divider row " + y + " at s=" + s);
					}
				}
				int above = c.pixels()[(l.textureOffsetY() + d.y() - 1) * c.width() + l.textureOffsetX() + 100];
				int below = c.pixels()[(l.textureOffsetY() + d.bottom()) * c.width() + l.textureOffsetX() + 100];
				assertColor(Tokens.COLOR_PANEL, above, "no blur above the divider at s=" + s);
				assertColor(Tokens.COLOR_PANEL, below, "no blur below the divider at s=" + s);
			}
		}
	}

	@Test
	void rejectsACanvasOfTheWrongSize() {
		try (UiCanvas c = new UiCanvas(360, 575)) {
			assertThrows(IllegalArgumentException.class, () -> painter.paint(c, Samples.settingsOpen()));
		}
	}
}
