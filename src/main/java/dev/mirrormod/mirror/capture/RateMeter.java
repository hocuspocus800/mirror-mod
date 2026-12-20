package dev.mirrormod.mirror.capture;

/**
 * Frames published per second, measured over windows of about one second: {@link #mark(long)} once per published
 * frame; the rate updates when a window closes and is {@link Double#NaN} before the first window closes.
 *
 * <p>Counts intervals between marks, so a steady stream at {@code f} fps reads exactly {@code f}. Not thread-safe:
 * used on the capture thread only (the session publishes the value through its {@link SessionStatus}).
 */
public final class RateMeter {
	/** The measurement window used by capture sessions. */
	public static final long DEFAULT_WINDOW_NANOS = 1_000_000_000L;

	private final long windowNanos;
	private boolean started;
	private long windowStart;
	private int intervals;
	private double rate = Double.NaN;

	public RateMeter(long windowNanos) {
		if (windowNanos <= 0) {
			throw new IllegalArgumentException("window must be positive: " + windowNanos);
		}
		this.windowNanos = windowNanos;
	}

	/** Records a published frame at {@code nowNanos} ({@link System#nanoTime()} scale). */
	public void mark(long nowNanos) {
		if (!started) {
			started = true;
			windowStart = nowNanos;
			intervals = 0;
			return;
		}
		intervals++;
		long elapsed = nowNanos - windowStart;
		if (elapsed >= windowNanos) {
			rate = intervals * 1e9 / elapsed;
			windowStart = nowNanos;
			intervals = 0;
		}
	}

	/** The last measured rate, or {@link Double#NaN} before the first measurement (and after {@link #reset()}). */
	public double rate() {
		return rate;
	}

	/** Forgets the stream, for example when it pauses: the gap is not counted and the rate is NaN until measured again. */
	public void reset() {
		started = false;
		intervals = 0;
		rate = Double.NaN;
	}
}
