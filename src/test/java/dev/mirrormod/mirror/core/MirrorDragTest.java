package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** Screen 1920 x 1080 at s = 1, the default mirror (24, 24) 640 x 360, a 16:9 source. */
class MirrorDragTest {
	private static final Aspect WIDE = Aspect.DEFAULT;
	private final MirrorGeometry hd = new MirrorGeometry(1920, 1080, 1f);
	private final IntRect mirror = new IntRect(24, 24, 640, 360);

	private MirrorDrag press(double x, double y) {
		return MirrorDrag.at(hd, mirror, WIDE, x, y).orElseThrow();
	}

	@Test
	void aPressOnAHandleResizesByThatCorner() {
		assertEquals(Optional.of(Corner.BR), press(665, 385).corner());
		assertEquals(Optional.of(Corner.TL), press(23, 23).corner());
		assertEquals(Optional.of(Corner.TR), press(665, 23).corner());
		assertEquals(Optional.of(Corner.BL), press(23, 385).corner());
		assertTrue(press(665, 385).isResize());
	}

	@Test
	void handlesWinOverMovingInsideTheMirror() {
		// (655, 375) is inside the mirror and inside the bottom-right grab box (653..677).
		assertTrue(mirror.contains(655, 375));
		assertEquals(Optional.of(Corner.BR), press(655, 375).corner());
	}

	@Test
	void aPressInsideMovesIt() {
		MirrorDrag drag = press(300, 200);
		assertFalse(drag.isResize());
		assertEquals(Optional.empty(), drag.corner());
	}

	@Test
	void aPressOutsideTheMirrorAndItsHandlesStartsNothing() {
		assertEquals(Optional.empty(), MirrorDrag.at(hd, mirror, WIDE, 800, 200));
		assertEquals(Optional.empty(), MirrorDrag.at(hd, mirror, WIDE, 300, 390));
	}

	@Test
	void untilTheFirstUpdateNothingMoves() {
		MirrorDrag drag = press(300, 200);
		assertEquals(mirror, drag.rect());
		assertEquals(List.of(), drag.guides());
	}

	/** As in the design: the bottom-right handle dragged towards x = 960 snaps the right edge to the centre line. */
	@Test
	void designResize() {
		MirrorDrag drag = press(665, 385);
		drag.update(961, 552, true);
		assertEquals(new IntRect(24, 24, 936, 527), drag.rect());
		assertEquals(List.of(Guide.vertical(960)), drag.guides());
	}

	@Test
	void withoutSnappingTheCornerFollowsThePointer() {
		MirrorDrag drag = press(665, 385);
		drag.update(961, 552, false);
		// Grabbed 1 px outside the corner, so the corner goes to (960, 551): extent 936 x 527, and 527 * 16 / 9 = 936.9
		// leads and rounds to 937.
		assertEquals(new IntRect(24, 24, 937, 527), drag.rect());
		assertEquals(List.of(), drag.guides());
		drag.update(961, 552, true);
		assertEquals(new IntRect(24, 24, 936, 527), drag.rect());
	}

	@Test
	void everyStepIsMeasuredFromThePress() {
		MirrorDrag drag = press(300, 200);
		drag.update(500, 400, false);
		drag.update(350, 260, false);
		assertEquals(new IntRect(74, 84, 640, 360), drag.rect());
		drag.update(300, 200, false);
		assertEquals(mirror, drag.rect());
	}

	@Test
	void aMoveSnapsEachAxisWithItsGuide() {
		MirrorDrag drag = press(300, 200);
		// Proposed (637, 27): the centre x 957 snaps to 960, the top edge 27 to the line 24.
		drag.update(913, 203, true);
		assertEquals(new IntRect(640, 24, 640, 360), drag.rect());
		assertEquals(List.of(Guide.vertical(960), Guide.horizontal(24)), drag.guides());
		drag.update(913, 203, false);
		assertEquals(new IntRect(637, 27, 640, 360), drag.rect());
		assertEquals(List.of(), drag.guides());
	}
}
