package dev.mirrormod.mirror.capture;

import java.util.Arrays;

/**
 * The time between consecutive published frames over the last {@code capacity} frames, for the pacing figures in
 * {@link CaptureStats}: an even 33 ms at 30 fps, or a mix of short and long gaps when the capture thread wakes late.
 * A pause starts a new run ({@link #gap()}), so the time spent minimized is not counted as one long interval.
 *
 * <p>Not thread-safe: the owner synchronizes.
 */
final class FrameIntervals {
	private final long[] ring;
	private int count;
	private int next;
	private long last = -1;

	FrameIntervals(int capacity) {
		this.ring = new long[capacity];
	}

	/** A frame was published at {@code nanos} ({@link System#nanoTime()}). */
	void mark(long nanos) {
		if (last >= 0) {
			ring[next] = nanos - last;
			next = (next + 1) % ring.length;
			count = Math.min(count + 1, ring.length);
		}
		last = nanos;
	}

	/** The next frame starts a new run: no interval is measured from the frame before it. */
	void gap() {
		last = -1;
	}

	/** The {@code p}-th percentile (0 to 100, nearest rank) of the recorded intervals in milliseconds; NaN if none. */
	double percentileMillis(double p) {
		if (count == 0) {
			return Double.NaN;
		}
		long[] sorted = Arrays.copyOf(ring, count);
		Arrays.sort(sorted);
		int rank = (int) Math.ceil(p / 100.0 * count);
		return sorted[Math.clamp(rank - 1, 0, count - 1)] / 1e6;
	}
}
