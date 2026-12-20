package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CropMathTest {
	@Test
	void cutsTheInvisibleResizeBordersOfANormalWindow() {
		// Windows 10/11 at 100 %: 7 px invisible borders left, right and bottom, none at the top.
		PixelRect window = PixelRect.ofEdges(93, 100, 1107, 807);
		PixelRect frame = PixelRect.ofEdges(100, 100, 1100, 800);
		assertEquals(new PixelRect(7, 0, 1000, 700), CropMath.visibleCrop(window, frame));
	}

	@Test
	void cutsTheBordersOfAMaximizedWindowHangingOffTheMonitor() {
		PixelRect window = PixelRect.ofEdges(-8, -8, 1928, 1040);
		PixelRect frame = PixelRect.ofEdges(0, 0, 1920, 1032);
		assertEquals(new PixelRect(8, 8, 1920, 1032), CropMath.visibleCrop(window, frame));
	}

	@Test
	void worksInPhysicalPixelsAtHighDpi() {
		// 150 %: borders scale to 11 px; on a second monitor left of the primary, coordinates are negative.
		PixelRect window = PixelRect.ofEdges(-2571, 189, -1149, 1272);
		PixelRect frame = PixelRect.ofEdges(-2560, 189, -1160, 1261);
		assertEquals(new PixelRect(11, 0, 1400, 1072), CropMath.visibleCrop(window, frame));
	}

	@Test
	void keepsTheWholeBitmapWithoutFrameBounds() {
		PixelRect window = PixelRect.ofEdges(10, 20, 410, 320);
		assertEquals(new PixelRect(0, 0, 400, 300), CropMath.visibleCrop(window, null));
		assertEquals(new PixelRect(0, 0, 400, 300), CropMath.visibleCrop(window, PixelRect.ofEdges(5, 5, 5, 5)));
	}

	@Test
	void clampsFrameBoundsReachingOutsideTheWindow() {
		PixelRect window = PixelRect.ofEdges(100, 100, 500, 400);
		PixelRect frame = PixelRect.ofEdges(90, 120, 450, 420);
		assertEquals(new PixelRect(0, 20, 350, 280), CropMath.visibleCrop(window, frame));
	}

	@Test
	void keepsTheWholeBitmapWhenTheBoundsDoNotOverlap() {
		PixelRect window = PixelRect.ofEdges(0, 0, 100, 100);
		PixelRect frame = PixelRect.ofEdges(200, 200, 300, 300);
		assertEquals(new PixelRect(0, 0, 100, 100), CropMath.visibleCrop(window, frame));
	}

	@Test
	void invertedEdgesGiveAnEmptyRect() {
		assertEquals(new PixelRect(10, 10, 0, 0), PixelRect.ofEdges(10, 10, 5, 5));
	}
}
