package dev.mirrormod.mirror.core;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;

/** A {@link CaptureSession} whose status the test sets; counts {@link #close()} calls. */
final class FakeCaptureSession implements CaptureSession {
	private final WindowInfo window;
	volatile SessionStatus status = SessionStatus.starting();
	private int closeCalls;

	FakeCaptureSession(WindowInfo window) {
		this.window = window;
	}

	void live(int width, int height, double fps) {
		status = new SessionStatus(SessionStatus.Kind.LIVE, width, height, fps);
	}

	void set(SessionStatus.Kind kind) {
		status = new SessionStatus(kind, status.sourceWidth(), status.sourceHeight(), status.fps());
	}

	boolean isClosed() {
		return closeCalls > 0;
	}

	int closeCalls() {
		return closeCalls;
	}

	@Override
	public WindowInfo window() {
		return window;
	}

	@Override
	public Frame takeNewest() {
		return null;
	}

	@Override
	public void release(Frame frame) {
	}

	@Override
	public SessionStatus status() {
		return status;
	}

	@Override
	public void setDisplaySize(int width, int height) {
	}

	@Override
	public void close() {
		closeCalls++;
	}
}
