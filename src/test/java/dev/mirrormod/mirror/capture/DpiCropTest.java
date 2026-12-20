package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.IntBuffer;

import org.junit.jupiter.api.Test;

class DpiCropTest {
	@Test
	void onlyKnownDifferentDpisDiffer() {
		assertTrue(DpiCrop.differs(96, 144));
		assertTrue(DpiCrop.differs(144, 96));
		assertFalse(DpiCrop.differs(144, 144));
		assertFalse(DpiCrop.differs(-1, 144));
		assertFalse(DpiCrop.differs(96, 0));
	}

	@Test
	void scalingRoundsHalfUp() {
		assertEquals(1000, DpiCrop.scaled(1500, 96, 144)); // unaware window on a 150 % monitor
		assertEquals(1280, DpiCrop.scaled(1600, 96, 120)); // 125 %
		assertEquals(667, DpiCrop.scaled(1001, 96, 144));  // 667.33
		assertEquals(1, DpiCrop.scaled(1, 96, 144));       // 0.67
		assertEquals(0, DpiCrop.scaled(0, 96, 144));
		assertEquals(1500, DpiCrop.scaled(1000, 144, 96)); // system-aware window on a 100 % monitor
		assertThrows(IllegalArgumentException.class, () -> DpiCrop.scaled(-1, 96, 144));
		assertThrows(IllegalArgumentException.class, () -> DpiCrop.scaled(1, 96, 0));
	}

	@Test
	void cropScalesEdgeByEdgeAndStaysInside() {
		// A 1500 x 945 window rect at 150 % whose visible frame is inset 11 px left/right/bottom (invisible borders).
		PixelRect physical = new PixelRect(11, 0, 1478, 934);
		PixelRect own = DpiCrop.scale(physical, 96, 144, 1000, 630);
		assertEquals(PixelRect.ofEdges(7, 0, 993, 623), own);
		assertEquals(new PixelRect(0, 0, 1000, 630), DpiCrop.scale(new PixelRect(0, 0, 1600, 1000), 96, 144, 1000, 630),
				"clamped to the own-DPI picture");
		assertTrue(DpiCrop.scale(new PixelRect(1590, 0, 10, 10), 96, 144, 1000, 630).isEmpty());
	}

	@Test
	void anUntouchedBandMeansTheSmallerPictureWasDrawn() {
		int w = 150;
		int h = 90;
		IntBuffer px = IntBuffer.allocate(w * h);
		DpiCrop.fill(px, w * h);
		assertEquals(DpiCrop.SENTINEL, px.get(w * h - 1));
		// PrintWindow draws a 100 x 60 picture into the top-left: GDI leaves alpha 0.
		for (int y = 0; y < 60; y++) {
			for (int x = 0; x < 100; x++) {
				px.put(y * w + x, 0x00336699);
			}
		}
		assertTrue(DpiCrop.bandUntouched(px, w, 100, 60, w, h));
		assertTrue(DpiCrop.drewOwnDpiPicture(true, true), "smaller own-DPI picture, band untouched: own-DPI picture");
		// Drawn at the full size instead: the band is drawn over.
		for (int i = 0; i < w * h; i++) {
			px.put(i, 0xFF336699);
		}
		assertFalse(DpiCrop.bandUntouched(px, w, 100, 60, w, h));
		assertFalse(DpiCrop.drewOwnDpiPicture(true, false));
	}

	@Test
	void aBandDrawnOverMeansTheLargerOwnDpiPictureWasDrawn() {
		// Own-DPI picture 150 x 90, physical 100 x 60: the bitmap is 150 x 90, the band is outside the physical size.
		assertTrue(DpiCrop.drewOwnDpiPicture(false, false));
		assertFalse(DpiCrop.drewOwnDpiPicture(false, true));
	}

	@Test
	void oneTouchedProbeIsEnough() {
		int w = 40;
		int h = 40;
		IntBuffer px = IntBuffer.allocate(w * h);
		DpiCrop.fill(px, w * h);
		px.put((h * 3 / 4) * w + (30 + 40) / 2, 0); // the lowest probe of the right-hand strip
		assertFalse(DpiCrop.bandUntouched(px, w, 30, 40, 40, 40));
		DpiCrop.fill(px, w * h);
		assertTrue(DpiCrop.bandUntouched(px, w, 30, 40, 40, 40), "a right-hand strip alone");
		assertFalse(DpiCrop.bandUntouched(px, w, 40, 40, 40, 40), "no band, nothing to tell");
	}

	@Test
	void fillCoversLargeBuffers() {
		IntBuffer px = IntBuffer.allocate(10_001);
		DpiCrop.fill(px, 10_001);
		for (int i = 0; i < px.capacity(); i++) {
			assertEquals(DpiCrop.SENTINEL, px.get(i), "pixel " + i);
		}
	}
}
