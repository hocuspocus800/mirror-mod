package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.nio.ByteBuffer;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.raster.UiFonts.Face;

class UiCanvasTest {
	private static final int FILL = 0xFF14171C;
	private static final int STROKE = 0x1AFFFFFF;

	@BeforeAll
	static void headlessLikeTheGame() {
		// net.minecraft.client.main.Main sets this; the raster path must work with it (the Gradle test task sets it
		// for the whole test JVM before AWT starts, see build.gradle).
		assertTrue(GraphicsEnvironment.isHeadless());
	}

	@Test
	void allFourFacesLoadFromTheJarResources() {
		UiFonts.ensureLoaded();
		assertEquals("Geist", UiFonts.get(Face.REGULAR, 14).getFamily());
		assertEquals("Geist Medium", UiFonts.get(Face.MEDIUM, 14).getFontName());
		assertEquals("Geist SemiBold", UiFonts.get(Face.SEMIBOLD, 14).getFontName());
		assertEquals("Geist Mono", UiFonts.get(Face.MONO, 14).getFamily());
		Font f = UiFonts.get(Face.MEDIUM, 14);
		assertEquals(14f, f.getSize2D());
		assertTrue(f.canDisplay('—') && f.canDisplay('×') && f.canDisplay('·'));
		assertTrue(UiFonts.loadNanos() > 0);
	}

	@Test
	void hintsAreExplicitGrayscale() {
		try (UiCanvas c = new UiCanvas(4, 4)) {
			assertEquals(RenderingHints.VALUE_TEXT_ANTIALIAS_ON, c.graphics().getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING));
			assertEquals(RenderingHints.VALUE_FRACTIONALMETRICS_ON, c.graphics().getRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS));
			assertEquals(RenderingHints.VALUE_STROKE_PURE, c.graphics().getRenderingHint(RenderingHints.KEY_STROKE_CONTROL));
			assertEquals(RenderingHints.VALUE_ANTIALIAS_ON, c.graphics().getRenderingHint(RenderingHints.KEY_ANTIALIASING));
		}
	}

	@Test
	void insideStrokeHasExactColorsAndSingleBlendedOuterEdge() {
		int w = 320, h = 120;
		try (UiCanvas c = new UiCanvas(w, h); UiCanvas plain = new UiCanvas(w, h)) {
			c.fillRoundRectWithInsideStroke(0, 0, w, h, 12, FILL, STROKE, 1);
			int strokeOverFill = UiCanvas.srcOver(STROKE, FILL);
			assertEquals(0xFF2C2F33, strokeOverFill); // #14171c under 10% white
			int[] px = c.pixels();
			assertEquals(FILL, px[60 * w + 160], "interior is the fill, exactly");
			assertEquals(strokeOverFill, px[60 * w], "left edge column is the stroke over the fill");
			assertEquals(strokeOverFill, px[160], "top edge row is the stroke over the fill");
			assertEquals(FILL, px[60 * w + 1], "one pixel in from the edge is the fill again");
			assertEquals(0, px[0], "corner outside the radius is transparent");

			// The outer edge must be blended exactly once: same alpha as a single fill of the same shape.
			plain.fillRoundRect(0, 0, w, h, 12, strokeOverFill);
			int[] ref = plain.pixels();
			for (int i = 0; i < px.length; i++) {
				assertEquals(ref[i] >>> 24, px[i] >>> 24, "alpha at " + (i % w) + "," + (i / w));
			}
		}
	}

	@Test
	void premultipliedEdgesHaveNoDarkFringeOverLightOrDarkBackgrounds() {
		int w = 64, h = 64;
		try (UiCanvas c = new UiCanvas(w, h)) {
			int light = 0xFFE0E0E0;
			c.fillRoundRectWithInsideStroke(0, 0, w, h, 12, light, 0x40FFFFFF, 1);
			int edge = UiCanvas.srcOver(0x40FFFFFF, light);
			int partial = 0;
			for (int bg : new int[] {0xFFFFFFFF, 0xFF000000, 0xFF3080C0}) {
				for (int p : c.pixels()) {
					int a = p >>> 24;
					if (a == 0 || a == 255) {
						continue;
					}
					partial++;
					// GUI_TEXTURED_PREMULTIPLIED_ALPHA: out = src + (1 - srcA) * dst.
					for (int shift = 0; shift <= 16; shift += 8) {
						int src = (p >> shift) & 0xFF;
						int dst = (bg >> shift) & 0xFF;
						int out = Math.round(src + (1 - a / 255f) * dst);
						int lo = Math.min(dst, (edge >> shift) & 0xFF);
						int hi = Math.max(dst, (edge >> shift) & 0xFF);
						assertTrue(out >= lo - 1 && out <= hi + 1,
								"channel " + shift + " out " + out + " not between " + lo + " and " + hi);
					}
				}
			}
			assertTrue(partial > 0, "there are anti-aliased edge pixels to check");
		}
	}

	@Test
	void translucentFillWithInsideStrokeBlendsOverWhatIsBeneath() {
		int w = 60, h = 40;
		int fill = 0x0AFFFFFF, stroke = 0x14FFFFFF; // the list box: color/surface/list, color/border/divider
		try (UiCanvas c = new UiCanvas(w, h)) {
			c.fillRect(0, 0, w, h, FILL);
			c.fillRoundRectWithInsideStroke(0, 0, w, h, 8, fill, stroke, 1);
			int[] px = c.pixels();
			assertEquals(UiCanvas.srcOver(fill, FILL), px[20 * w + 30], "interior: the fill over the panel, no hole");
			assertEquals(UiCanvas.srcOver(stroke, UiCanvas.srcOver(fill, FILL)), px[20 * w], "border over the fill");
			assertEquals(FILL, px[0], "outside the corner: the panel");
			for (int p : px) {
				assertEquals(255, p >>> 24, "everything stays opaque over an opaque panel");
			}
		}
	}

	@Test
	void transparentFillDrawsOnlyTheRing() {
		try (UiCanvas c = new UiCanvas(32, 21)) {
			c.fillRoundRectWithInsideStroke(0, 0, 32, 21, 4, 0, 0x2EFFFFFF, 1);
			assertEquals(0, c.pixels()[10 * 32 + 16], "key cap interior stays transparent");
			assertEquals(0x2E, c.pixels()[10 * 32] >>> 24, "left border");
		}
	}

	@Test
	void textRasterizesDeterministically() {
		Font font = UiFonts.get(Face.MEDIUM, 14);
		int[] first;
		try (UiCanvas c = new UiCanvas(320, 40)) {
			c.drawText("Mirror — Geist 14 Aa Bb 0123", font, 16, c.baselineInLineBox(font, 10, 20), 0xFFF3F5F7);
			first = c.pixels().clone();
			c.clear();
			c.drawText(new TextShaper().layout("Mirror — Geist 14 Aa Bb 0123", font), 16, c.baselineInLineBox(font, 10, 20), 0xFFF3F5F7);
			assertArrayEquals(first, c.pixels(), "same input, same pixels, cached layout or not");
		}
		long textPixels = 0;
		for (int v : first) {
			if ((v >>> 24) == 255) {
				textPixels++;
			}
		}
		assertTrue(textPixels > 100, "solid text pixels drawn: " + textPixels);
	}

	@Test
	void writeRgbaGivesPremultipliedRgbaBytes() {
		try (UiCanvas c = new UiCanvas(2, 1)) {
			c.fillRect(0, 0, 1, 1, 0xFF336699);
			c.fillRect(1, 0, 1, 1, 0x80FF0000); // premultiplied: R 0x80, A 0x80
			ByteBuffer buf = ByteBuffer.allocateDirect(8);
			c.writeRgba(buf);
			byte[] out = new byte[8];
			buf.get(0, out);
			assertArrayEquals(new byte[] {0x33, 0x66, (byte) 0x99, (byte) 0xFF, (byte) 0x80, 0, 0, (byte) 0x80}, out);
		}
	}
}
