package dev.mirrormod.mirror.capture;

/**
 * A running capture of one window. Capture happens on the session's own daemon thread; the newest frame wins and older
 * ones are dropped. All GDI/native calls of a session happen on that thread.
 *
 * <p>Threading contract:
 * <ul>
 *   <li>{@link #takeNewest()} and {@link #release(Frame)} are called from one consumer thread (the render thread) and
 *       never block on the capture thread.</li>
 *   <li>{@link #status()}, {@link #setDisplaySize(int, int)}, {@link #close()} and {@link #closeWithoutWaiting()} may be
 *       called from any thread. The render thread closes with {@link #closeWithoutWaiting()}: it must never wait on the
 *       capture thread, which may be inside a capture call (tens of milliseconds, or longer for a hung window).</li>
 * </ul>
 */
public interface CaptureSession extends AutoCloseable {
	/** The window this session captures. */
	WindowInfo window();

	/**
	 * The newest frame published since the last call, or {@code null} if none arrived. The caller owns the frame until it
	 * passes it to {@link #release(Frame)}; the capture thread never writes to a frame the consumer holds.
	 */
	Frame takeNewest();

	/** Gives a frame obtained from {@link #takeNewest()} back to the session for reuse. */
	void release(Frame frame);

	/** A thread-safe snapshot of the session state. */
	SessionStatus status();

	/**
	 * The size, in framebuffer pixels, the mirror is currently drawn at. When it is less than about half the source size
	 * the capture thread shrinks frames with an area filter before publishing them (so {@link Frame#width()} can be smaller
	 * than {@link Frame#sourceWidth()}). 0 or negative means "unknown, publish at source size".
	 */
	void setDisplaySize(int width, int height);

	/** Stops the capture thread and releases every native handle. Idempotent. Waits at most about a second. */
	@Override
	void close();

	/**
	 * Like {@link #close()}, but returns at once: capturing stops (no capture call starts after this returns) and the
	 * capture thread releases its native handles by itself when a call in progress returns. Idempotent; a later
	 * {@link #close()} still waits for the release. The default simply calls {@link #close()}, for sessions whose close
	 * never waits.
	 */
	default void closeWithoutWaiting() {
		close();
	}
}
