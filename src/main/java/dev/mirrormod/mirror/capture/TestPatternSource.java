package dev.mirrormod.mirror.capture;

import java.nio.IntBuffer;
import java.util.List;

import dev.mirrormod.mirror.pattern.TestPattern;

/**
 * The built-in picture source: one "window" showing the {@link TestPattern} at 1920 x 1080 with a counter that changes
 * every frame, at up to 30 fps. Its sessions run through the same {@link CaptureLoop}, {@link FramePacker} and
 * downscale path as real windows; the pattern's pixels even have alpha 0 like a GDI bitmap.
 */
final class TestPatternSource implements CaptureSource {
	static final String ID = "test-pattern";
	static final int WIDTH = 1920;
	static final int HEIGHT = 1080;
	static final int MAX_FPS = 30;
	static final WindowInfo WINDOW = new WindowInfo(ID, 0, 0, "Test pattern", "Test pattern", "Mirror", WIDTH, HEIGHT);

	@Override
	public String id() {
		return ID;
	}

	@Override
	public boolean isAvailable() {
		return true;
	}

	@Override
	public String describe() {
		return "built-in test pattern, " + WIDTH + " × " + HEIGHT + " at up to " + MAX_FPS + " fps";
	}

	@Override
	public List<WindowInfo> listWindows() {
		return List.of(WINDOW);
	}

	@Override
	public CaptureSession open(WindowInfo window, CaptureSettings settings) {
		if (!WINDOW.sameWindow(window)) {
			throw new IllegalArgumentException("Not the test pattern window: " + window.sourceId());
		}
		CaptureSettings capped = new CaptureSettings(Math.min(settings.maxFps(), MAX_FPS));
		return CaptureLoop.start(WINDOW, capped, new PatternGrabber());
	}

	/** Draws the next pattern frame; the pattern is created on the capture thread at the first grab. */
	private static final class PatternGrabber implements Grabber {
		private static final PixelRect WHOLE = new PixelRect(0, 0, WIDTH, HEIGHT);

		private TestPattern pattern;
		private IntBuffer pixels;
		private long counter;

		@Override
		public GrabResult grab() {
			if (pattern == null) {
				pattern = new TestPattern(WIDTH, HEIGHT);
				pixels = IntBuffer.wrap(pattern.pixels());
			}
			pattern.render(counter++);
			return new GrabResult.Picture(pixels, WIDTH, HEIGHT, WHOLE);
		}

		@Override
		public void close() {
			pattern = null;
			pixels = null;
		}
	}
}
