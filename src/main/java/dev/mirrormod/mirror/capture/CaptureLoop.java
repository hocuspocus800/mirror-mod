package dev.mirrormod.mirror.capture;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import dev.mirrormod.mirror.capture.SessionStatus.Kind;

/**
 * A capture session: one daemon thread that runs a {@link Grabber} at up to {@link CaptureSettings#maxFps()}, packs
 * each picture into a pooled {@link Frame} ({@link FramePacker}, downscaled per {@link DownscalePolicy} for the current
 * {@link #setDisplaySize display size}) and publishes it through a {@link FrameExchange}.
 *
 * <p>Status: {@code STARTING} until the first frame, {@code LIVE} while frames arrive, {@code PAUSED_MINIMIZED} and
 * {@code PAUSED_FAILED} (any exception from the grabber counts as a failure: logged once per kind, never rethrown)
 * while the grabber reports them, resuming by itself; {@code CLOSED} when the grabber reports the source gone, which
 * ends the thread. {@link #close()} does not set {@code CLOSED}: that state means the source went away. A grabber
 * that stops returning (a hung window blocks {@code PrintWindow}) is reported as {@code PAUSED_FAILED} once no frame
 * was published for {@link #stallNanos()} ({@value #STALL_FLOOR_NANOS} ns or ten frame intervals, whichever is longer),
 * and as {@code LIVE} again with the next frame.
 *
 * <p>Timing: captures start on a fixed schedule of {@code 1 / maxFps}; the thread parks until the next slot (never
 * spins). When a capture takes longer than a slot, the next one starts right after it (at least
 * {@value #MIN_GAP_NANOS} ns later), without catching up. While paused it retries at most every
 * {@value #PAUSED_RETRY_NANOS} ns.
 *
 * <p>Closing: {@link #closeWithoutWaiting()} only tells the thread to stop (for the render thread, which never waits on
 * the capture thread); {@link #close()} also waits for it, at most {@value #JOIN_MILLIS} ms.
 */
public final class CaptureLoop implements InstrumentedSession {
	/** Retry interval floor while the source is minimized or failing. */
	static final long PAUSED_RETRY_NANOS = 100_000_000L;
	/** Smallest pause between two captures, so a slow source never keeps the thread busy without a break. */
	static final long MIN_GAP_NANOS = 1_000_000L;
	/** Shortest time without a new frame after which a live session counts as stalled. */
	static final long STALL_FLOOR_NANOS = 1_000_000_000L;
	/** Frame intervals kept for the pacing percentiles. */
	private static final int INTERVALS_KEPT = 512;
	private static final long JOIN_MILLIS = 1000;

	private final WindowInfo window;
	private final long frameIntervalNanos;
	private final Grabber grabber;
	private final Thread thread;
	private final FrameExchange exchange = new FrameExchange();
	private final AtomicLong displaySize = new AtomicLong();
	private final AtomicBoolean closing = new AtomicBoolean();
	private final AtomicBoolean joinWarned = new AtomicBoolean();
	private final TimeStats times = new TimeStats();
	private volatile SessionStatus status = SessionStatus.starting();
	/** When the session started or last published a frame ({@link System#nanoTime()}). */
	private volatile long lastProgressNanos = System.nanoTime();

	// Capture thread only.
	private final FramePacker packer = new FramePacker();
	private final RateMeter rate = new RateMeter(RateMeter.DEFAULT_WINDOW_NANOS);
	private final CaptureLog log = new CaptureLog();
	private long sequence;

	private CaptureLoop(WindowInfo window, CaptureSettings settings, Grabber grabber) {
		this.window = window;
		this.frameIntervalNanos = Math.round(1e9 / settings.maxFps());
		this.grabber = grabber;
		this.thread = new Thread(this::run, "Mirror capture (" + window.sourceId() + ")");
		this.thread.setDaemon(true);
	}

	/** Starts capturing {@code window} with {@code grabber} on a new daemon thread and returns at once. */
	public static CaptureLoop start(WindowInfo window, CaptureSettings settings, Grabber grabber) {
		CaptureLoop loop = new CaptureLoop(window, settings, grabber);
		loop.thread.start();
		return loop;
	}

	@Override
	public WindowInfo window() {
		return window;
	}

	@Override
	public Frame takeNewest() {
		return exchange.takeNewest();
	}

	@Override
	public void release(Frame frame) {
		exchange.release(frame);
	}

	/**
	 * The status the capture thread last set; {@code PAUSED_FAILED} instead of {@code STARTING} or {@code LIVE} while
	 * the thread has been stuck in one capture call for {@link #stallNanos()}.
	 */
	@Override
	public SessionStatus status() {
		SessionStatus current = status;
		Kind kind = current.kind();
		if ((kind == Kind.LIVE || kind == Kind.STARTING) && !closing.get()
				&& System.nanoTime() - lastProgressNanos > stallNanos()) {
			return new SessionStatus(Kind.PAUSED_FAILED, current.sourceWidth(), current.sourceHeight(), Double.NaN);
		}
		return current;
	}

	/** How long without a new frame counts as stalled: {@value #STALL_FLOOR_NANOS} ns or ten frame intervals. */
	long stallNanos() {
		return Math.max(STALL_FLOOR_NANOS, 10 * frameIntervalNanos);
	}

	@Override
	public void setDisplaySize(int width, int height) {
		displaySize.set(((long) Math.max(0, width) << 32) | Math.max(0, height));
	}

	@Override
	public CaptureStats stats() {
		return times.snapshot();
	}

	/**
	 * Tells the capture thread to stop and returns at once: no capture starts after this, and the thread releases its
	 * native resources as soon as a capture call in progress returns.
	 */
	@Override
	public void closeWithoutWaiting() {
		if (closing.compareAndSet(false, true)) {
			LockSupport.unpark(thread);
		}
	}

	/** {@link #closeWithoutWaiting()}, then waits up to {@value #JOIN_MILLIS} ms for the thread to finish. */
	@Override
	public void close() {
		closeWithoutWaiting();
		if (Thread.currentThread() == thread || !thread.isAlive()) {
			return;
		}
		try {
			thread.join(JOIN_MILLIS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (thread.isAlive() && joinWarned.compareAndSet(false, true)) {
			CaptureLog.LOG.warn("Mirror: the capture thread did not stop within {} ms; it releases its resources when the"
					+ " current capture call returns", JOIN_MILLIS);
		}
	}

	private void run() {
		try {
			long next = System.nanoTime();
			while (!closing.get()) {
				boolean published = captureOnce();
				if (status.kind() == Kind.CLOSED) {
					break;
				}
				next += published ? frameIntervalNanos : Math.max(frameIntervalNanos, PAUSED_RETRY_NANOS);
				long earliest = System.nanoTime() + MIN_GAP_NANOS;
				if (next - earliest < 0) {
					next = earliest;
				}
				sleepUntil(next);
			}
		} finally {
			try {
				grabber.close();
			} catch (Throwable t) {
				CaptureLog.LOG.warn("Mirror: releasing capture resources failed", t);
			}
		}
	}

	/** One capture attempt; true if a frame was published. Never throws. */
	private boolean captureOnce() {
		long start = System.nanoTime();
		try {
			return switch (grabber.grab()) {
				case GrabResult.Picture picture -> publish(picture, start);
				case GrabResult.Minimized minimized -> {
					pause(Kind.PAUSED_MINIMIZED);
					yield false;
				}
				case GrabResult.Closed closed -> {
					pause(Kind.CLOSED);
					yield false;
				}
				case GrabResult.Failed failed -> {
					fail(failed.kind(), null);
					yield false;
				}
			};
		} catch (Throwable t) {
			// Native failures surface as Errors too (UnsatisfiedLinkError, JNA's "Invalid memory access", direct buffer
			// OutOfMemoryError): none of them may end the thread or reach the game.
			fail(t.getClass().getName(), t);
			return false;
		}
	}

	private boolean publish(GrabResult.Picture picture, long start) {
		long grabbed = System.nanoTime();
		PixelRect crop = picture.crop();
		int k = DownscalePolicy.factor(crop.width(), (int) (displaySize.get() >>> 32));
		Frame frame = exchange.acquire();
		if (frame == null) {
			// The consumer holds every other frame (it should hold at most one): skip this picture.
			return false;
		}
		boolean published = false;
		try {
			packer.pack(picture.pixels(), picture.stride(), crop, k, frame);
			long finished = System.nanoTime();
			frame.stamp(++sequence, finished);
			exchange.publish(frame);
			published = true;
			lastProgressNanos = finished;
			times.record(grabbed - start, finished - grabbed, finished);
			rate.mark(finished);
			setStatus(new SessionStatus(Kind.LIVE, crop.width(), crop.height(), rate.rate()));
			return true;
		} finally {
			if (!published) {
				exchange.abandon(frame);
			}
		}
	}

	private void pause(Kind kind) {
		rate.reset();
		times.gap();
		SessionStatus current = status;
		setStatus(new SessionStatus(kind, current.sourceWidth(), current.sourceHeight(), Double.NaN));
	}

	private void fail(String kind, Throwable error) {
		times.failure();
		log.warnOnce(kind, "Mirror: capture failed (" + kind + ") for a " + window.sourceId()
				+ " window; keeping the last frame and retrying", error);
		pause(Kind.PAUSED_FAILED);
	}

	private void setStatus(SessionStatus next) {
		Kind previous = status.kind();
		status = next;
		if (previous != next.kind() && CaptureLog.LOG.isDebugEnabled()) {
			CaptureLog.LOG.debug("Mirror: capture of {} window {} {} -> {}", window.sourceId(),
					Long.toHexString(window.handle()), previous, next.kind());
		}
	}

	private void sleepUntil(long deadline) {
		while (!closing.get()) {
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0) {
				return;
			}
			LockSupport.parkNanos(this, remaining);
		}
	}

	/** Capture-time accumulator; written by the capture thread, read by any thread. */
	private static final class TimeStats {
		private long frames;
		private long failures;
		private long firstNanos = -1;
		private long totalNanos;
		private long grabNanos;
		private long convertNanos;
		private long worstNanos;
		private final FrameIntervals intervals = new FrameIntervals(INTERVALS_KEPT);

		synchronized void record(long grab, long convert, long publishedAt) {
			intervals.mark(publishedAt);
			frames++;
			if (firstNanos < 0) {
				firstNanos = grab + convert;
				return;
			}
			totalNanos += grab + convert;
			grabNanos += grab;
			convertNanos += convert;
			worstNanos = Math.max(worstNanos, grab + convert);
		}

		synchronized void failure() {
			failures++;
		}

		synchronized void gap() {
			intervals.gap();
		}

		synchronized CaptureStats snapshot() {
			long counted = frames - 1;
			double first = firstNanos < 0 ? Double.NaN : firstNanos / 1e6;
			double p50 = intervals.percentileMillis(50);
			double p95 = intervals.percentileMillis(95);
			if (counted <= 0) {
				return new CaptureStats(frames, failures, first, Double.NaN, Double.NaN, Double.NaN, Double.NaN, p50, p95);
			}
			return new CaptureStats(frames, failures, first, totalNanos / 1e6 / counted, worstNanos / 1e6,
					grabNanos / 1e6 / counted, convertNanos / 1e6 / counted, p50, p95);
		}
	}
}
