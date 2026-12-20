package dev.mirrormod.mirror.capture;

import java.util.List;

/**
 * The source used when window capture cannot work (not Windows, or the native layer failed to load): lists nothing,
 * and a session opened anyway reports {@link SessionStatus.Kind#CLOSED} at once and never publishes a frame.
 */
final class UnavailableSource implements CaptureSource {
	static final String ID = "unavailable";

	private final String reason;

	UnavailableSource(String reason) {
		this.reason = reason;
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public boolean isAvailable() {
		return false;
	}

	@Override
	public String describe() {
		return reason;
	}

	@Override
	public List<WindowInfo> listWindows() {
		return List.of();
	}

	@Override
	public CaptureSession open(WindowInfo window, CaptureSettings settings) {
		return new ClosedSession(window);
	}

	private record ClosedSession(WindowInfo window) implements CaptureSession {
		private static final SessionStatus CLOSED = new SessionStatus(SessionStatus.Kind.CLOSED, 0, 0, Double.NaN);

		@Override
		public Frame takeNewest() {
			return null;
		}

		@Override
		public void release(Frame frame) {
			throw new IllegalArgumentException("This session never hands out frames");
		}

		@Override
		public SessionStatus status() {
			return CLOSED;
		}

		@Override
		public void setDisplaySize(int width, int height) {
		}

		@Override
		public void close() {
		}
	}
}
