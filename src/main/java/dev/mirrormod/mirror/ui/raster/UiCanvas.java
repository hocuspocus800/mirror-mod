package dev.mirrormod.mirror.ui.raster;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.font.TextLayout;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * An offscreen Java2D canvas for the Mirror UI, in framebuffer pixels.
 *
 * <p>Backed by a {@link BufferedImage#TYPE_INT_ARGB_PRE} image: premultiplied alpha is what Java2D composites in
 * natively, it stays exact at anti-aliased edges, and it is what the game's
 * {@code GUI_TEXTURED_PREMULTIPLIED_ALPHA} pipeline blends (ONE, ONE_MINUS_SRC_ALPHA), so edges have no dark fringe
 * even if the texture is ever sampled with linear filtering. {@link #writeRgba(ByteBuffer)} turns it into the
 * R,G,B,A byte layout of {@code GpuFormat.RGBA8_UNORM}.
 *
 * <p>Every rendering hint is set explicitly (grayscale text AA, fractional metrics, pure strokes), so the result does
 * not depend on platform defaults. Pure Java: no Minecraft imports, never touches {@code Toolkit}, windows,
 * {@code Desktop} or {@code Robot}. Not thread-safe; use one canvas per thread.
 *
 * <p>Colors are straight (non-premultiplied) ARGB ints, as in the design tokens ({@code #RRGGBBAA} in Figma is
 * {@code 0xAARRGGBB} here).
 */
public final class UiCanvas implements AutoCloseable {
	private final int width;
	private final int height;
	private final BufferedImage image;
	private final int[] pixels;
	private final Graphics2D g;
	private int[] scratch;

	public UiCanvas(int width, int height) {
		if (width <= 0 || height <= 0) {
			throw new IllegalArgumentException("Canvas size must be positive: " + width + "x" + height);
		}
		this.width = width;
		this.height = height;
		this.image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
		// Grabbing the int[] marks the image "untrackable" (no VRAM caching): fine, it never goes to a screen.
		this.pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
		this.g = image.createGraphics();
		applyHints(g);
	}

	/** The hints every Mirror UI raster uses. Explicit so macOS and Windows runtimes behave the same. */
	public static void applyHints(Graphics2D g) {
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		// Grayscale AA, never LCD/subpixel: LCD text would bake one panel's subpixel order into the texture.
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_LCD_CONTRAST, 140);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.setRenderingHint(RenderingHints.KEY_DITHERING, RenderingHints.VALUE_DITHER_DISABLE);
		g.setComposite(AlphaComposite.SrcOver);
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	/** The Graphics2D, for drawing this class has no helper for. Keep the hints; restore any composite you change. */
	public Graphics2D graphics() {
		return g;
	}

	/** The backing image (premultiplied ARGB). For tests and debugging. */
	public BufferedImage image() {
		return image;
	}

	/** The backing pixels, premultiplied {@code 0xAARRGGBB}, row-major, top row first. Live view. */
	public int[] pixels() {
		return pixels;
	}

	/** Makes every pixel fully transparent. */
	public void clear() {
		Arrays.fill(pixels, 0);
	}

	public void fillRect(double x, double y, double w, double h, int argb) {
		g.setColor(new Color(argb, true));
		g.fill(new Rectangle2D.Double(x, y, w, h));
	}

	public void fillRoundRect(double x, double y, double w, double h, double radius, int argb) {
		g.setColor(new Color(argb, true));
		g.fill(roundRect(x, y, w, h, radius));
	}

	/**
	 * A rounded rectangle with a fill and an inside stroke (Figma's default stroke alignment; the fill runs under
	 * the stroke), source-over whatever is beneath, without conflation artifacts:
	 * <ul>
	 * <li>Opaque fill: the outer shape is painted once with the stroke-over-fill color (so the outer edge is blended
	 * exactly once, also over a transparent canvas), then the inner shape with the fill using
	 * {@link AlphaComposite#Src}, which Java2D interpolates by coverage at the anti-aliased inner edge. Drawing fill
	 * then stroke with SrcOver instead would blend the outer edge twice and darken it.</li>
	 * <li>Translucent fill (Src would punch a hole into what is beneath): the fill over the outer shape, then the
	 * stroke as a ring (outer minus inner shape), both SrcOver. Exact at the inner edge; at the outer
	 * anti-aliased edge the error is {@code c(1-c) * strokeA * fillA * |fill - beneath|}, under one level for the
	 * design's translucent boxes over the panel.</li>
	 * <li>Transparent fill: the ring alone, exact.</li>
	 * </ul>
	 */
	public void fillRoundRectWithInsideStroke(double x, double y, double w, double h, double radius,
			int fillArgb, int strokeArgb, double strokeWidth) {
		Shape outer = roundRect(x, y, w, h, radius);
		double r = Math.max(0, radius - strokeWidth);
		Shape inner = roundRect(x + strokeWidth, y + strokeWidth, w - 2 * strokeWidth, h - 2 * strokeWidth, r);
		int fillAlpha = fillArgb >>> 24;
		if (fillAlpha == 255) {
			g.setColor(new Color(srcOver(strokeArgb, fillArgb), true));
			g.fill(outer);
			Composite old = g.getComposite();
			g.setComposite(AlphaComposite.Src);
			g.setColor(new Color(fillArgb, true));
			g.fill(inner);
			g.setComposite(old);
			return;
		}
		if (fillAlpha > 0) {
			g.setColor(new Color(fillArgb, true));
			g.fill(outer);
		}
		Area ring = new Area(outer);
		ring.subtract(new Area(inner));
		g.setColor(new Color(strokeArgb, true));
		g.fill(ring);
	}

	public static Shape roundRect(double x, double y, double w, double h, double radius) {
		double r = Math.min(radius, Math.min(w, h) / 2);
		return new RoundRectangle2D.Double(x, y, w, h, 2 * r, 2 * r);
	}

	/** Draws one line of text with its baseline at {@code baselineY}. Returns the advance width. */
	public float drawText(String text, Font font, float x, float baselineY, int argb) {
		if (text.isEmpty()) {
			return 0f;
		}
		g.setColor(new Color(argb, true));
		TextLayout layout = new TextLayout(text, font, g.getFontRenderContext());
		layout.draw(g, x, baselineY);
		return layout.getAdvance();
	}

	/** Draws a shaped line (see {@link TextShaper}) with its left end at {@code x} and its baseline at {@code baselineY}. */
	public void drawText(TextLayout layout, float x, float baselineY, int argb) {
		g.setColor(new Color(argb, true));
		layout.draw(g, x, baselineY);
	}

	/** Advance width of a line of text with the canvas's hints. */
	public float textWidth(String text, Font font) {
		return textWidth(text, font, g.getFontRenderContext());
	}

	public static float textWidth(String text, Font font, FontRenderContext frc) {
		if (text.isEmpty()) {
			return 0f;
		}
		return new TextLayout(text, font, frc).getAdvance();
	}

	/**
	 * Baseline for text placed in a line box the way Figma does it: the font's ascent + descent block is centered
	 * in {@code lineHeight}. Rounded to a whole pixel so glyphs sit on the same rows wherever the box is.
	 */
	public float baselineInLineBox(Font font, float top, float lineHeight) {
		LineMetrics m = font.getLineMetrics("Hg", g.getFontRenderContext());
		float ascent = m.getAscent();
		float descent = m.getDescent();
		return Math.round(top + (lineHeight - (ascent + descent)) / 2f + ascent);
	}

	/**
	 * Writes the canvas as tightly packed R,G,B,A bytes (premultiplied, top row first) into {@code dst}, starting
	 * at its position; the position is left unchanged. {@code dst} needs {@code width * height * 4} bytes remaining.
	 * One tight loop over the pixels (R/B swap) plus a bulk copy; no per-pixel buffer calls.
	 */
	public void writeRgba(ByteBuffer dst) {
		int n = width * height;
		if (scratch == null || scratch.length < n) {
			scratch = new int[n];
		}
		PixelFormats.argbToAbgr(pixels, scratch, n);
		PixelFormats.putAbgrAsRgbaBytes(scratch, n, dst);
	}

	/** Straight-alpha source-over of two straight ARGB colors. */
	public static int srcOver(int top, int bottom) {
		float ta = (top >>> 24) / 255f;
		float ba = (bottom >>> 24) / 255f;
		float oa = ta + ba * (1 - ta);
		if (oa <= 0f) {
			return 0;
		}
		int r = Math.round((((top >> 16) & 0xFF) * ta + ((bottom >> 16) & 0xFF) * ba * (1 - ta)) / oa);
		int gr = Math.round((((top >> 8) & 0xFF) * ta + ((bottom >> 8) & 0xFF) * ba * (1 - ta)) / oa);
		int b = Math.round(((top & 0xFF) * ta + (bottom & 0xFF) * ba * (1 - ta)) / oa);
		int a = Math.round(oa * 255f);
		return (a << 24) | (r << 16) | (gr << 8) | b;
	}

	@Override
	public void close() {
		g.dispose();
	}
}
