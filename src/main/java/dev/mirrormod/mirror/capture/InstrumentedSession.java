package dev.mirrormod.mirror.capture;

/**
 * A {@link CaptureSession} that also reports how long its captures take. Every session from
 * {@link CaptureSources#platform()} and {@link CaptureSources#testPattern()} implements it; the self-test and the
 * Windows CI job read {@link #stats()}.
 */
public interface InstrumentedSession extends CaptureSession {
	/** A thread-safe snapshot of the capture-time statistics since the session started. */
	CaptureStats stats();
}
