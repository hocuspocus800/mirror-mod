package dev.mirrormod.mirror.capture;

/**
 * Snapshot of a {@link CaptureSession}'s state.
 *
 * @param kind         what the session is doing
 * @param sourceWidth  the source window's size in physical pixels (0 until known)
 * @param sourceHeight see {@code sourceWidth}
 * @param fps          the measured capture rate (frames published per second over roughly the last second), or
 *                     {@link Double#NaN} before the first measurement
 */
public record SessionStatus(Kind kind, int sourceWidth, int sourceHeight, double fps) {
	public enum Kind {
		/** Opened, no frame yet. */
		STARTING,
		/** Frames are arriving. */
		LIVE,
		/** The source is minimized; the last frame stays on screen; resumes by itself. */
		PAUSED_MINIMIZED,
		/** A capture call failed; the last frame stays on screen; retries by itself. */
		PAUSED_FAILED,
		/** The source window went away. Terminal: the session publishes nothing more. */
		CLOSED
	}

	public static SessionStatus starting() {
		return new SessionStatus(Kind.STARTING, 0, 0, Double.NaN);
	}
}
