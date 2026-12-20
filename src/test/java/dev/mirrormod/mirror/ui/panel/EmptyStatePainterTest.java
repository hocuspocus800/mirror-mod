package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.EmptyStatePainter.Column;
import dev.mirrormod.mirror.ui.panel.EmptyStatePainter.Kind;
import dev.mirrormod.mirror.ui.panel.EmptyStatePainter.Lines;
import dev.mirrormod.mirror.ui.raster.Tokens;

class EmptyStatePainterTest {
	private final EmptyStatePainter painter = new EmptyStatePainter(1f, Samples.TEXT);

	/** Pixel of the column at frame coordinates, or 0 outside its image. */
	private static int at(Column c, int fx, int fy) {
		int x = fx - c.x(), y = fy - c.y();
		if (x < 0 || y < 0 || x >= c.image().width() || y >= c.image().height()) {
			return 0;
		}
		return c.image().pixels()[y * c.image().width() + x];
	}

	private static boolean inkInRows(Column c, int frameW, int y0, int y1) {
		for (int y = y0; y < y1; y++) {
			for (int x = 0; x < frameW; x++) {
				if ((at(c, x, y) >>> 24) > 200) {
					return true;
				}
			}
		}
		return false;
	}

	@Test
	void column640x360() {
		Column c = painter.paint(Kind.NO_SELECTION, 640, 360);
		assertEquals(Lines.ICON_TITLE_BODY, c.lines());
		// Icon at (304, 135): its top stroke (y 6 of 32, 2 wide) is muted.
		assertEquals(Tokens.COLOR_MUTED, at(c, 320, 141));
		assertTrue(!inkInRows(c, 640, 0, 135) && !inkInRows(c, 640, 226, 360), "nothing outside the column");
		assertTrue(inkInRows(c, 640, 179, 199), "title y 179..199");
		assertTrue(inkInRows(c, 640, 207, 225), "body y 207..225");
		assertTrue(!inkInRows(c, 640, 168, 178) && !inkInRows(c, 640, 200, 206), "gaps 12 and 8");
		assertTrue(c.x() >= 0 && c.y() >= 0 && c.x() + c.image().width() <= 640 && c.y() + c.image().height() <= 360);
	}

	@Test
	void column320x180() {
		Column c = painter.paint(Kind.WINDOW_CLOSED, 320, 180);
		assertEquals(Lines.ICON_TITLE_BODY, c.lines());
		assertEquals(Tokens.COLOR_MUTED, at(c, 160, 51), "icon at (144, 45)");
		assertTrue(inkInRows(c, 320, 89, 109) && inkInRows(c, 320, 117, 135));
	}

	@Test
	void dropsTheBodyThenTheTitleWhenTheFrameIsTooSmall() {
		// The NO_SELECTION body is about 267 wide, the title about 143; the column is 90 / 64 / 32 high; margin 12.
		assertEquals(Lines.ICON_TITLE_BODY, painter.linesFor(Kind.NO_SELECTION, 292, 114));
		assertEquals(Lines.ICON_TITLE, painter.linesFor(Kind.NO_SELECTION, 290, 114), "body too wide");
		assertEquals(Lines.ICON_TITLE, painter.linesFor(Kind.NO_SELECTION, 300, 113), "body too low");
		assertEquals(Lines.ICON_TITLE, painter.linesFor(Kind.NO_SELECTION, 168, 88));
		assertEquals(Lines.ICON, painter.linesFor(Kind.NO_SELECTION, 160, 90), "the minimum 160-wide 16:9 frame");
		assertEquals(Lines.ICON, painter.linesFor(Kind.NO_SELECTION, 300, 87));
		Column small = painter.paint(Kind.NO_SELECTION, 160, 90);
		assertEquals(Tokens.COLOR_MUTED, at(small, 80, 29 + 6), "icon centred: (64, 29)");
		assertTrue(!inkInRows(small, 160, 62, 90), "no text");
	}

	@Test
	void tinyFramesClipTheIcon() {
		Column c = painter.paint(Kind.WINDOW_CLOSED, 20, 10);
		assertEquals(Lines.ICON, c.lines());
		assertTrue(c.x() >= 0 && c.y() >= 0 && c.image().width() <= 20 && c.image().height() <= 10);
	}

	@Test
	void scales() {
		float s = 2f;
		EmptyStatePainter two = new EmptyStatePainter(s, Samples.TEXT);
		Column c = two.paint(Kind.NO_SELECTION, 1280, 720);
		assertEquals(Lines.ICON_TITLE_BODY, c.lines());
		assertEquals(Tokens.COLOR_MUTED, at(c, 640, 270 + UiScale.px(6, s) + 1), "icon at (608, 270)");
	}
}
