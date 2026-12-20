package dev.mirrormod.mirror.pattern;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Test helpers that simulate what happens to a picture between the source window and the screen. */
final class Pictures {
	private Pictures() {
	}

	/** {@code 0xAARRGGBB} ints as a little-endian byte buffer: bytes B, G, R, A, like a GDI DIB. */
	static ByteBuffer asBgraBytes(int[] argb) {
		ByteBuffer bytes = ByteBuffer.allocateDirect(argb.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		bytes.asIntBuffer().put(argb);
		return bytes;
	}

	/** R, G, B, A bytes (a Frame's layout) as {@code 0xAARRGGBB} ints. */
	static int[] rgbaToArgb(ByteBuffer rgba, int width, int height) {
		int[] out = new int[width * height];
		for (int i = 0; i < out.length; i++) {
			int r = rgba.get(i * 4) & 0xFF;
			int g = rgba.get(i * 4 + 1) & 0xFF;
			int b = rgba.get(i * 4 + 2) & 0xFF;
			int a = rgba.get(i * 4 + 3) & 0xFF;
			out[i] = a << 24 | r << 16 | g << 8 | b;
		}
		return out;
	}

	/**
	 * Bilinear resampling as a GPU does it with LINEAR filtering and clamp-to-edge: output pixel centres mapped to
	 * source coordinates with the half-pixel convention, the four nearest texels weighted, per channel.
	 */
	static int[] bilinear(int[] argb, int width, int height, int outWidth, int outHeight) {
		int[] out = new int[outWidth * outHeight];
		double sx = (double) width / outWidth;
		double sy = (double) height / outHeight;
		for (int oy = 0; oy < outHeight; oy++) {
			double fy = Math.max(0, Math.min(height - 1, (oy + 0.5) * sy - 0.5));
			int y0 = (int) Math.floor(fy);
			int y1 = Math.min(height - 1, y0 + 1);
			double wy = fy - y0;
			for (int ox = 0; ox < outWidth; ox++) {
				double fx = Math.max(0, Math.min(width - 1, (ox + 0.5) * sx - 0.5));
				int x0 = (int) Math.floor(fx);
				int x1 = Math.min(width - 1, x0 + 1);
				double wx = fx - x0;
				int p00 = argb[y0 * width + x0];
				int p10 = argb[y0 * width + x1];
				int p01 = argb[y1 * width + x0];
				int p11 = argb[y1 * width + x1];
				int result = 0;
				for (int shift = 0; shift <= 24; shift += 8) {
					double top = ((p00 >>> shift) & 0xFF) * (1 - wx) + ((p10 >>> shift) & 0xFF) * wx;
					double bottom = ((p01 >>> shift) & 0xFF) * (1 - wx) + ((p11 >>> shift) & 0xFF) * wx;
					int channel = (int) Math.round(top * (1 - wy) + bottom * wy);
					result |= channel << shift;
				}
				out[oy * outWidth + ox] = result;
			}
		}
		return out;
	}

	/** Each pixel becomes the mean of the {@code 2 * radius + 1} pixels around it in its row (clamped at the edges). */
	static int[] boxBlurHorizontally(int[] argb, int width, int height, int radius) {
		int[] out = new int[argb.length];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int a = 0, r = 0, g = 0, b = 0, n = 0;
				for (int dx = -radius; dx <= radius; dx++) {
					int p = argb[y * width + Math.max(0, Math.min(width - 1, x + dx))];
					a += p >>> 24;
					r += (p >>> 16) & 0xFF;
					g += (p >>> 8) & 0xFF;
					b += p & 0xFF;
					n++;
				}
				out[y * width + x] = (a / n) << 24 | (r / n) << 16 | (g / n) << 8 | (b / n);
			}
		}
		return out;
	}

	static int[] flipVertically(int[] argb, int width, int height) {
		int[] out = new int[argb.length];
		for (int y = 0; y < height; y++) {
			System.arraycopy(argb, y * width, out, (height - 1 - y) * width, width);
		}
		return out;
	}

	static int[] swapRedBlue(int[] argb) {
		int[] out = new int[argb.length];
		for (int i = 0; i < argb.length; i++) {
			int p = argb[i];
			out[i] = (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
		}
		return out;
	}

	static int[] withAlpha(int[] argb, int alpha) {
		int[] out = new int[argb.length];
		for (int i = 0; i < argb.length; i++) {
			out[i] = (argb[i] & 0x00FFFFFF) | (alpha << 24);
		}
		return out;
	}
}
