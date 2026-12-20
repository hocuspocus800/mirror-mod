package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorGeometry;
import dev.mirrormod.mirror.ui.UiScale;

class PanelLayoutTest {
	private final PanelLayout l = new PanelLayout(1f);

	/** The design's rectangles, panel-local, in design pixels at UI scale 1. */
	@Test
	void atScaleOneTheRectanglesAreTheDesignValues() {
		assertEquals(360, l.width());
		assertEquals(575, l.height());
		assertEquals(1, l.hairline());
		assertEquals(new Rect(1, 1, 358, 56), l.header());
		assertEquals(new Rect(17, 19, 238, 20), l.title());
		assertEquals(new Rect(267, 19, 36, 20), l.toggle());
		assertEquals(new Rect(315, 13, 32, 32), l.close());
		assertEquals(new Rect(323, 21, 16, 16), l.buttonIcon(l.close(), 32));
		assertEquals(new Rect(1, 57, 358, 1), l.headerDivider());
		assertEquals(new Rect(17, 74, 326, 20), l.windowLabelRow());
		assertEquals(new Rect(315, 70, 28, 28), l.refresh());
		assertEquals(new Rect(321, 76, 16, 16), l.buttonIcon(l.refresh(), 28));
		assertEquals(new Rect(17, 102, 326, 230), l.listBox());
		for (int i = 0; i < 5; i++) {
			assertEquals(new Rect(22, 107 + 44 * i, 309, 44), l.row(i, 0), "row " + i);
		}
		assertEquals(new Rect(17, 340, 326, 16), l.status());
		assertEquals(new Rect(17, 345, 6, 6), l.statusDot(l.status()));
		assertEquals(29, l.statusLabel(l.status()).x());
		assertEquals(new Rect(17, 341, 326, 14), l.statusDetail(l.status()));
		assertEquals(new Rect(17, 376, 326, 20), l.opacityLabelRow());
		assertEquals(new Rect(314, 378, 29, 16), l.opacityValue());
		assertEquals(new Rect(17, 406, 326, 20), l.slider());
		assertEquals(new Rect(17, 376, 326, 50), l.opacitySection(), "label row to slider bottom");
		assertEquals(new Rect(17, 414, 326, 4), l.sliderTrack(l.slider()));
		assertEquals(new Rect(17, 446, 326, 20), l.sizeLabelRow());
		assertEquals(new Rect(278, 448, 65, 16), l.sizeValue());
		assertEquals(new Rect(17, 476, 326, 36), l.reset());
		assertEquals(new Rect(17, 486, 326, 16), l.buttonLabel(l.reset()));
		assertEquals(new Rect(1, 528, 358, 1), l.footerDivider());
		assertEquals(new Rect(1, 529, 358, 45), l.footer());
		assertEquals(new Rect(17, 543, 244, 17), l.hint());
		assertEquals(new Rect(273, 541, 32, 21), l.keyCap());
		assertEquals(new Rect(279, 543, 20, 17), l.keyCapText(l.keyCap()));
		assertEquals(new Rect(311, 543, 32, 17), l.closeHint());
	}

	/** Inside the toggle and a row, at UI scale 1. */
	@Test
	void insideControlsAtScaleOne() {
		assertEquals(new Rect(285, 21, 16, 16), l.toggleKnob(l.toggle(), true));
		assertEquals(new Rect(269, 21, 16, 16), l.toggleKnob(l.toggle(), false));
		Rect row = l.row(0, 0);
		assertEquals(new Rect(32, 115, 28, 28), l.rowTile(row));
		assertEquals(new Rect(32, 121, 28, 16), l.rowTileLetter(row));
		assertEquals(new Rect(70, 114, 251, 16), l.rowTitle(row, false));
		assertEquals(new Rect(70, 114, 217, 16), l.rowTitle(row, true));
		assertEquals(new Rect(70, 130, 251, 14), l.rowApp(row, false));
		assertEquals(new Rect(297, 121, 16, 16), l.rowCheck(row));
		assertEquals(new Rect(18, 107, 324, 220), l.listViewport());
	}

	/** The panel's size from the layout placed by {@link MirrorGeometry#panelDefault}, the one placement rule. */
	@Test
	void defaultPositionIsTwentyFourFromTheRightAndCentredRoundingDown() {
		assertEquals(new IntRect(1536, 252, 360, 575), new MirrorGeometry(1920, 1080, 1f).panelDefault(l.width(), l.height()));
		PanelLayout big = new PanelLayout(2f);
		assertEquals(new IntRect(3840 - 48 - 720, (2160 - 1150) / 2, 720, 1150),
				new MirrorGeometry(3840, 2160, 2f).panelDefault(big.width(), big.height()));
		float s = UiScale.forFramebuffer(854, 480);
		PanelLayout small = new PanelLayout(s);
		IntRect spot = new MirrorGeometry(854, 480, s).panelDefault(small.width(), small.height());
		assertTrue(spot.y() >= UiScale.px(24, s) - 1, "fits with its margin: " + spot);
		assertTrue(spot.bottom() <= 480 && spot.right() == 854 - UiScale.px(24, s), "on screen: " + spot);
	}

	@Test
	void textureHasRoomForTheShadow() {
		// 3 sigma of the blur (40 / 2.4 * 3 = 50) around the panel, the shadow 16 lower.
		assertEquals(50, l.textureOffsetX());
		assertEquals(34, l.textureOffsetY());
		assertEquals(460, l.textureWidth());
		assertEquals(34 + 575 + 66, l.textureHeight());
		PanelLayout two = new PanelLayout(2f);
		assertEquals(100, two.textureOffsetX());
		assertEquals(68, two.textureOffsetY());
		assertEquals(720 + 200, two.textureWidth());
	}

	@Test
	void otherScalesSnapEveryEdgeAndKeepHairlinesWhole() {
		for (float s : new float[] {480f / 623f, 0.9f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f}) {
			PanelLayout p = new PanelLayout(s);
			String at = "s=" + s;
			assertEquals(UiScale.px(360, s), p.width(), at);
			assertEquals(UiScale.px(575, s), p.height(), at);
			assertEquals(UiScale.stroke(1, s), p.hairline(), at);
			assertEquals(p.hairline(), p.headerDivider().h(), at);
			assertEquals(p.header().bottom(), p.headerDivider().y(), at);
			assertEquals(p.footerDivider().bottom(), p.footer().y(), at);
			assertEquals(p.hairline(), p.header().x(), "header starts inside the border " + at);
			for (Rect r : List.of(p.header(), p.title(), p.toggle(), p.close(), p.refresh(), p.listBox(), p.status(),
					p.slider(), p.reset(), p.footer(), p.hint(), p.keyCap(), p.closeHint())) {
				assertTrue(p.panel().intersect(r).equals(r), r + " inside the panel " + at);
			}
			Rect v = p.listViewport();
			assertEquals(p.listBox().x() + p.hairline(), v.x(), at);
			assertTrue(v.bottom() <= p.listBox().bottom() - p.hairline(), at);
			assertEquals(UiScale.px(44, s), p.rowPitch(), at);
			assertEquals(p.row(0, 0).bottom(), p.row(1, 0).y(), "rows stack without gaps " + at);
			assertEquals(p.row(0, 0).y(), v.y(), at);
			assertEquals(p.row(4, 0).bottom(), v.bottom(), "exactly five rows show " + at);
			Rect thumb = p.sliderThumb(p.slider(), 100);
			assertEquals(p.slider().right(), thumb.right(), "thumb at 100% ends at the right edge " + at);
		}
	}

	// ---- Hit testing ----

	@Test
	void hitTestingFindsEveryControl() {
		assertEquals(PanelTarget.NONE, l.hit(-1, 10, 7, 0));
		assertEquals(PanelTarget.NONE, l.hit(360, 10, 7, 0));
		assertEquals(PanelTarget.NONE, l.hit(10, 575, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(0, 30, 7, 0), "the border");
		assertEquals(PanelTarget.PANEL, l.hit(0.5, 0.5, 7, 0), "corner of the bounding box still absorbs the click");
		assertEquals(PanelTarget.HEADER_DRAG, l.hit(100, 30, 7, 0));
		assertEquals(PanelTarget.HEADER_DRAG, l.hit(1, 1, 7, 0));
		assertEquals(PanelTarget.HEADER_DRAG, l.hit(310, 30, 7, 0), "between toggle and close");
		assertEquals(PanelTarget.TOGGLE, l.hit(267, 19, 7, 0));
		assertEquals(PanelTarget.TOGGLE, l.hit(302.9, 38.9, 7, 0));
		assertEquals(PanelTarget.HEADER_DRAG, l.hit(303, 30, 7, 0));
		assertEquals(PanelTarget.CLOSE, l.hit(315, 13, 7, 0));
		assertEquals(PanelTarget.CLOSE, l.hit(346, 44, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(100, 57.5, 7, 0), "the divider is not the header");
		assertEquals(PanelTarget.REFRESH, l.hit(320, 72, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(100, 84, 7, 0), "the WINDOW label");
		assertEquals(PanelTarget.SLIDER, l.hit(17, 406, 7, 0));
		assertEquals(PanelTarget.SLIDER, l.hit(342, 425, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(100, 426, 7, 0));
		assertEquals(PanelTarget.RESET, l.hit(100, 490, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(300, 550, 7, 0), "the footer key cap is static");
		assertEquals(PanelTarget.PANEL, l.hit(100, 348, 7, 0), "the status line");
	}

	@Test
	void rowHitsRespectScrollAndTheListClip() {
		assertEquals(PanelTarget.row(0), l.hit(100, 107, 7, 0));
		assertEquals(PanelTarget.row(0), l.hit(100, 150.9, 7, 0));
		assertEquals(PanelTarget.row(1), l.hit(100, 151, 7, 0));
		assertEquals(PanelTarget.row(4), l.hit(100, 300, 7, 0));
		assertEquals(PanelTarget.PANEL, l.hit(100, 105, 7, 0), "list padding above row 1");
		assertEquals(PanelTarget.PANEL, l.hit(100, 328, 7, 0), "list padding below row 5: row 6 does not peek in");
		assertEquals(PanelTarget.PANEL, l.hit(21, 120, 7, 0), "list padding left of the rows");
		assertEquals(PanelTarget.PANEL, l.hit(335, 120, 7, 0), "the scrollbar column");
		// Scrolled by one row: the second row is on top.
		assertEquals(PanelTarget.row(1), l.hit(100, 120, 7, 44));
		// Scrolled by half a row: row 0 shows partly, clipped to the rows' area.
		assertEquals(PanelTarget.row(0), l.hit(100, 107, 7, 22));
		assertEquals(PanelTarget.PANEL, l.hit(100, 106, 7, 22), "clipped above the rows' area");
		assertEquals(PanelTarget.row(5), l.hit(100, 326, 7, 22), "half of row 6 shows at the bottom");
		assertEquals(PanelTarget.PANEL, l.hit(100, 327.5, 7, 22), "but not below the rows' area");
		// Fewer rows than room.
		assertEquals(PanelTarget.PANEL, l.hit(100, 200, 2, 0));
		assertEquals(PanelTarget.PANEL, l.hit(100, 120, 0, 0), "a message shows instead of rows");
		assertEquals(PanelTarget.PANEL, l.hit(100, 120, Samples.noWindows()));
		assertEquals(PanelTarget.row(0), l.hit(100, 120, Samples.pausedList()));
	}

	// ---- Scrolling and the scrollbar ----

	@Test
	void scrollIsClampedAndOneNotchIsOneRow() {
		assertEquals(0, l.maxScroll(5));
		assertEquals(0, l.maxScroll(0));
		assertEquals(88, l.maxScroll(7));
		assertEquals(44, l.scrollBy(0, -1, 7), "wheel towards the user: later rows");
		assertEquals(88, l.scrollBy(0, -5, 7));
		assertEquals(0, l.scrollBy(44, 1, 7));
		assertEquals(0, l.scrollBy(44, 3, 7));
		assertEquals(22, l.scrollBy(0, -0.5, 7), "fractional trackpad deltas");
		assertEquals(0, l.scrollBy(0, -1, 5), "nothing to scroll with five rows");
		assertEquals(88, l.clampScroll(500, 7));
		assertEquals(0, l.clampScroll(500, 3));
		PanelLayout two = new PanelLayout(2f);
		assertEquals(88, two.scrollBy(0, -1, 7));
		assertEquals(176, two.maxScroll(7));
	}

	@Test
	void scrollbarThumbShowsTheVisibleShareOfTheRows() {
		assertTrue(l.scrollThumb(5, 0).isEmpty());
		assertTrue(l.scrollThumb(0, 0).isEmpty());
		assertTrue(!l.hasScrollbar(5) && l.hasScrollbar(6));
		// Track y 108..326 (218), length round(218 * 5 / n).
		assertEquals(new Rect(336, 108, 3, 156), l.scrollThumb(7, 0));
		assertEquals(new Rect(336, 326 - 156, 3, 156), l.scrollThumb(7, 88));
		assertEquals(108 + 31, l.scrollThumb(7, 44).y(), "half way: half of the free 62");
		assertEquals(136, l.scrollThumb(8, 0).h());
		assertEquals(182, l.scrollThumb(6, 0).h());
		assertEquals(16, l.scrollThumb(100, 0).h(), "at least 16");
		assertEquals(326, l.scrollThumb(100, l.maxScroll(100)).bottom());
		assertEquals(l.scrollThumb(7, 88), l.scrollThumb(7, 1000), "clamped");
	}

	// ---- Slider ----

	@Test
	void sliderThumbFollowsTheFormulaSnapped() {
		Rect s = l.slider();
		assertEquals(17 + 8 + 310, l.sliderThumbCenter(s, 100));
		assertEquals(17 + 8, l.sliderThumbCenter(s, 10));
		assertEquals(17 + 180, l.sliderThumbCenter(s, 60), "8 + 50 / 90 * 310 = 180.2, snapped");
		assertEquals(new Rect(327, 408, 16, 16), l.sliderThumb(s, 100));
		assertEquals(new Rect(189, 408, 16, 16), l.sliderThumb(s, 60), "x 172..188 in the slider");
	}

	@Test
	void sliderValueInvertsTheThumbFormula() {
		for (float sc : new float[] {480f / 623f, 1f, 1.25f, 2f}) {
			PanelLayout p = new PanelLayout(sc);
			for (int v = 10; v <= 100; v++) {
				assertEquals(v, p.sliderValueAt(p.sliderThumbCenter(p.slider(), v)), "s=" + sc + " v=" + v);
			}
		}
		assertEquals(10, l.sliderValueAt(-100));
		assertEquals(10, l.sliderValueAt(17));
		assertEquals(100, l.sliderValueAt(343));
		assertEquals(100, l.sliderValueAt(5000));
		assertEquals(55, l.sliderValueAt(17 + 8 + 155), "the middle of the travel");
	}

	@Test
	void rejectsNonPositiveScale() {
		assertThrows(IllegalArgumentException.class, () -> new PanelLayout(0f));
		assertThrows(IllegalArgumentException.class, () -> new PanelLayout(Float.NaN));
	}

	@Test
	void everyHitTargetIsReachableAtEveryScale() {
		for (float s : new float[] {480f / 623f, 1f, 1.25f, 2f}) {
			PanelLayout p = new PanelLayout(s);
			List<PanelTarget> found = new ArrayList<>();
			for (int y = 0; y < p.height(); y++) {
				for (int x = 0; x < p.width(); x++) {
					PanelTarget t = p.hit(x + 0.5, y + 0.5, 7, 0);
					if (!found.contains(t)) {
						found.add(t);
					}
				}
			}
			for (PanelTarget t : List.of(PanelTarget.PANEL, PanelTarget.HEADER_DRAG, PanelTarget.TOGGLE,
					PanelTarget.CLOSE, PanelTarget.REFRESH, PanelTarget.SLIDER, PanelTarget.RESET, PanelTarget.row(0),
					PanelTarget.row(4))) {
				assertTrue(found.contains(t), t + " at s=" + s);
			}
			assertTrue(!found.contains(PanelTarget.row(5)), "row 6 is scrolled out of view at s=" + s);
		}
	}
}
