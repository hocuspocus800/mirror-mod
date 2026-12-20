package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.geom.Rectangle2D;
import java.util.List;

import org.junit.jupiter.api.Test;

class ShadowsTest {
	private static double exactGaussianAt(double x, double sigma) {
		return Math.exp(-x * x / (2 * sigma * sigma)) / (sigma * Math.sqrt(2 * Math.PI));
	}

	/** A 2D impulse blurred: the result is the kernel, g(x) * g(y). */
	private static float[] impulse(int n, double sigma) {
		float[] img = new float[n * n];
		img[(n / 2) * n + n / 2] = 1f;
		Shadows.blur(img, n, n, sigma);
		return img;
	}

	@Test
	void boxBlurApproximatesTheGaussianAndKeepsMass() {
		int n = 241, c = n / 2;
		float[] img = impulse(n, 20);
		double sum = 0;
		for (float v : img) {
			sum += v;
		}
		assertEquals(1.0, sum, 1e-3);
		double g0 = exactGaussianAt(0, 20);
		double maxErr = 0;
		for (int x = 0; x < n; x++) {
			maxErr = Math.max(maxErr, Math.abs(img[c * n + x] / g0 - exactGaussianAt(x - c, 20)));
		}
		// The exact 1D kernel peaks at 0.0199; three boxes stay within a few percent of that.
		assertTrue(maxErr < 0.0012, "max error " + maxErr);
	}

	@Test
	void smallSigmaUsesAnExactKernel() {
		int n = 41, c = n / 2;
		float[] img = impulse(n, 1.5);
		double g0 = img[c * n + c];
		int radius = 5; // ceil(3 * sigma)
		for (int x = 0; x < n; x++) {
			int d = Math.abs(x - c);
			double expected = d <= radius ? Math.exp(-d * d / (2 * 1.5 * 1.5)) : 0;
			assertEquals(expected, img[c * n + x] / g0, 1e-5, "at " + d);
		}
	}

	@Test
	void blurIsSeparableAndSymmetric() {
		int w = 61, h = 61;
		float[] img = new float[w * h];
		img[30 * w + 30] = 1f;
		Shadows.blur(img, w, h, 4);
		assertEquals(img[30 * w + 25], img[25 * w + 30], 1e-6);
		assertEquals(img[30 * w + 25], img[30 * w + 35], 1e-6);
	}

	@Test
	void dropShadowSitsBelowTheShapeWithItsColour() {
		try (UiCanvas c = new UiCanvas(200, 200)) {
			Rectangle2D box = new Rectangle2D.Double(50, 50, 100, 60);
			Shadows.paint(c, box, List.of(new Tokens.DropShadow(0, 16, 20, 0, 0x73000000)), 1f);
			int[] px = c.pixels();
			int inside = px[(80 + 16) * 200 + 100];
			assertEquals(0x73, inside >>> 24, 2, "deep inside the moved shape: the colour's alpha");
			assertEquals(0, inside & 0xFFFFFF, "black stays black (premultiplied)");
			int below = px[(110 + 16 + 5) * 200 + 100] >>> 24;
			int above = px[(50 - 5) * 200 + 100] >>> 24;
			assertTrue(below > above, "offset down: " + below + " > " + above);
			assertEquals(0, px[0], "far corner untouched");
		}
	}

	@Test
	void spreadWithoutBlurIsARingAroundTheShape() {
		try (UiCanvas c = new UiCanvas(40, 40)) {
			Shadows.paint(c, new Rectangle2D.Double(12, 12, 16, 16), List.of(new Tokens.DropShadow(0, 0, 0, 1, 0x4D000000)), 1f);
			assertEquals(0x4D, c.pixels()[20 * 40 + 11] >>> 24, 1, "1 px outside the left edge");
			assertEquals(0, c.pixels()[20 * 40 + 9] >>> 24, "2 px outside: nothing");
			assertEquals(2f, (float) (Shadows.grow(new Rectangle2D.Double(0, 0, 10, 10), 2).getBounds2D().getWidth() - 10) / 2);
		}
	}
}
