package dev.mirrormod.mirror.capture;

/**
 * One window a {@link CaptureSource} can mirror, as listed for the settings screen.
 *
 * <p>Pure Java: no Minecraft imports anywhere in {@code dev.mirrormod.mirror.capture}.
 *
 * @param sourceId     {@link CaptureSource#id()} of the source that listed it
 * @param handle       the native window handle (HWND) for the Windows source; 0 for the test pattern
 * @param processId    the owning process id, or 0 if unknown
 * @param title        the raw window title exactly as the OS reports it (used for persistence matching).
 *                     Never log above debug level (privacy).
 * @param displayTitle the title as shown in the list row (for example with a trailing {@code " - " + appName} removed)
 * @param appName      the app name shown under the title (file description, else exe name without ".exe", else a generic name)
 * @param width        the window's visible size in physical pixels (extended frame bounds), 0 if unknown
 * @param height       see {@code width}
 */
public record WindowInfo(
		String sourceId,
		long handle,
		long processId,
		String title,
		String displayTitle,
		String appName,
		int width,
		int height) {

	/** True when this is the same window as {@code other} (same source and handle; titles may have changed). */
	public boolean sameWindow(WindowInfo other) {
		return other != null && sourceId.equals(other.sourceId) && handle == other.handle;
	}
}
