package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class PixelsTest {
	@Test
	void swapsRedAndBlueAndForcesAlpha() {
		// GDI pixel bytes B=0x33 G=0x22 R=0x11 A=0x00 read little-endian: 0x00112233.
		assertEquals(0xFF332211, Pixels.bgraToRgba(0x00112233));
		assertEquals(0xFF000000, Pixels.bgraToRgba(0x00000000));
		assertEquals(0xFFFFFFFF, Pixels.bgraToRgba(0x7FFFFFFF));
		assertEquals(0xFF0000FF, Pixels.bgraToRgba(0x80FF0000)); // red stays red: R lands in the lowest byte
	}

	@Test
	void bulkIntConversionMatchesSinglePixelAndWorksInPlace() {
		int[] src = {0x00112233, 0x80FF0000, 0x0000FF00, 0xFF0000FF, 0x12345678};
		int[] dst = new int[7];
		Pixels.bgraToRgba(src, 1, dst, 2, 3);
		assertArrayEquals(new int[] {0, 0, 0xFF0000FF, 0xFF00FF00, 0xFFFF0000, 0, 0}, dst);
		Pixels.bgraToRgba(src, 0, src, 0, src.length);
		assertArrayEquals(new int[] {0xFF332211, 0xFF0000FF, 0xFF00FF00, 0xFFFF0000, 0xFF785634}, src);
	}

	@Test
	void byteBufferConversionWritesRgbaBytesWhateverTheByteOrder() {
		for (ByteOrder order : new ByteOrder[] {ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
			ByteBuffer src = ByteBuffer.allocateDirect(12).order(order);
			src.put(new byte[] {9, 9, 9, 9, 0x33, 0x22, 0x11, 0x00, (byte) 0xC0, (byte) 0xB0, (byte) 0xA0, 0x7F});
			src.position(4);
			ByteBuffer dst = ByteBuffer.allocateDirect(8).order(order);
			Pixels.bgraToRgba(src, dst, 2);
			assertEquals(4, src.position(), "source position unchanged");
			assertEquals(0, dst.position(), "destination position unchanged");
			byte[] out = new byte[8];
			dst.get(0, out);
			assertArrayEquals(new byte[] {0x11, 0x22, 0x33, (byte) 0xFF, (byte) 0xA0, (byte) 0xB0, (byte) 0xC0, (byte) 0xFF}, out,
					order.toString());
		}
	}

	@Test
	void byteBufferConversionHandlesMoreThanOneChunk() {
		int n = 10_000;
		ByteBuffer src = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < n; i++) {
			src.putInt(i * 4, i * 0x01020304);
		}
		ByteBuffer dst = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN);
		Pixels.bgraToRgba(src, dst, n);
		for (int i = 0; i < n; i++) {
			assertEquals(Pixels.bgraToRgba(i * 0x01020304), dst.getInt(i * 4), "pixel " + i);
		}
	}

	@Test
	void byteBufferConversionRejectsShortBuffers() {
		assertThrows(IllegalArgumentException.class,
				() -> Pixels.bgraToRgba(ByteBuffer.allocate(7), ByteBuffer.allocate(8), 2));
		assertThrows(IllegalArgumentException.class,
				() -> Pixels.bgraToRgba(ByteBuffer.allocate(8), ByteBuffer.allocate(7), 2));
	}

	@Test
	void cropCopiesTheRectangle() {
		int[] src = new int[5 * 4];
		for (int i = 0; i < src.length; i++) {
			src[i] = i;
		}
		assertArrayEquals(new int[] {6, 7, 8, 11, 12, 13}, Pixels.crop(src, 5, 4, new PixelRect(1, 1, 3, 2)));
		assertArrayEquals(src, Pixels.crop(src, 5, 4, new PixelRect(0, 0, 5, 4)));
		assertArrayEquals(new int[0], Pixels.crop(src, 5, 4, new PixelRect(2, 2, 0, 0)));
	}

	@Test
	void cropRejectsRectanglesOutside() {
		int[] src = new int[20];
		assertThrows(IllegalArgumentException.class, () -> Pixels.crop(src, 5, 4, new PixelRect(3, 0, 3, 1)));
		assertThrows(IllegalArgumentException.class, () -> Pixels.crop(src, 5, 4, new PixelRect(-1, 0, 2, 1)));
		assertThrows(IllegalArgumentException.class, () -> Pixels.crop(src, 5, 4, new PixelRect(0, 3, 1, 2)));
	}

	@Test
	void boxDownscaleAveragesBlocksPerChannel() {
		int[] src = {
				0xFF000000, 0xFF0000FF, 0x00FFFFFF, 0x00FFFFFF,
				0xFF00FF00, 0xFFFF0000, 0x00FFFFFF, 0x00FFFFFF};
		int[] out = Pixels.boxDownscale(src, 4, 2, 2);
		// Block 1: a=255, r=(0+0+0+255)/4=63.75->64, g=(0+0+255+0)/4->64, b=(0+255+0+0)/4->64.
		assertArrayEquals(new int[] {0xFF404040, 0x00FFFFFF}, out);
	}

	@Test
	void boxDownscaleAveragesPartialEdgeBlocksOverExistingPixels() {
		// 5 x 3 with k = 2 gives 3 x 2: the right column and bottom row of blocks are partial.
		int[] src = new int[15];
		for (int i = 0; i < 15; i++) {
			src[i] = 0xFF000000 | (i * 10);
		}
		int[] out = Pixels.boxDownscale(src, 5, 3, 2);
		assertEquals(6, out.length);
		assertEquals(0xFF000000 | Math.round((0 + 10 + 50 + 60) / 4f), out[0]);
		assertEquals(0xFF000000 | Math.round((40 + 90) / 2f), out[2]);         // 1 x 2 block
		assertEquals(0xFF000000 | Math.round((100 + 110) / 2f), out[3]);       // 2 x 1 block
		assertEquals(0xFF000000 | 140, out[5]);                               // 1 x 1 block
	}

	@Test
	void boxDownscaleRoundsHalvesUp() {
		int[] src = {0xFF000000, 0xFF000001};
		assertArrayEquals(new int[] {0xFF000001}, Pixels.boxDownscale(src, 2, 1, 2));
	}

	@Test
	void boxDownscaleByOneCopies() {
		int[] src = {1, 2, 3, 4, 5, 6};
		int[] out = Pixels.boxDownscale(src, 3, 2, 1);
		assertArrayEquals(src, out);
		assertThrows(IllegalArgumentException.class, () -> Pixels.boxDownscale(src, 3, 2, 0));
	}
}
