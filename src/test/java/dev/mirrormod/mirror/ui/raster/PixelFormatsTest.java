package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class PixelFormatsTest {
	@Test
	void swapsRedAndBlueKeepsAlpha() {
		int[] src = {0x80FF0000, 0xFF00FF00, 0x400000FF, 0x12345678};
		int[] dst = new int[4];
		PixelFormats.argbToAbgr(src, dst, 4);
		assertArrayEquals(new int[] {0x800000FF, 0xFF00FF00, 0x40FF0000, 0x12785634}, dst);
	}

	@Test
	void bytesInMemoryAreRgba() {
		for (ByteOrder order : new ByteOrder[] {ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN}) {
			ByteBuffer buf = ByteBuffer.allocateDirect(12).order(order);
			buf.position(4); // writes from the position, leaves it alone
			int[] argb = {0xAA112233, 0xFF445566};
			int[] abgr = new int[2];
			PixelFormats.argbToAbgr(argb, abgr, 2);
			PixelFormats.putAbgrAsRgbaBytes(abgr, 2, buf);
			assertEquals(4, buf.position());
			byte[] out = new byte[8];
			buf.get(4, out);
			assertArrayEquals(new byte[] {0x11, 0x22, 0x33, (byte) 0xAA, 0x44, 0x55, 0x66, (byte) 0xFF}, out, order.toString());
		}
	}

	@Test
	void rejectsShortBuffer() {
		assertThrows(IllegalArgumentException.class,
				() -> PixelFormats.putAbgrAsRgbaBytes(new int[4], 4, ByteBuffer.allocateDirect(15)));
	}
}
