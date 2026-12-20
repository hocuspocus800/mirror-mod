package dev.mirrormod.mirror.capture;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Hands frames from one producer (the capture thread) to one consumer (the render thread) through a pool of
 * {@value #POOL_SIZE} frames. The newest published frame wins: publishing over a frame the consumer has not taken yet
 * recycles the older one. Lock-free; neither side ever waits for the other.
 *
 * <p>Each frame is in exactly one state at a time: free, being written (producer), pending (published, not taken) or
 * held (consumer). The producer only writes frames it acquired from the free ones, so it never writes a frame the
 * consumer holds. With the consumer holding at most one frame there is always a free frame for the producer; if the
 * consumer holds more, {@link #acquire()} returns {@code null} and the producer skips that frame.
 */
public final class FrameExchange {
	public static final int POOL_SIZE = 3;

	private static final int FREE = 0;
	private static final int WRITING = 1;
	private static final int PENDING = 2;
	private static final int HELD = 3;
	private static final int NONE = -1;

	private final Frame[] frames = new Frame[POOL_SIZE];
	private final AtomicIntegerArray states = new AtomicIntegerArray(POOL_SIZE);
	private final AtomicInteger pending = new AtomicInteger(NONE);

	public FrameExchange() {
		for (int i = 0; i < POOL_SIZE; i++) {
			// Buffers grow on first use (Frame#prepare), so an idle session costs nothing.
			frames[i] = new Frame(0);
		}
	}

	/** Producer: a free frame to write into, or {@code null} if the consumer holds every frame that is not pending. */
	public Frame acquire() {
		for (int i = 0; i < POOL_SIZE; i++) {
			if (states.compareAndSet(i, FREE, WRITING)) {
				return frames[i];
			}
		}
		return null;
	}

	/** Producer: makes {@code frame} (from {@link #acquire()}) the newest; a still-pending older frame becomes free. */
	public void publish(Frame frame) {
		int slot = slotOf(frame);
		if (!states.compareAndSet(slot, WRITING, PENDING)) {
			throw new IllegalStateException("Frame was not acquired for writing");
		}
		int previous = pending.getAndSet(slot);
		if (previous != NONE) {
			// Not taken in time; only this thread can see it now (the consumer takes frames through `pending`).
			states.set(previous, FREE);
		}
	}

	/** Producer: gives back a frame from {@link #acquire()} that will not be published (the write failed). */
	public void abandon(Frame frame) {
		int slot = slotOf(frame);
		if (!states.compareAndSet(slot, WRITING, FREE)) {
			throw new IllegalStateException("Frame was not acquired for writing");
		}
	}

	/** Consumer: the newest published frame not taken yet, or {@code null}. Hold it until {@link #release(Frame)}. */
	public Frame takeNewest() {
		int slot = pending.getAndSet(NONE);
		if (slot == NONE) {
			return null;
		}
		states.set(slot, HELD);
		return frames[slot];
	}

	/** Consumer: returns a frame from {@link #takeNewest()} for reuse. */
	public void release(Frame frame) {
		int slot = slotOf(frame);
		if (!states.compareAndSet(slot, HELD, FREE)) {
			throw new IllegalStateException("Frame is not held by the consumer");
		}
	}

	private int slotOf(Frame frame) {
		for (int i = 0; i < POOL_SIZE; i++) {
			if (frames[i] == frame) {
				return i;
			}
		}
		throw new IllegalArgumentException("Frame does not belong to this exchange");
	}
}
