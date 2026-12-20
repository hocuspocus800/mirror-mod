package dev.mirrormod.mirror.capture;

import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * The capture thread's one pass from a source picture to a {@link Frame}: crop, BGRA to RGBA with alpha 255, and the
 * optional integer box downscale, reading each source row once and writing straight into the frame's direct buffer.
 * Produces exactly what {@link Pixels#crop}, {@link Pixels#boxDownscale} and {@link Pixels#bgraToRgba(int)} produce one
 * after the other.
 *
 * <p>Not thread-safe: one instance per capture thread. Its row buffers grow to the widest picture seen and are reused.
 */
public final class FramePacker {
	private int[] row = new int[0];
	private int[] sumR = new int[0];
	private int[] sumG = new int[0];
	private int[] sumB = new int[0];

	/**
	 * Packs {@code crop} of {@code source} into {@code frame}, shrunk by {@code k} (1 = no downscale), and sets the frame's
	 * sizes: published {@code ceil(crop.width / k) x ceil(crop.height / k)}, source {@code crop.width x crop.height}.
	 *
	 * @param source BGRA-in-memory pixels read as {@code 0xAARRGGBB} ints (a little-endian view of GDI bits, or a plain
	 *               Java ARGB array), row-major from index 0
	 * @param stride ints per source row
	 */
	public void pack(IntBuffer source, int stride, PixelRect crop, int k, Frame frame) {
		if (k < 1) {
			throw new IllegalArgumentException("k must be >= 1: " + k);
		}
		if (crop.isEmpty() || crop.x() < 0 || crop.y() < 0 || crop.right() > stride
				|| (long) crop.bottom() * stride > source.capacity()) {
			throw new IllegalArgumentException("Crop " + crop + " outside a source of stride " + stride
					+ " and " + source.capacity() + " pixels");
		}
		int cw = crop.width();
		int ch = crop.height();
		int outW = DownscalePolicy.scaledSize(cw, k);
		int outH = DownscalePolicy.scaledSize(ch, k);
		frame.prepare(outW, outH, cw, ch);
		IntBuffer out = frame.rgba().duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		ensureCapacity(cw, outW);
		if (k == 1) {
			for (int y = 0; y < ch; y++) {
				source.get((crop.y() + y) * stride + crop.x(), row, 0, cw);
				Pixels.bgraToRgba(row, 0, row, 0, cw);
				out.put(y * cw, row, 0, cw);
			}
			return;
		}
		for (int oy = 0; oy < outH; oy++) {
			int y0 = oy * k;
			int y1 = Math.min(ch, y0 + k);
			Arrays.fill(sumR, 0, outW, 0);
			Arrays.fill(sumG, 0, outW, 0);
			Arrays.fill(sumB, 0, outW, 0);
			for (int y = y0; y < y1; y++) {
				source.get((crop.y() + y) * stride + crop.x(), row, 0, cw);
				accumulateRow(cw, k, outW);
			}
			writeRow(out, oy * outW, cw, k, outW, y1 - y0);
		}
	}

	private void accumulateRow(int cw, int k, int outW) {
		for (int ox = 0, x = 0; ox < outW; ox++) {
			int end = Math.min(cw, x + k);
			int r = 0, g = 0, b = 0;
			for (; x < end; x++) {
				int p = row[x];
				r += (p >>> 16) & 0xFF;
				g += (p >>> 8) & 0xFF;
				b += p & 0xFF;
			}
			sumR[ox] += r;
			sumG[ox] += g;
			sumB[ox] += b;
		}
	}

	/** Writes one output row of block means as RGBA-in-memory ints; reuses {@link #row} as the output staging buffer. */
	private void writeRow(IntBuffer out, int outIndex, int cw, int k, int outW, int blockHeight) {
		for (int ox = 0; ox < outW; ox++) {
			int blockWidth = Math.min(k, cw - ox * k);
			int n = blockWidth * blockHeight;
			int half = n / 2;
			int r = (sumR[ox] + half) / n;
			int g = (sumG[ox] + half) / n;
			int b = (sumB[ox] + half) / n;
			row[ox] = 0xFF000000 | (b << 16) | (g << 8) | r;
		}
		out.put(outIndex, row, 0, outW);
	}

	private void ensureCapacity(int width, int outWidth) {
		if (row.length < width) {
			row = new int[width];
		}
		if (sumR.length < outWidth) {
			sumR = new int[outWidth];
			sumG = new int[outWidth];
			sumB = new int[outWidth];
		}
	}
}
