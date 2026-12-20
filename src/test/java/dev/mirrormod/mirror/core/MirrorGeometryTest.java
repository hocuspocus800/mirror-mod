package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Screen 1920 x 1080 at s = 1 unless a test says otherwise: snap lines x = 24, 960, 1896 and y = 24, 540, 1056, snap
 * distance 8, minimum width 160.
 */
class MirrorGeometryTest {
	private static final Aspect WIDE = Aspect.DEFAULT;
	private final MirrorGeometry hd = new MirrorGeometry(1920, 1080, 1f);

	private static IntRect rect(int x, int y, int w, int h) {
		return new IntRect(x, y, w, h);
	}

	@Nested
	class Defaults {
		@Test
		void fullHd() {
			assertEquals(rect(24, 24, 640, 360), hd.defaultRect(WIDE));
		}

		@Test
		void qhdAtScaleOneAndAQuarter() {
			assertEquals(rect(30, 30, 853, 480), new MirrorGeometry(2560, 1440, 1.25f).defaultRect(WIDE));
		}

		@Test
		void defaultMinecraftWindow() {
			assertEquals(rect(24, 24, 285, 160), new MirrorGeometry(854, 480, 1f).defaultRect(WIDE));
		}

		@Test
		void followsTheAspect() {
			assertEquals(rect(24, 24, 640, 480), hd.defaultRect(new Aspect(4, 3)));
		}

		@Test
		void tinyScreenKeepsTheMinimumWidthAndStaysOnScreen() {
			// A third of 200 is below 160; 160 x 90 fits, so the minimum wins, then y moves up to stay on screen.
			assertEquals(rect(24, 10, 160, 90), new MirrorGeometry(200, 100, 1f).defaultRect(WIDE));
		}

		@Test
		void degenerateScreenDoesNotThrow() {
			assertEquals(rect(0, 0, 1, 1), new MirrorGeometry(0, 0, 1f).defaultRect(WIDE));
		}

		@Test
		void rejectsABadScale() {
			assertThrows(IllegalArgumentException.class, () -> new MirrorGeometry(1920, 1080, 0f));
			assertThrows(IllegalArgumentException.class, () -> new MirrorGeometry(1920, 1080, Float.NaN));
			assertThrows(IllegalArgumentException.class, () -> new MirrorGeometry(1920, 1080, Float.POSITIVE_INFINITY));
		}
	}

	@Nested
	class Move {
		private final IntRect start = rect(300, 300, 640, 360);

		/** Moves {@link #start} so its top-left would be at (x, y) without snapping and clamping. */
		private MoveResult moveTo(double x, double y, boolean snap) {
			return hd.move(start, 1000, 500, 1000 + (x - start.x()), 500 + (y - start.y()), snap);
		}

		@Test
		void followsThePointerDelta() {
			MoveResult result = hd.move(rect(100, 100, 640, 360), 500, 500, 550, 530, true);
			assertEquals(rect(150, 130, 640, 360), result.rect());
			assertEquals(List.of(), result.guides());
		}

		@Test
		void roundsFractionalPositionsHalfUp() {
			assertEquals(rect(100, 101, 640, 360), hd.move(rect(100, 100, 640, 360), 0, 0, 0.4, 0.5, true).rect());
		}

		@Test
		void clampsAtEveryEdge() {
			assertEquals(rect(0, 300, 640, 360), moveTo(-400, 300, true).rect());
			assertEquals(rect(300, 0, 640, 360), moveTo(300, -400, true).rect());
			assertEquals(rect(1280, 300, 640, 360), moveTo(1500, 300, true).rect());
			assertEquals(rect(300, 720, 640, 360), moveTo(300, 900, true).rect());
			assertEquals(rect(1280, 720, 640, 360), moveTo(5000, 5000, false).rect());
			assertEquals(rect(0, 0, 640, 360), moveTo(-5000, -5000, false).rect());
		}

		@ParameterizedTest(name = "x {0} snaps to {1} on line {2}")
		@CsvSource({
				"30, 24, 24",      // left edge -> left line
				"955, 960, 960",   // left edge -> centre line
				"645, 640, 960",   // centre -> centre line
				"325, 320, 960",   // right edge -> centre line
				"1250, 1256, 1896" // right edge -> right line
		})
		void snapsEachVerticalPair(int proposedX, int snappedX, int line) {
			MoveResult result = moveTo(proposedX, 300, true);
			assertEquals(rect(snappedX, 300, 640, 360), result.rect());
			assertEquals(List.of(Guide.vertical(line)), result.guides());
		}

		@ParameterizedTest(name = "y {0} snaps to {1} on line {2}")
		@CsvSource({
				"20, 24, 24",      // top edge -> top line
				"545, 540, 540",   // top edge -> centre line
				"365, 360, 540",   // centre -> centre line
				"183, 180, 540",   // bottom edge -> centre line
				"690, 696, 1056"   // bottom edge -> bottom line
		})
		void snapsEachHorizontalPair(int proposedY, int snappedY, int line) {
			MoveResult result = moveTo(300, proposedY, true);
			assertEquals(rect(300, snappedY, 640, 360), result.rect());
			assertEquals(List.of(Guide.horizontal(line)), result.guides());
		}

		@ParameterizedTest(name = "x {0}")
		@ValueSource(ints = {-300, 1580, 1890, -610})
		void pairsThatWouldLeaveTheScreenDoNotSnap(int proposedX) {
			// centre -> left line, centre -> right line, left edge -> right line, right edge -> left line.
			MoveResult result = moveTo(proposedX, 300, true);
			assertEquals(List.of(), result.guides());
			assertEquals(proposedX < 0 ? 0 : 1280, result.rect().x());
		}

		@Test
		void snapDistanceIsInclusive() {
			assertEquals(rect(24, 300, 640, 360), moveTo(32, 300, true).rect());
			MoveResult outside = moveTo(33, 300, true);
			assertEquals(rect(33, 300, 640, 360), outside.rect());
			assertEquals(List.of(), outside.guides());
		}

		@Test
		void closestCandidateWins() {
			// Left edge 4 from x = 24, right edge 2 from x = 960: the right edge wins.
			MoveResult result = hd.move(rect(100, 300, 934, 525), 0, 0, -72, 0, true);
			assertEquals(rect(26, 300, 934, 525), result.rect());
			assertEquals(List.of(Guide.vertical(960)), result.guides());
		}

		@Test
		void bothAxesSnapIndependently() {
			MoveResult result = moveTo(30, 20, true);
			assertEquals(rect(24, 24, 640, 360), result.rect());
			assertEquals(List.of(Guide.vertical(24), Guide.horizontal(24)), result.guides());
		}

		@Test
		void shiftTurnsSnappingOff() {
			MoveResult result = moveTo(30, 20, false);
			assertEquals(rect(30, 20, 640, 360), result.rect());
			assertEquals(List.of(), result.guides());
		}

		@Test
		void snapDistanceScales() {
			MirrorGeometry qhd = new MirrorGeometry(2560, 1440, 1.25f); // lines x = 30, 1280, 2530; reach 10
			IntRect at = rect(200, 200, 853, 480);
			assertEquals(rect(30, 200, 853, 480), qhd.move(at, 0, 0, -160, 0, true).rect());
			MoveResult outside = qhd.move(at, 0, 0, -159, 0, true);
			assertEquals(rect(41, 200, 853, 480), outside.rect());
			assertEquals(List.of(), outside.guides());
		}
	}

	@Nested
	class Resize {
		private final IntRect design = rect(24, 24, 640, 360);

		/** As in the design: the bottom-right corner dragged to x = 955..965 snaps the right edge to x = 960. */
		@ParameterizedTest(name = "pointer x {0}")
		@ValueSource(ints = {952, 955, 956, 957, 958, 959, 960, 961, 962, 963, 964, 965, 968})
		void designResizeSnapsToTheCentreLine(int pointerX) {
			ResizeResult result = hd.resize(design, Corner.BR, WIDE, 664, 384, pointerX, 540, true);
			assertEquals(rect(24, 24, 936, 527), result.rect());
			assertEquals(List.of(Guide.vertical(960)), result.guides());
		}

		@Test
		void designResizeSnapsWhenTheVerticalAxisLeads() {
			// Extent 934 x 527: 527 * 16 / 9 = 936.9 leads; still 0.5 pointer px from the 936 candidate.
			ResizeResult result = hd.resize(design, Corner.BR, WIDE, 664, 384, 958, 551, true);
			assertEquals(rect(24, 24, 936, 527), result.rect());
			assertEquals(List.of(Guide.vertical(960)), result.guides());
		}

		@ParameterizedTest(name = "pointer x {0}")
		@ValueSource(ints = {955, 960, 965})
		void designResizeWithShiftDoesNotSnap(int pointerX) {
			ResizeResult result = hd.resize(design, Corner.BR, WIDE, 664, 384, pointerX, 540, false);
			int width = pointerX - 24;
			assertEquals(rect(24, 24, width, WIDE.heightFor(width)), result.rect());
			assertEquals(List.of(), result.guides());
		}

		@Test
		void justOutsideTheSnapDistanceDoesNotSnap() {
			ResizeResult result = hd.resize(design, Corner.BR, WIDE, 664, 384, 951, 540, true);
			assertEquals(rect(24, 24, 927, 521), result.rect());
			assertEquals(List.of(), result.guides());
		}

		@Test
		void eachCornerKeepsItsOppositeCornerFixed() {
			IntRect start = rect(400, 300, 640, 360);
			assertEquals(rect(400, 300, 704, 396),
					hd.resize(start, Corner.BR, WIDE, 1040, 660, 1104, 696, false).rect());
			assertEquals(rect(336, 264, 704, 396),
					hd.resize(start, Corner.TL, WIDE, 400, 300, 336, 264, false).rect());
			assertEquals(rect(400, 264, 704, 396),
					hd.resize(start, Corner.TR, WIDE, 1040, 300, 1104, 264, false).rect());
			assertEquals(rect(336, 300, 704, 396),
					hd.resize(start, Corner.BL, WIDE, 400, 660, 336, 696, false).rect());
		}

		@Test
		void theGrabOffsetIsKept() {
			// Grabbed 5 px outside the corner: the corner follows the pointer's movement, it does not jump to it.
			ResizeResult result = hd.resize(rect(400, 300, 640, 360), Corner.BR, WIDE, 1045, 665, 1109, 701, false);
			assertEquals(rect(400, 300, 704, 396), result.rect());
		}

		@Test
		void theLeadingAxisDrivesTheSize() {
			IntRect start = rect(400, 300, 640, 360);
			// Only y moves: the height drives, width = 450 * 16 / 9 = 800.
			assertEquals(rect(400, 300, 800, 450), hd.resize(start, Corner.BR, WIDE, 1040, 660, 1040, 750, false).rect());
			// Only x moves: the width drives.
			assertEquals(rect(400, 300, 800, 450), hd.resize(start, Corner.BR, WIDE, 1040, 660, 1200, 660, false).rect());
		}

		@Test
		void minimumWidth() {
			IntRect start = rect(400, 300, 640, 360);
			assertEquals(rect(400, 300, 160, 90), hd.resize(start, Corner.BR, WIDE, 1040, 660, 500, 330, false).rect());
			assertEquals(rect(880, 570, 160, 90), hd.resize(start, Corner.TL, WIDE, 400, 300, 1000, 600, false).rect());
		}

		@Test
		void draggingPastTheFixedCornerGivesTheMinimumInsteadOfFlipping() {
			IntRect start = rect(400, 300, 640, 360);
			assertEquals(rect(400, 300, 160, 90), hd.resize(start, Corner.BR, WIDE, 1040, 660, 0, 0, true).rect());
		}

		@Test
		void staysOnScreenWithTheFixedCornerInPlace() {
			IntRect start = rect(400, 300, 640, 360);
			// Room right of x = 400 is 1520, below y = 300 is 780: the height limits it to 1387 x 780.
			assertEquals(rect(400, 300, 1387, 780),
					hd.resize(start, Corner.BR, WIDE, 1040, 660, 5000, 5000, true).rect());
			// Room left of x = 1040 is 1040, above y = 660 is 660: the width limits it to 1040 x 585.
			assertEquals(rect(0, 75, 1040, 585),
					hd.resize(start, Corner.TL, WIDE, 400, 300, -5000, -5000, true).rect());
		}

		@Test
		void movingVerticalEdgeSnapsToTheRightLine() {
			ResizeResult result = hd.resize(rect(1000, 100, 640, 360), Corner.BR, WIDE, 1640, 460, 1890, 460, true);
			assertEquals(rect(1000, 100, 896, 504), result.rect());
			assertEquals(List.of(Guide.vertical(1896)), result.guides());
		}

		@Test
		void movingLeftEdgeSnapsToTheLeftLine() {
			ResizeResult result = hd.resize(rect(300, 300, 640, 360), Corner.TL, WIDE, 300, 300, 30, 300, true);
			assertEquals(rect(24, 145, 916, 515), result.rect());
			assertEquals(List.of(Guide.vertical(24)), result.guides());
		}

		@Test
		void centreSnapsToTheVerticalCentreLine() {
			ResizeResult result = hd.resize(rect(500, 100, 640, 360), Corner.BR, WIDE, 1140, 460, 1418, 460, true);
			assertEquals(rect(500, 100, 920, 518), result.rect()); // centre x = 500 + 460 = 960
			assertEquals(List.of(Guide.vertical(960)), result.guides());
		}

		@Test
		void movingBottomEdgeSnapsToTheHorizontalCentreLine() {
			ResizeResult result = hd.resize(rect(100, 100, 640, 360), Corner.BR, WIDE, 740, 460, 884, 540, true);
			assertEquals(rect(100, 100, 782, 440), result.rect()); // bottom = 540
			assertEquals(List.of(Guide.horizontal(540)), result.guides());
		}

		@Test
		void centreSnapsToTheHorizontalCentreLine() {
			ResizeResult result = hd.resize(rect(100, 100, 640, 360), Corner.BR, WIDE, 740, 460, 1667, 980, true);
			assertEquals(rect(100, 100, 1564, 880), result.rect()); // centre y = 100 + 440 = 540
			assertEquals(List.of(Guide.horizontal(540)), result.guides());
		}

		@Test
		void movingTopEdgeSnapsToTheTopLine() {
			ResizeResult result = hd.resize(rect(300, 300, 640, 360), Corner.TR, WIDE, 940, 300, 940, 20, true);
			assertEquals(rect(300, 24, 1131, 636), result.rect());
			assertEquals(List.of(Guide.horizontal(24)), result.guides());
		}

		@Test
		void movingBottomEdgeSnapsToTheBottomLine() {
			ResizeResult result = hd.resize(rect(900, 300, 640, 360), Corner.BL, WIDE, 900, 660, 900, 1050, true);
			assertEquals(rect(196, 300, 1344, 756), result.rect()); // bottom = 1056
			assertEquals(List.of(Guide.horizontal(1056)), result.guides());
		}

		@Test
		void snapReachScalesAndIsMeasuredInPointerPixels() {
			MirrorGeometry qhd = new MirrorGeometry(2560, 1440, 1.25f); // centre line x = 1280, reach 10
			IntRect start = rect(30, 30, 853, 480);
			ResizeResult inside = qhd.resize(start, Corner.BR, WIDE, 883, 510, 1290, 600, true);
			assertEquals(rect(30, 30, 1250, 703), inside.rect());
			assertEquals(List.of(Guide.vertical(1280)), inside.guides());
			ResizeResult outside = qhd.resize(start, Corner.BR, WIDE, 883, 510, 1291, 600, true);
			assertEquals(rect(30, 30, 1261, 709), outside.rect());
			assertEquals(List.of(), outside.guides());
		}
	}

	@Nested
	class FitAndAspectChange {
		@Test
		void keepsTopLeftAndWidthAndRecomputesTheHeight() {
			assertEquals(rect(24, 24, 640, 480), hd.fit(rect(24, 24, 640, 360), new Aspect(4, 3)));
			assertEquals(rect(24, 24, 640, 274), hd.fit(rect(24, 24, 640, 360), new Aspect(21, 9)));
		}

		@Test
		void movesUpWhenTheTallerMirrorWouldLeaveTheScreen() {
			assertEquals(rect(100, 600, 640, 480), hd.fit(rect(100, 700, 640, 360), new Aspect(4, 3)));
		}

		@Test
		void shrinksWhenTheScreenCannotHoldTheWidthAtTheNewAspect() {
			// 9:16 at 1000 wide would be 1778 high; the widest that fits is 607 x 1079.
			assertEquals(rect(24, 1, 607, 1079), hd.fit(rect(24, 24, 1000, 563), new Aspect(9, 16)));
		}

		@Test
		void enforcesTheMinimumWidthAndTheRightEdge() {
			assertEquals(rect(24, 24, 160, 90), hd.fit(rect(24, 24, 100, 56), WIDE));
			assertEquals(rect(1280, 24, 640, 360), hd.fit(rect(1800, 24, 640, 360), WIDE));
			assertEquals(rect(0, 0, 640, 360), hd.fit(rect(-50, -50, 640, 360), WIDE));
		}
	}

	@Nested
	class Fractions {
		@Test
		void roundTripOnTheSameScreen() {
			for (MirrorGeometry geometry : new MirrorGeometry[] {hd, new MirrorGeometry(2560, 1440, 1.25f),
					new MirrorGeometry(854, 480, 1f), new MirrorGeometry(3840, 2160, 2f)}) {
				for (Aspect aspect : new Aspect[] {WIDE, new Aspect(4, 3), new Aspect(9, 16)}) {
					for (int x = 0; x < geometry.screenWidth(); x += 37) {
						for (int width = 160; width < geometry.screenWidth(); width += 53) {
							IntRect rect = geometry.fit(rect(x, x / 2, width, 0), aspect);
							assertEquals(rect, geometry.fromFractions(geometry.toFractions(rect), aspect), rect.toString());
						}
					}
				}
			}
		}

		@Test
		void fractionsOfTheDesignRect() {
			RectFractions fractions = hd.toFractions(rect(24, 24, 640, 360));
			assertEquals(0.0125, fractions.x(), 1e-12);
			assertEquals(24 / 1080.0, fractions.y(), 1e-12);
			assertEquals(1 / 3.0, fractions.width(), 1e-12);
		}

		@Test
		void aScreenResizeMapsThePosition() {
			RectFractions fractions = hd.toFractions(rect(480, 270, 960, 540));
			assertEquals(rect(640, 360, 1280, 720), new MirrorGeometry(2560, 1440, 1.25f).fromFractions(fractions, WIDE));
			assertEquals(rect(240, 135, 480, 270), new MirrorGeometry(960, 540, 1f).fromFractions(fractions, WIDE));
		}

		@Test
		void aScreenResizeClamps() {
			MirrorGeometry small = new MirrorGeometry(960, 540, 1f);
			assertEquals(rect(800, 450, 160, 90), small.fromFractions(new RectFractions(0.95, 0.95, 0.1), WIDE));
		}
	}

	@Nested
	class Handles {
		private final IntRect mirror = rect(24, 24, 640, 360);

		@Test
		void grabBoxesAreCentredOnePixelOutsideEachCorner() {
			assertEquals(Optional.of(Corner.BR), hd.handleAt(mirror, 665, 385));
			assertEquals(Optional.of(Corner.BR), hd.handleAt(mirror, 653, 373));
			assertEquals(Optional.of(Corner.BR), hd.handleAt(mirror, 676.9, 396.9));
			assertEquals(Optional.empty(), hd.handleAt(mirror, 677, 385));
			assertEquals(Optional.empty(), hd.handleAt(mirror, 652.9, 385));
			assertEquals(Optional.of(Corner.TL), hd.handleAt(mirror, 11, 11));
			assertEquals(Optional.of(Corner.TL), hd.handleAt(mirror, 34.9, 34.9));
			assertEquals(Optional.empty(), hd.handleAt(mirror, 35, 23));
			assertEquals(Optional.of(Corner.TR), hd.handleAt(mirror, 665, 23));
			assertEquals(Optional.of(Corner.BL), hd.handleAt(mirror, 23, 385));
		}

		@Test
		void theInteriorIsNotAHandle() {
			assertEquals(Optional.empty(), hd.handleAt(mirror, 300, 200));
			assertTrue(mirror.contains(300, 200));
			assertFalse(mirror.contains(664, 200));
			assertFalse(mirror.contains(300, 384));
		}

		@Test
		void grabBoxesScale() {
			MirrorGeometry retina = new MirrorGeometry(3840, 2160, 2f); // box 48, centre 2 outside
			assertEquals(Optional.of(Corner.BR), retina.handleAt(mirror, 689.9, 409.9));
			assertEquals(Optional.of(Corner.BR), retina.handleAt(mirror, 642, 362));
			assertEquals(Optional.empty(), retina.handleAt(mirror, 690, 386));
		}
	}

	@Nested
	class Badge {
		private final IntRect resized = rect(24, 24, 936, 527);

		@Test
		void designPosition() {
			assertEquals(rect(996, 566, 83, 26), hd.badgeRect(resized, Corner.BR, 83, 26));
		}

		@Test
		void otherCornersPointAwayFromTheMirrorAndFlipAtTheEdges() {
			// TL would be at (-95, -17): both axes flip to the corner's other side.
			assertEquals(rect(60, 39, 83, 26), hd.badgeRect(resized, Corner.TL, 83, 26));
			assertEquals(rect(996, 39, 83, 26), hd.badgeRect(resized, Corner.TR, 83, 26));
			assertEquals(rect(60, 566, 83, 26), hd.badgeRect(resized, Corner.BL, 83, 26));
			IntRect middle = rect(500, 300, 640, 360);
			assertEquals(rect(381, 259, 83, 26), hd.badgeRect(middle, Corner.TL, 83, 26));
			assertEquals(rect(381, 675, 83, 26), hd.badgeRect(middle, Corner.BL, 83, 26));
			assertEquals(rect(1176, 259, 83, 26), hd.badgeRect(middle, Corner.TR, 83, 26));
		}

		@Test
		void flipsNearTheRightAndBottomEdges() {
			assertEquals(rect(1761, 999, 83, 26), hd.badgeRect(rect(1240, 680, 640, 360), Corner.BR, 83, 26));
		}

		@Test
		void clampsWhenNeitherSideFits() {
			assertEquals(0, hd.badgeRect(resized, Corner.BR, 2000, 26).x());
		}

		@Test
		void offsetScales() {
			MirrorGeometry qhd = new MirrorGeometry(2560, 1440, 1.25f);
			assertEquals(rect(1045, 564, 104, 33), qhd.badgeRect(rect(30, 30, 970, 515), Corner.BR, 104, 33));
		}
	}

	@Nested
	class Panel {
		@Test
		void defaultSpotMatchesTheDesign() {
			assertEquals(rect(1536, 252, 360, 575), hd.panelDefault(360, 575));
			assertEquals(rect(2080, 360, 450, 719), new MirrorGeometry(2560, 1440, 1.25f).panelDefault(450, 719));
		}

		@Test
		void aPanelTallerThanTheScreenStartsAtTheTop() {
			assertEquals(0, new MirrorGeometry(854, 480, 1f).panelDefault(360, 575).y());
		}

		@Test
		void dragByTheHeaderStaysOnScreen() {
			IntRect start = rect(1536, 252, 360, 575);
			assertEquals(rect(36, 282, 360, 575), hd.movePanel(start, 1600, 270, 100, 300));
			assertEquals(rect(0, 0, 360, 575), hd.movePanel(start, 1600, 270, -5000, -5000));
			assertEquals(rect(1560, 505, 360, 575), hd.movePanel(start, 1600, 270, 5000, 5000));
		}
	}
}
