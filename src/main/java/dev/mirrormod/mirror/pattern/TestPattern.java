package dev.mirrormod.mirror.pattern;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

import dev.mirrormod.mirror.pattern.PatternLayout.Box;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;

/**
 * The test pattern picture at any size (layout: {@link PatternLayout}). The static parts (quadrants, band, text, line
 * pairs) are drawn once in the constructor; {@link #render(long)} only redraws the counter strip and digits, straight
 * into the pixel array.
 *
 * <p>Offscreen only: a {@link BufferedImage} and its {@link Graphics2D}, which work with {@code java.awt.headless=true}.
 * Never touches {@code Toolkit}, {@code Desktop}, {@code Robot} or AWT windows, so the game can use it. Text uses the
 * bundled Geist Regular when the resource is on the class path, else the JDK's logical sans-serif font; the text is
 * only there to judge sharpness by eye, no check depends on it.
 *
 * <p>Not thread-safe; one instance per thread.
 */
public final class TestPattern {
	private static final String FONT_RESOURCE = "/assets/mirror/fonts/Geist-Regular.ttf";

	private final PatternLayout layout;
	private final BufferedImage image;
	private final int[] pixels;

	public TestPattern(int width, int height) {
		this.layout = new PatternLayout(width, height);
		this.image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		this.pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
		drawStatic();
		render(0);
	}

	public int width() {
		return layout.width;
	}

	public int height() {
		return layout.height;
	}

	/**
	 * The pixels, row-major, {@code 0x00RRGGBB} (alpha byte 0, as GDI leaves it). Read as BGRA bytes in memory this is
	 * exactly a GDI bitmap, so the capture code treats both the same. Changes with {@link #render(long)}.
	 */
	public int[] pixels() {
		return pixels;
	}

	/** The picture as an image backed by {@link #pixels()} (for the test window to draw). */
	public BufferedImage image() {
		return image;
	}

	/** Shows {@code counter}: the strip encodes {@code counter mod 65536}, the digits show {@code counter mod 100000}. */
	public void render(long counter) {
		boolean[] cells = CounterCode.encode(counter);
		for (int i = 0; i < cells.length; i++) {
			Box cell = layout.cell(i);
			fill(cell, cells[i] ? PatternLayout.WHITE_RGB : PatternLayout.BLACK_RGB);
		}
		Box digits = layout.digits;
		fill(digits, PatternLayout.BAND_RGB);
		long value = Math.floorMod(counter, 100_000L);
		int digitWidth = digits.width() / SevenSegment.DIGITS;
		for (int d = SevenSegment.DIGITS - 1; d >= 0; d--) {
			int left = digits.left() + d * digitWidth;
			SevenSegment.draw(this, (int) (value % 10), left, digits.top(), digitWidth, digits.height());
			value /= 10;
		}
	}

	/** Fills {@code [left, right) x [top, bottom)} (clipped to the picture) with {@code rgb}. */
	void fill(int left, int top, int right, int bottom, int rgb) {
		int x0 = Math.max(0, left);
		int x1 = Math.min(layout.width, right);
		if (x1 <= x0) {
			return;
		}
		for (int y = Math.max(0, top), y1 = Math.min(layout.height, bottom); y < y1; y++) {
			int row = y * layout.width;
			Arrays.fill(pixels, row + x0, row + x1, rgb);
		}
	}

	private void fill(Box box, int rgb) {
		fill(box.left(), box.top(), box.right(), box.bottom(), rgb);
	}

	private void drawStatic() {
		for (Quadrant q : Quadrant.values()) {
			fill(layout.quadrant(q), q.rgb());
		}
		fill(layout.band, PatternLayout.BAND_RGB);
		drawLinePairs(layout.linePairs);
		Graphics2D g = image.createGraphics();
		try {
			drawText(g, layout.text);
		} finally {
			g.dispose();
		}
	}

	/** Groups of vertical then horizontal white/black line pairs with periods of 1, 2 and 3 px, left to right. */
	private void drawLinePairs(Box area) {
		int size = area.height();
		if (size < 4) {
			return;
		}
		int gap = Math.max(2, size / 4);
		int x = area.left();
		for (int period = 1; period <= 3; period++) {
			for (boolean vertical : new boolean[] {true, false}) {
				if (x + size > area.right()) {
					return;
				}
				for (int dy = 0; dy < size; dy++) {
					for (int dx = 0; dx < size; dx++) {
						int phase = (vertical ? dx : dy) / period;
						pixels[(area.top() + dy) * layout.width + x + dx] =
								(phase & 1) == 0 ? PatternLayout.WHITE_RGB : PatternLayout.BLACK_RGB;
					}
				}
				x += size + gap;
			}
		}
	}

	/** As many of the text lines as fit, top to bottom, at fixed pixel sizes. */
	private void drawText(Graphics2D g, Box area) {
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setColor(new Color(PatternLayout.TEXT_RGB));
		g.setClip(area.left(), area.top(), area.width(), area.height());
		List<TextLine> lines = List.of(
				new TextLine(16, "Mirror test pattern  " + layout.width + " × " + layout.height),
				new TextLine(13, "The quick brown fox jumps over the lazy dog. 0123456789"),
				new TextLine(11, "Small text and the 1 px line pairs below should look crisp, not blurred."),
				new TextLine(11, "Quadrants: red top left, lime top right, blue bottom left, amber bottom right."));
		int y = area.top();
		for (TextLine line : lines) {
			g.setFont(Fonts.BASE.deriveFont((float) line.sizePx()));
			FontMetrics metrics = g.getFontMetrics();
			if (y + metrics.getHeight() > area.bottom()) {
				return;
			}
			g.drawString(line.text(), area.left(), y + metrics.getAscent());
			y += metrics.getHeight();
		}
	}

	private record TextLine(int sizePx, String text) {
	}

	/** Seven-segment digits drawn with filled rectangles (no font, identical everywhere). */
	private static final class SevenSegment {
		static final int DIGITS = 5;
		// Segments a, b, c, d, e, f, g as bits 0..6.
		private static final int[] MASKS = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F};

		static void draw(TestPattern p, int digit, int cellLeft, int cellTop, int cellWidth, int cellHeight) {
			int padX = Math.max(1, cellWidth / 6);
			int padY = Math.max(1, cellHeight / 10);
			int x0 = cellLeft + padX;
			int x1 = cellLeft + cellWidth - padX;
			int y0 = cellTop + padY;
			int y1 = cellTop + cellHeight - padY;
			int t = Math.max(1, (x1 - x0) / 5);
			int mid = (y0 + y1) / 2;
			int mask = MASKS[digit];
			int white = PatternLayout.WHITE_RGB;
			if ((mask & 0x01) != 0) p.fill(x0, y0, x1, y0 + t, white);                  // a
			if ((mask & 0x02) != 0) p.fill(x1 - t, y0, x1, mid + t / 2, white);         // b
			if ((mask & 0x04) != 0) p.fill(x1 - t, mid - t / 2, x1, y1, white);         // c
			if ((mask & 0x08) != 0) p.fill(x0, y1 - t, x1, y1, white);                  // d
			if ((mask & 0x10) != 0) p.fill(x0, mid - t / 2, x0 + t, y1, white);         // e
			if ((mask & 0x20) != 0) p.fill(x0, y0, x0 + t, mid + t / 2, white);         // f
			if ((mask & 0x40) != 0) p.fill(x0, mid - t / 2, x1, mid - t / 2 + t, white); // g
		}
	}

	/** The text font, loaded once. */
	private static final class Fonts {
		static final Font BASE = load();

		private static Font load() {
			try (InputStream in = TestPattern.class.getResourceAsStream(FONT_RESOURCE)) {
				if (in != null) {
					return Font.createFont(Font.TRUETYPE_FONT, in);
				}
			} catch (IOException | FontFormatException e) {
				// Fall through to the logical font: the text is decoration, not checked.
			}
			return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
		}
	}
}
