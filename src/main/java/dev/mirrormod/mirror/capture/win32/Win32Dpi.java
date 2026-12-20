package dev.mirrormod.mirror.capture.win32;

import dev.mirrormod.mirror.capture.CaptureLog;

/**
 * Thread DPI awareness. Under per-monitor-v2 awareness {@code GetWindowRect} answers in physical pixels, matching
 * {@code DWMWA_EXTENDED_FRAME_BOUNDS} (always physical); under any other awareness Windows may scale window
 * coordinates on 125 % and 150 % displays.
 */
final class Win32Dpi {
	private Win32Dpi() {
	}

	/**
	 * Switches the calling thread to per-monitor-v2 awareness and returns the previous context for {@link #leave}, or 0
	 * when Windows refused (logged once to {@code log}).
	 */
	static long enterPerMonitorV2(Win32Api api, CaptureLog log) {
		long previous = api.user32.SetThreadDpiAwarenessContext(Win32Api.DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
		if (previous == 0) {
			log.warnOnce("SetThreadDpiAwarenessContext", "Mirror: could not make the thread per-monitor DPI aware;"
					+ " window sizes may be scaled on high-DPI displays", null);
		}
		return previous;
	}

	/** Restores the context {@link #enterPerMonitorV2} returned (nothing to do for 0). */
	static void leave(Win32Api api, long previous) {
		if (previous != 0) {
			api.user32.SetThreadDpiAwarenessContext(previous);
		}
	}
}
