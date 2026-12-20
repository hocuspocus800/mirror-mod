package dev.mirrormod.mirror.ui.raster;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.List;

import dev.mirrormod.mirror.ui.UiScale;

/**
 * Figma drop shadows ({@link Tokens.DropShadow}) on a {@link UiCanvas}.
 *
 * <p>A layer is the shape grown by its spread, moved by its offset (snapped to whole pixels), blurred with a
 * Gaussian of sigma = blur / {@value #BLUR_PER_SIGMA} ({@link #sigma}) and filled with the layer colour,
 * source-over. Paint the shadow first and the shape over it: like Figma's, the shadow is not cut out under the
 * shape, which only matters for a translucent shape.
 *
 * <p>The divisor is measured, not CSS's 2: Figma's render of the panel shadow (blur 40, 45 %) over a uniform sky
 * fits sigma 16.7 (rms alpha error 0.003 over 2,239 pixels above and left of the panel), while sigma 20 is visibly
 * wider (rms 0.009, up to 5 levels darker 10 to 30 px out). On a dark background the two cannot be told apart.
 *
 * <p>The blur follows the Filter Effects spec's {@code feGaussianBlur} rule, as browsers do: for sigma of 2 or more
 * three successive box blurs (a close, linear-time approximation), for smaller sigma an exact Gaussian kernel.
 */
public final class Shadows {
	/** Figma's blur radius per Gaussian sigma (see the class comment). */
	public static final double BLUR_PER_SIGMA = 2.4;

	private Shadows() {
	}

	/** The Gaussian sigma, in pixels, for a Figma blur radius {@code blur} (design pixels) at UI scale {@code s}. */
	public static double sigma(float blur, float s) {
		return blur * s / BLUR_PER_SIGMA;
	}

	/**
	 * How far the layer reaches past the shape, before its offset: 3 sigma of the blur, where the cut-off is
	 * invisible, plus the spread. Pixels.
	 */
	public static double blurReach(Tokens.DropShadow layer, float s) {
		// 3 / 2.4 is exactly 1.25 as a double, so whole design values give whole reaches (blur 40: 50, not 50.00..01).
		return layer.blur() * s * (3 / BLUR_PER_SIGMA) + Math.abs(layer.spread()) * s;
	}

	/** Paints every layer of a shadow effect for {@code shape} (in canvas pixels) at UI scale {@code s}, bottom first. */
	public static void paint(UiCanvas canvas, Shape shape, List<Tokens.DropShadow> layers, float s) {
		for (Tokens.DropShadow layer : layers) {
			paintLayer(canvas, shape, layer, s);
		}
	}

	private static void paintLayer(UiCanvas canvas, Shape shape, Tokens.DropShadow layer, float s) {
		Shape grown = grow(shape, layer.spread() * s);
		Shape moved = AffineTransform.getTranslateInstance(UiScale.px(layer.offsetX(), s), UiScale.px(layer.offsetY(), s))
				.createTransformedShape(grown);
		double sigma = sigma(layer.blur(), s);
		if (sigma <= 0) {
			Graphics2D g = canvas.graphics();
			g.setColor(new Color(layer.argb(), true));
			g.fill(moved);
			return;
		}
		int reach = (int) Math.ceil(3 * sigma) + 1;
		Rectangle b = moved.getBounds();
		Rectangle region = new Rectangle(b.x - reach, b.y - reach, b.width + 2 * reach, b.height + 2 * reach)
				.intersection(new Rectangle(0, 0, canvas.width(), canvas.height()));
		if (region.isEmpty()) {
			return;
		}
		float[] mask = coverage(moved, region);
		blur(mask, region.width, region.height, sigma);
		composite(canvas, region, mask, layer.argb());
	}

	/** The shape grown outward by {@code spread} pixels (round joins), or the shape itself for no spread. */
	static Shape grow(Shape shape, double spread) {
		if (spread <= 0) {
			return shape;
		}
		Area a = new Area(shape);
		a.add(new Area(new BasicStroke((float) (2 * spread), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
				.createStrokedShape(shape)));
		return a;
	}

	/** Anti-aliased coverage (0..1) of {@code shape} over {@code region}, row-major. */
	private static float[] coverage(Shape shape, Rectangle region) {
		BufferedImage img = new BufferedImage(region.width, region.height, BufferedImage.TYPE_BYTE_GRAY);
		Graphics2D g = img.createGraphics();
		UiCanvas.applyHints(g);
		g.setColor(Color.WHITE);
		g.translate(-region.x, -region.y);
		g.fill(shape);
		g.dispose();
		byte[] gray = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
		float[] out = new float[gray.length];
		for (int i = 0; i < gray.length; i++) {
			out[i] = (gray[i] & 0xFF) / 255f;
		}
		return out;
	}

	/** Source-over of {@code argb} (straight) times the mask onto the canvas's premultiplied pixels. */
	private static void composite(UiCanvas canvas, Rectangle region, float[] mask, int argb) {
		float ca = (argb >>> 24) / 255f;
		int cr = (argb >> 16) & 0xFF, cg = (argb >> 8) & 0xFF, cb = argb & 0xFF;
		int[] px = canvas.pixels();
		int cw = canvas.width();
		for (int y = 0; y < region.height; y++) {
			int row = (region.y + y) * cw + region.x;
			for (int x = 0; x < region.width; x++) {
				float a = mask[y * region.width + x] * ca;
				if (a <= 0f) {
					continue;
				}
				int d = px[row + x];
				float keep = 1f - a;
				int oa = Math.round(a * 255f + (d >>> 24) * keep);
				int or = Math.round(cr * a + ((d >> 16) & 0xFF) * keep);
				int og = Math.round(cg * a + ((d >> 8) & 0xFF) * keep);
				int ob = Math.round(cb * a + (d & 0xFF) * keep);
				px[row + x] = (Math.min(255, oa) << 24) | (Math.min(oa, or) << 16) | (Math.min(oa, og) << 8) | Math.min(oa, ob);
			}
		}
	}

	/**
	 * Gaussian blur of a {@code w x h} single-channel image in place, with zeros outside. Sigma of 2 or more: three
	 * box blurs per the Filter Effects spec ({@code d = floor(sigma * 3 * sqrt(2 * pi) / 4 + 0.5)}; odd {@code d}:
	 * three centred boxes of {@code d}; even: two of {@code d} offset half a pixel left and right, then one of
	 * {@code d + 1}). Smaller sigma: an exact kernel of radius {@code ceil(3 * sigma)}.
	 */
	public static void blur(float[] img, int w, int h, double sigma) {
		if (sigma <= 0) {
			return;
		}
		float[] tmp = new float[Math.max(w, h)];
		float[] line = new float[Math.max(w, h)];
		for (int pass = 0; pass < 2; pass++) {
			boolean horizontal = pass == 0;
			int n = horizontal ? w : h;
			int lines = horizontal ? h : w;
			for (int l = 0; l < lines; l++) {
				for (int i = 0; i < n; i++) {
					line[i] = img[horizontal ? l * w + i : i * w + l];
				}
				blurLine(line, tmp, n, sigma);
				for (int i = 0; i < n; i++) {
					img[horizontal ? l * w + i : i * w + l] = line[i];
				}
			}
		}
	}

	private static void blurLine(float[] line, float[] tmp, int n, double sigma) {
		if (sigma >= 2.0) {
			int d = (int) Math.floor(sigma * 3 * Math.sqrt(2 * Math.PI) / 4 + 0.5);
			if (d % 2 == 1) {
				int r = (d - 1) / 2;
				box(line, tmp, n, r, r);
				box(tmp, line, n, r, r);
				box(line, tmp, n, r, r);
			} else {
				box(line, tmp, n, d / 2, d / 2 - 1);
				box(tmp, line, n, d / 2 - 1, d / 2);
				box(line, tmp, n, d / 2, d / 2);
			}
			System.arraycopy(tmp, 0, line, 0, n);
		} else {
			gaussian(line, tmp, n, sigma);
			System.arraycopy(tmp, 0, line, 0, n);
		}
	}

	/** {@code out[i]} = mean of {@code in[i - before .. i + after]} (zeros outside), a sliding sum. */
	private static void box(float[] in, float[] out, int n, int before, int after) {
		float inv = 1f / (before + after + 1);
		double sum = 0;
		for (int j = 0; j <= Math.min(after, n - 1); j++) {
			sum += in[j];
		}
		for (int i = 0; i < n; i++) {
			out[i] = (float) (sum * inv);
			int add = i + after + 1;
			int drop = i - before;
			if (add < n) {
				sum += in[add];
			}
			if (drop >= 0) {
				sum -= in[drop];
			}
		}
	}

	private static void gaussian(float[] in, float[] out, int n, double sigma) {
		int r = (int) Math.ceil(3 * sigma);
		double[] k = new double[2 * r + 1];
		double total = 0;
		for (int i = -r; i <= r; i++) {
			k[i + r] = Math.exp(-(i * i) / (2 * sigma * sigma));
			total += k[i + r];
		}
		for (int i = 0; i < n; i++) {
			double acc = 0;
			for (int j = -r; j <= r; j++) {
				int p = i + j;
				if (p >= 0 && p < n) {
					acc += in[p] * k[j + r];
				}
			}
			out[i] = (float) (acc / total);
		}
	}
}
