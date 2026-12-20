package dev.mirrormod.mirror.capture;

import java.nio.ByteBuffer;

/**
 * One captured picture, pooled and reused by its session.
 *
 * <p>Pixel layout of {@link #rgba()}: bytes R, G, B, A per pixel, rows top to bottom, tightly packed
 * (stride = {@code width * 4}), alpha always 255. Positions 0 to {@code width * height * 4}; the buffer is direct and
 * may be larger than that (capacity is reused across sizes). This is exactly what
 * {@code CommandEncoder#writeToTexture(GpuTexture, ByteBuffer, 0, 0, 0, 0, w, h)} with {@code GpuFormat.RGBA8_UNORM} takes.
 *
 * <p>Frames stay in memory in the game process. Never write them to disk or send them anywhere (privacy).
 */
public final class Frame {
	private ByteBuffer rgba;
	private int width;
	private int height;
	private int sourceWidth;
	private int sourceHeight;
	private long sequence;
	private long capturedAtNanos;

	/** Producer side: a frame whose buffer holds at least {@code capacityBytes}. */
	public Frame(int capacityBytes) {
		this.rgba = ByteBuffer.allocateDirect(Math.max(4, capacityBytes));
	}

	/** Producer side: make sure the buffer holds {@code width * height} pixels and set the sizes. */
	public void prepare(int width, int height, int sourceWidth, int sourceHeight) {
		int needed = Math.multiplyExact(Math.multiplyExact(width, height), 4);
		if (rgba.capacity() < needed) {
			rgba = ByteBuffer.allocateDirect(needed);
		}
		rgba.clear().limit(needed);
		this.width = width;
		this.height = height;
		this.sourceWidth = sourceWidth;
		this.sourceHeight = sourceHeight;
	}

	/** Producer side: stamp the frame just before publishing it. */
	public void stamp(long sequence, long capturedAtNanos) {
		this.sequence = sequence;
		this.capturedAtNanos = capturedAtNanos;
	}

	/** The pixels; position 0, limit {@code width * height * 4}. Callers must not change position/limit permanently. */
	public ByteBuffer rgba() {
		return rgba;
	}

	/** Width of the published picture (after any area downscale). */
	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	/** Width of the source window in physical pixels (before any downscale). */
	public int sourceWidth() {
		return sourceWidth;
	}

	public int sourceHeight() {
		return sourceHeight;
	}

	/** Increases by one per published frame of a session. */
	public long sequence() {
		return sequence;
	}

	/** {@link System#nanoTime()} when the capture of this frame finished. */
	public long capturedAtNanos() {
		return capturedAtNanos;
	}
}
