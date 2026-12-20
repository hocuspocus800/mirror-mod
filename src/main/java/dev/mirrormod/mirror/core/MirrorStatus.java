package dev.mirrormod.mirror.core;

/**
 * What the status line under the window list shows. Built by {@link MirrorState#status()}; the panel maps it to its
 * model and strings.
 *
 * @param kind         which of the five states
 * @param sourceWidth  {@link Kind#LIVE} only: the source size in physical pixels, 0 while unknown
 * @param sourceHeight see {@code sourceWidth}
 * @param fps          {@link Kind#LIVE} only: the measured capture rate, {@link Double#NaN} until measured (then only
 *                     the size is shown)
 * @param pausedReason {@link Kind#PAUSED} only, else null
 */
public record MirrorStatus(Kind kind, int sourceWidth, int sourceHeight, double fps, PausedReason pausedReason) {
	public enum Kind {
		/** Green dot, "Live" + "W × H · N fps". A session is running (also while it waits for its first frame). */
		LIVE,
		/** Amber dot, "Paused" + the reason. The last frame stays on screen; capture resumes by itself. */
		PAUSED,
		/** Red dot, "Window closed". Shown after the mirrored window went away until another one is picked. */
		STOPPED,
		/** Grey dot, "Not mirroring": nothing selected, or the toggle is off. */
		IDLE,
		/** Grey dot, "Not available": no source can capture on this system and nothing is selected. */
		UNAVAILABLE
	}

	public enum PausedReason {
		/** "window is minimized". */
		MINIMIZED,
		/** "capture failed". */
		CAPTURE_FAILED
	}

	public static MirrorStatus live(int sourceWidth, int sourceHeight, double fps) {
		return new MirrorStatus(Kind.LIVE, sourceWidth, sourceHeight, fps, null);
	}

	public static MirrorStatus paused(PausedReason reason) {
		return new MirrorStatus(Kind.PAUSED, 0, 0, Double.NaN, reason);
	}

	public static MirrorStatus stopped() {
		return new MirrorStatus(Kind.STOPPED, 0, 0, Double.NaN, null);
	}

	public static MirrorStatus idle() {
		return new MirrorStatus(Kind.IDLE, 0, 0, Double.NaN, null);
	}

	public static MirrorStatus unavailable() {
		return new MirrorStatus(Kind.UNAVAILABLE, 0, 0, Double.NaN, null);
	}
}
