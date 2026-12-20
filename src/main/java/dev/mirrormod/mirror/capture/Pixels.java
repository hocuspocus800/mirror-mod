package dev.mirrormod.mirror.capture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Pixel layout conversions for captured pictures. Pure Java, bulk operations on arrays and buffers (no per-pixel
 * objects).
 *
 * <p>Layouts. Windows GDI bitmaps hold bytes B, G, R, A per pixel; read as a little-endian {@code int} that is
 * {@code 0xAARRGGBB}, the same int as Java's ARGB. A {@link Frame} holds bytes R, G, B, A; as a little-endian int that is
 * {@code 0xAABBGGRR}. GDI leaves alpha at 0, so every conversion here forces alpha to 255.
 *
 * <p>The capture thread uses {@link FramePacker}, which does crop, conversion and downscale in one pass. The separate
 * operations here are the plain reference versions of the same steps.
 */
public final class Pixels {
	private static final int CHUNK = 4096;

	private Pixels() {
	}

	/** One pixel: BGRA-in-memory ({@code 0xAARRGGBB}) to RGBA-in-memory ({@code 0xFFBBGGRR}), alpha forced to 255. */
	public static int bgraToRgba(int argb) {
		return 0xFF000000 | ((argb & 0xFF) << 16) | (argb & 0xFF00) | ((argb >>> 16) & 0xFF);
	}

	/** {@link #bgraToRgba(int)} for {@code count} pixels. {@code src} and {@code dst} may be the same array. */
	public static void bgraToRgba(int[] src, int srcOffset, int[] dst, int dstOffset, int count) {
		for (int i = 0; i < count; i++) {
			dst[dstOffset + i] = bgraToRgba(src[srcOffset + i]);
		}
	}

	/**
	 * Converts {@code count} pixels of B, G, R, A bytes in {@code src} to R, G, B, 255 bytes in {@code dst}, each from its
	 * position on; positions are left unchanged. The byte order setting of the buffers does not matter.
	 */
	public static void bgraToRgba(ByteBuffer src, ByteBuffer dst, int count) {
		int bytes = Math.multiplyExact(count, 4);
		if (src.remaining() < bytes || dst.remaining() < bytes) {
			throw new IllegalArgumentException("Need " + bytes + " bytes, src has " + src.remaining()
					+ ", dst has " + dst.remaining());
		}
		IntBuffer in = src.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		IntBuffer out = dst.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		int[] chunk = new int[Math.min(CHUNK, Math.max(1, count))];
		for (int done = 0; done < count; ) {
			int n = Math.min(chunk.length, count - done);
			in.get(done, chunk, 0, n);
			bgraToRgba(chunk, 0, chunk, 0, n);
			out.put(done, chunk, 0, n);
			done += n;
		}
	}

	/** Copies {@code rect} out of a {@code width x height} picture (row-major, no padding) into a new array. */
	public static int[] crop(int[] src, int width, int height, PixelRect rect) {
		if (src.length < width * height || !rect.fitsIn(width, height)) {
			throw new IllegalArgumentException("Crop " + rect + " outside " + width + " x " + height);
		}
		int[] out = new int[rect.width() * rect.height()];
		for (int row = 0; row < rect.height(); row++) {
			System.arraycopy(src, (rect.y() + row) * width + rect.x(), out, row * rect.width(), rect.width());
		}
		return out;
	}

	/**
	 * Integer box ("area") downscale by {@code k}: every output pixel is the rounded mean of a {@code k x k} block of
	 * input pixels, per channel including alpha. The output is {@code ceil(width / k) x ceil(height / k)}; blocks at the
	 * right and bottom edge average only the pixels that exist. {@code k = 1} returns a copy.
	 */
	public static int[] boxDownscale(int[] argb, int width, int height, int k) {
		if (k < 1) {
			throw new IllegalArgumentException("k must be >= 1: " + k);
		}
		int outW = DownscalePolicy.scaledSize(width, k);
		int outH = DownscalePolicy.scaledSize(height, k);
		int[] out = new int[outW * outH];
		for (int oy = 0; oy < outH; oy++) {
			int y1 = Math.min(height, (oy + 1) * k);
			for (int ox = 0; ox < outW; ox++) {
				int x1 = Math.min(width, (ox + 1) * k);
				long a = 0, r = 0, g = 0, b = 0;
				for (int y = oy * k; y < y1; y++) {
					for (int x = ox * k; x < x1; x++) {
						int p = argb[y * width + x];
						a += p >>> 24;
						r += (p >>> 16) & 0xFF;
						g += (p >>> 8) & 0xFF;
						b += p & 0xFF;
					}
				}
				int n = (y1 - oy * k) * (x1 - ox * k);
				out[oy * outW + ox] = (int) (roundDiv(a, n) << 24 | roundDiv(r, n) << 16 | roundDiv(g, n) << 8 | roundDiv(b, n));
			}
		}
		return out;
	}

	/** {@code round(sum / n)} for non-negative values, halves rounded up. */
	static long roundDiv(long sum, long n) {
		return (sum + n / 2) / n;
	}
}
