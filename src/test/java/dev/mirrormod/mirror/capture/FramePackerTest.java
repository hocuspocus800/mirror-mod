package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Random;

import org.junit.jupiter.api.Test;

class FramePackerTest {
	private static int[] randomPixels(int n, long seed) {
		Random random = new Random(seed);
		int[] px = new int[n];
		for (int i = 0; i < n; i++) {
			px[i] = random.nextInt();
		}
		return px;
	}

	/** The frame's pixels read back as RGBA-in-memory ints (0xAABBGGRR). */
	private static int[] frameInts(Frame frame) {
		int[] out = new int[frame.width() * frame.height()];
		frame.rgba().duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(0, out);
		return out;
	}

	/** Reference: crop, then box downscale, then convert each pixel. */
	private static int[] reference(int[] src, int stride, int rows, PixelRect crop, int k) {
		int[] cropped = Pixels.crop(src, stride, rows, crop);
		int[] scaled = Pixels.boxDownscale(cropped, crop.width(), crop.height(), k);
		Pixels.bgraToRgba(scaled, 0, scaled, 0, scaled.length);
		return scaled;
	}

	@Test
	void matchesCropDownscaleConvertForManyShapes() {
		FramePacker packer = new FramePacker();
		Frame frame = new Frame(0);
		int[][] shapes = {{37, 23}, {64, 64}, {101, 7}, {5, 90}};
		PixelRect[] crops = new PixelRect[3];
		for (int[] shape : shapes) {
			int stride = shape[0];
			int rows = shape[1];
			int[] src = randomPixels(stride * rows, stride * 31L + rows);
			crops[0] = new PixelRect(0, 0, stride, rows);
			crops[1] = new PixelRect(1, 2, stride - 3, rows - 2);
			crops[2] = new PixelRect(stride / 3, rows / 4, Math.max(1, stride / 2), Math.max(1, rows / 2));
			for (PixelRect crop : crops) {
				for (int k = 1; k <= 5; k++) {
					packer.pack(IntBuffer.wrap(src), stride, crop, k, frame);
					assertArrayEquals(reference(src, stride, rows, crop, k), frameInts(frame),
							"shape " + stride + "x" + rows + " crop " + crop + " k " + k);
				}
			}
		}
	}

	@Test
	void setsPublishedAndSourceSizes() {
		FramePacker packer = new FramePacker();
		Frame frame = new Frame(0);
		int[] src = new int[1922 * 1081];
		packer.pack(IntBuffer.wrap(src), 1922, new PixelRect(1, 0, 1920, 1080), 3, frame);
		assertEquals(640, frame.width());
		assertEquals(360, frame.height());
		assertEquals(1920, frame.sourceWidth());
		assertEquals(1080, frame.sourceHeight());
		assertEquals(640 * 360 * 4, frame.rgba().limit());
		assertEquals(0, frame.rgba().position());
		assertTrue(frame.rgba().isDirect());
	}

	@Test
	void writesRgbaBytesWithOpaqueAlpha() {
		FramePacker packer = new FramePacker();
		Frame frame = new Frame(0);
		// GDI bytes B=0x30 G=0x20 R=0x10 A=0 and B=0xF0 G=0xE0 R=0xD0 A=0.
		packer.pack(IntBuffer.wrap(new int[] {0x00102030, 0x00D0E0F0}), 2, new PixelRect(0, 0, 2, 1), 1, frame);
		byte[] bytes = new byte[8];
		frame.rgba().get(0, bytes);
		assertArrayEquals(new byte[] {0x10, 0x20, 0x30, (byte) 0xFF, (byte) 0xD0, (byte) 0xE0, (byte) 0xF0, (byte) 0xFF}, bytes);
	}

	@Test
	void readsAGdiStyleLittleEndianByteBufferView() {
		ByteBuffer dib = ByteBuffer.allocateDirect(3 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 6; i++) {
			dib.put(i * 4, (byte) (i * 10));       // B
			dib.put(i * 4 + 1, (byte) (i * 10 + 1)); // G
			dib.put(i * 4 + 2, (byte) (i * 10 + 2)); // R
			dib.put(i * 4 + 3, (byte) 0);           // A
		}
		Frame frame = new Frame(0);
		new FramePacker().pack(dib.asIntBuffer(), 3, new PixelRect(1, 1, 2, 1), 1, frame);
		byte[] bytes = new byte[8];
		frame.rgba().get(0, bytes);
		assertArrayEquals(new byte[] {42, 41, 40, (byte) 0xFF, 52, 51, 50, (byte) 0xFF}, bytes);
	}

	@Test
	void reusesTheFrameBufferAcrossSizes() {
		FramePacker packer = new FramePacker();
		Frame frame = new Frame(0);
		int[] big = randomPixels(200 * 100, 1);
		packer.pack(IntBuffer.wrap(big), 200, new PixelRect(0, 0, 200, 100), 1, frame);
		ByteBuffer buffer = frame.rgba();
		int[] small = randomPixels(30 * 20, 2);
		packer.pack(IntBuffer.wrap(small), 30, new PixelRect(0, 0, 30, 20), 1, frame);
		assertTrue(buffer == frame.rgba(), "smaller pictures reuse the buffer");
		assertEquals(30 * 20 * 4, frame.rgba().limit());
		assertArrayEquals(reference(small, 30, 20, new PixelRect(0, 0, 30, 20), 1), frameInts(frame));
	}

	@Test
	void rejectsCropsOutsideTheSource() {
		FramePacker packer = new FramePacker();
		Frame frame = new Frame(0);
		IntBuffer src = IntBuffer.wrap(new int[10 * 10]);
		assertThrows(IllegalArgumentException.class, () -> packer.pack(src, 10, new PixelRect(5, 0, 6, 1), 1, frame));
		assertThrows(IllegalArgumentException.class, () -> packer.pack(src, 10, new PixelRect(0, 5, 1, 6), 1, frame));
		assertThrows(IllegalArgumentException.class, () -> packer.pack(src, 10, new PixelRect(0, 0, 0, 1), 1, frame));
		assertThrows(IllegalArgumentException.class, () -> packer.pack(src, 10, new PixelRect(0, 0, 1, 1), 0, frame));
	}
}
