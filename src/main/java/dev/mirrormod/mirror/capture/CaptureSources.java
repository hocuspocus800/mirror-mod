package dev.mirrormod.mirror.capture;

import java.util.function.Supplier;

import dev.mirrormod.mirror.capture.win32.Win32CaptureSource;

/** The three capture sources: the Windows backend, the test pattern and "unavailable". */
public final class CaptureSources {
	/** {@link CaptureSource#id()} of {@link #testPattern()}, also the {@link WindowInfo#sourceId()} of its window. */
	public static final String TEST_PATTERN_ID = TestPatternSource.ID;

	private CaptureSources() {
	}

	/**
	 * The Windows backend if {@code os.name} starts with "Windows" and the native layer loads, else
	 * {@link #unavailable(String)} with the reason. Loaded once (the result is cached, a failure logged once at WARN);
	 * never throws.
	 */
	public static CaptureSource platform() {
		return Platform.SOURCE;
	}

	/** Lists one window: "Test pattern" by "Mirror", 1920 x 1080 frames at up to 30 fps. */
	public static CaptureSource testPattern() {
		return new TestPatternSource();
	}

	/** Lists nothing; {@link CaptureSource#describe()} returns {@code reason}. */
	public static CaptureSource unavailable(String reason) {
		return new UnavailableSource(reason);
	}

	/**
	 * The selection rule behind {@link #platform()}, with the OS name and the loader passed in so it can be tested on
	 * any machine. {@code windowsLoader} runs only for Windows; anything it throws, errors included, gives
	 * {@link #unavailable(String)}.
	 */
	static CaptureSource select(String osName, Supplier<CaptureSource> windowsLoader) {
		if (osName == null || !osName.startsWith("Windows")) {
			String reason = "not Windows (" + (osName + " " + System.getProperty("os.version", "")).strip() + ")";
			CaptureLog.LOG.info("Mirror: window capture not available: {}", reason);
			return unavailable(reason);
		}
		try {
			return windowsLoader.get();
		} catch (Throwable t) {
			String reason = "native layer failed to load: " + t.getClass().getSimpleName()
					+ (t.getMessage() == null ? "" : " (" + t.getMessage().strip() + ")");
			CaptureLog.LOG.warn("Mirror: window capture not available, {}", reason, t);
			return unavailable(reason);
		}
	}

	private static final class Platform {
		static final CaptureSource SOURCE = select(System.getProperty("os.name"), Win32CaptureSource::load);
	}
}
