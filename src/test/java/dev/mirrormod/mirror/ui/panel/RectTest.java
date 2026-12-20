package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RectTest {
	@Test
	void designRectanglesSnapEachEdgeSeparately() {
		assertEquals(new Rect(17, 102, 326, 230), Rect.design(17, 102, 326, 230, 1f));
		// 1.25: 17 -> 21.25 -> 21, 343 -> 428.75 -> 429: width 408 (not round(326 * 1.25) = 408 by luck).
		assertEquals(new Rect(21, 128, 408, 287), Rect.design(17, 102, 326, 230, 1.25f));
		// Neighbours share edges: the header ends where the divider starts at any scale.
		for (float s : new float[] {0.77f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f}) {
			assertEquals(Rect.design(1, 1, 358, 56, s).bottom(), Rect.design(1, 57, 358, 1, s).y(), "s=" + s);
		}
	}

	@Test
	void containsIsHalfOpen() {
		Rect r = new Rect(10, 20, 5, 4);
		assertTrue(r.contains(10, 20));
		assertTrue(r.contains(14.99, 23.99));
		assertFalse(r.contains(15, 20));
		assertFalse(r.contains(10, 24));
		assertFalse(r.contains(9.99, 21));
		assertEquals(15, r.right());
		assertEquals(24, r.bottom());
	}

	@Test
	void intersectAndTranslate() {
		Rect a = new Rect(0, 0, 10, 10);
		assertEquals(new Rect(5, 5, 5, 5), a.intersect(new Rect(5, 5, 10, 10)));
		assertTrue(a.intersect(new Rect(10, 0, 5, 5)).isEmpty());
		assertEquals(new Rect(3, -2, 10, 10), a.translate(3, -2));
		assertTrue(Rect.EMPTY.isEmpty());
	}
}
