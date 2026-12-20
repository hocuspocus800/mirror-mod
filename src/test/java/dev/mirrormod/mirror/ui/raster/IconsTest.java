package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The icons' outlines land where expected at any scale and offset, and the icons draw in the colour given. */
class IconsTest {
	@Test
	void outlinesScaleAndMove() {
		// close: two diagonals 4..12 with round caps of radius 0.8.
		Rectangle2D b = union(Icons.CLOSE.outlines(0, 0, 1));
		assertEquals(3.2, b.getMinX(), 0.05);
		assertEquals(12.8, b.getMaxX(), 0.05);
		Rectangle2D b2 = union(Icons.CLOSE.outlines(100, 50, 2));
		assertEquals(100 + 6.4, b2.getMinX(), 0.1);
		assertEquals(50 + 25.6, b2.getMaxY(), 0.1);
		// window: rounded rect 4..28 x 6..26 with stroke 2 -> 3..29 x 5..27.
		Rectangle2D w = union(Icons.WINDOW.outlines(0, 0, 1));
		assertEquals(new Rectangle2D.Double(3, 5, 26, 22), round(w));
		// window-28 is the same drawing at 0.875.
		Rectangle2D w28 = union(Icons.WINDOW_28.outlines(0, 0, 1));
		assertEquals(3 * 0.875, w28.getMinX(), 0.01);
		assertEquals(27 * 0.875, w28.getMaxY(), 0.01);
	}

	@Test
	void drawsInTheColourGiven() {
		try (UiCanvas c = new UiCanvas(32, 32)) {
			Icons.CHECK.draw(c, 0, 0, 2, Tokens.COLOR_ACCENT);
			int opaque = 0;
			for (int p : c.pixels()) {
				if ((p >>> 24) == 255) {
					opaque++;
					assertEquals(Tokens.COLOR_ACCENT, p);
				}
			}
			assertTrue(opaque > 10, "solid stroke pixels: " + opaque);
			assertEquals(0, c.pixels()[0], "corner untouched");
		}
	}

	private static Rectangle2D union(List<Shape> shapes) {
		Rectangle2D r = shapes.getFirst().getBounds2D();
		for (Shape s : shapes) {
			r = r.createUnion(s.getBounds2D());
		}
		return r;
	}

	private static Rectangle2D round(Rectangle2D r) {
		Rectangle i = new Rectangle((int) Math.round(r.getX()), (int) Math.round(r.getY()),
				(int) Math.round(r.getWidth()), (int) Math.round(r.getHeight()));
		return new Rectangle2D.Double(i.x, i.y, i.width, i.height);
	}
}
