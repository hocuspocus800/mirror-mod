package dev.mirrormod.mirror.capture;

/**
 * The source-specific part of a capture session, driven by {@link CaptureLoop} on the session's capture thread: both
 * methods are only ever called from that one thread, so native resources (DCs, bitmaps) can live in fields.
 */
public interface Grabber {
	/**
	 * Captures the source once. May throw; the loop catches everything, logs it once per kind, reports
	 * {@link SessionStatus.Kind#PAUSED_FAILED} and tries again.
	 */
	GrabResult grab() throws Exception;

	/** Releases every native resource. Called once, on the capture thread, when the loop ends. */
	void close();
}
