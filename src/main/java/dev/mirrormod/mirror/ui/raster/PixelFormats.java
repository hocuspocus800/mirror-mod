package dev.mirrormod.mirror.ui.raster;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Pixel layout conversions for UI rasters. Pure Java. */
public final class PixelFormats {
	private PixelFormats() {
	}

	/**
	 * {@code 0xAARRGGBB} to {@code 0xAABBGGRR} (swap R and B), for {@code n} pixels. Alpha (and premultiplication)
	 * is kept as is. {@code src} and {@code dst} may be the same array.
	 */
	public static void argbToAbgr(int[] src, int[] dst, int n) {
		for (int i = 0; i < n; i++) {
			int p = src[i];
			dst[i] = (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
		}
	}

	/**
	 * Stores {@code 0xAABBGGRR} ints so that the bytes in memory are R, G, B, A (the int read little-endian), from
	 * {@code dst}'s position on; the position is left unchanged. A bulk copy (a memcpy on little-endian machines).
	 */
	public static void putAbgrAsRgbaBytes(int[] abgr, int n, ByteBuffer dst) {
		if (dst.remaining() < n * 4) {
			throw new IllegalArgumentException("Need " + (n * 4) + " bytes, buffer has " + dst.remaining());
		}
		dst.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(abgr, 0, n);
	}
}
