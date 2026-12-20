package dev.mirrormod.mirror.capture;

import java.util.List;

/**
 * Something that can list windows and capture one of them. Three implementations, picked at startup
 * (see {@link CaptureSources}): the Windows backend, the test pattern, and "unavailable".
 *
 * <p>Pure Java. Implementations must never throw from these methods because of a native failure: they log once and
 * degrade (empty list, a session that reports {@link SessionStatus.Kind#PAUSED_FAILED} or {@link SessionStatus.Kind#CLOSED}).
 */
public interface CaptureSource {
	/** Stable id: {@code "win32"}, {@code "test-pattern"} or {@code "unavailable"}. */
	String id();

	/** False for the "unavailable" source and for a Windows source whose native layer failed to load. */
	boolean isAvailable();

	/**
	 * One line for the self-test report about how the native layer loaded, for example
	 * {@code "JNA 5.17.0, user32/gdi32/dwmapi/kernel32/version bound"} or {@code "not Windows (Mac OS X 27.2)"}.
	 */
	String describe();

	/**
	 * The windows that can be mirrored right now, in the order the OS reports them. May take tens of milliseconds:
	 * call it off the render thread. Returns an empty list on failure.
	 */
	List<WindowInfo> listWindows();

	/**
	 * Starts capturing {@code window} on a new daemon thread and returns at once. The session must be
	 * {@link CaptureSession#close() closed} by the caller.
	 */
	CaptureSession open(WindowInfo window, CaptureSettings settings);
}
