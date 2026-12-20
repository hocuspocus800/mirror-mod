package dev.mirrormod.mirror.capture;

/**
 * Settings for one capture session.
 *
 * @param maxFps the most frames per second the capture thread produces (config value, default 30)
 */
public record CaptureSettings(int maxFps) {
	public static final int DEFAULT_MAX_FPS = 30;

	public CaptureSettings {
		if (maxFps < 1 || maxFps > 240) {
			throw new IllegalArgumentException("maxFps out of range: " + maxFps);
		}
	}

	public static CaptureSettings defaults() {
		return new CaptureSettings(DEFAULT_MAX_FPS);
	}
}
