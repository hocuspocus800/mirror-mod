package dev.mirrormod.mirror.test;

import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import dev.mirrormod.mirror.capture.CaptureLoop;
import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.GrabResult;
import dev.mirrormod.mirror.capture.Grabber;
import dev.mirrormod.mirror.capture.PixelRect;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.pattern.TestPattern;

/**
 * Fake desktop windows for client game tests, installed with {@code Mirror.TestHooks.useSources}: sample windows whose
 * capture the test controls. Sessions are real {@link CaptureLoop}s, so the status transitions (starting, live,
 * paused, closed), the frame packing and the downscale are the mod's own; only the grabber is fake. Each window
 * captures as one solid colour, or as the {@link TestPattern} (what a sample window shows does not matter, so any
 * picture will do), with alpha 0 like a GDI bitmap.
 *
 * <p>{@link #setMode}, {@link #reportFps} and {@link #resizeWindows} apply to every session of this source, from any
 * thread.
 */
final class FakeWindowSource implements CaptureSource {
	static final String ID = "fake";

	/** What the next captures report. */
	enum Mode {
		LIVE,
		MINIMIZED,
		FAILED,
		CLOSED
	}

	/** {@link Sample#rgb()} of a window that captures as the test pattern. */
	static final int PATTERN = -1;

	/** A fake window and the colour it captures as ({@code 0xRRGGBB}, or {@link #PATTERN}). */
	record Sample(String app, String title, int width, int height, int rgb) {
	}

	/** The five sample windows of the settings list, in order, with distinct capture colours. */
	static final List<Sample> DESIGN_SAMPLES = List.of(
			new Sample("Chrome", "Lofi beats to build to", 1280, 720, 0x3366CC),
			new Sample("Discord", "#general | Builders Guild", 1280, 720, 0x5865F2),
			new Sample("Spotify", "Daily Mix 2", 1600, 900, 0x1DB954),
			new Sample("Visual Studio Code", "MirrorMod.java, mirror", 1280, 800, 0x1E1E1E),
			new Sample("File Explorer", "Downloads", 1024, 768, 0xF3C13A));

	/**
	 * The list the settings-screen tests show: the five sample rows (Chrome a 1920 × 1080 window showing the test
	 * pattern, so its status line reads "1920 × 1080") plus two below them, out of view, so the list has a scrollbar;
	 * seven rows give its thumb the intended size.
	 */
	static final List<Sample> SETTINGS_SAMPLES = List.of(
			new Sample("Chrome", "Lofi beats to build to", 1920, 1080, PATTERN),
			DESIGN_SAMPLES.get(1), DESIGN_SAMPLES.get(2), DESIGN_SAMPLES.get(3), DESIGN_SAMPLES.get(4),
			new Sample("Notepad", "Untitled", 800, 600, 0xFFFFFF),
			new Sample("Calculator", "Calculator", 320, 500, 0x202020));

	private final List<Sample> samples;
	private final List<WindowInfo> windows;
	private final AtomicInteger listings = new AtomicInteger();
	private volatile Mode mode = Mode.LIVE;
	private volatile double reportedFps = Double.NaN;
	/** The size the windows capture at, {@code {width, height}}; null: each sample's own size. */
	private volatile int[] captureSize;

	FakeWindowSource(List<Sample> samples) {
		this.samples = List.copyOf(samples);
		// Handle = row number + 1; the raw title carries the app suffix the way browser titles do.
		this.windows = IntStream.range(0, this.samples.size())
				.mapToObj(i -> {
					Sample s = this.samples.get(i);
					return new WindowInfo(ID, i + 1, 1000, s.title() + " - " + s.app(), s.title(), s.app(), s.width(),
							s.height());
				})
				.toList();
	}

	void setMode(Mode mode) {
		this.mode = mode;
	}

	/**
	 * Live sessions report this capture rate instead of the measured one, once a rate has been measured (NaN: the
	 * measured rate), so a screenshot of the status line does not depend on the test machine's timing.
	 */
	void reportFps(double fps) {
		this.reportedFps = fps;
	}

	/**
	 * The windows change shape: from the next capture on they come out {@code width x height} (the listed size stays
	 * as it was, like a listing taken before the change). {@code (0, 0)} goes back to each sample's own size.
	 */
	void resizeWindows(int width, int height) {
		this.captureSize = width > 0 && height > 0 ? new int[] {width, height} : null;
	}

	/** How many times the windows were listed. */
	int listings() {
		return listings.get();
	}

	/** The capture colour of the window with this display title. */
	int rgbOf(String displayTitle) {
		return samples.stream().filter(s -> s.title().equals(displayTitle)).findFirst().orElseThrow().rgb();
	}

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
		return "fake windows for game tests";
	}

	@Override
	public List<WindowInfo> listWindows() {
		listings.incrementAndGet();
		return windows;
	}

	@Override
	public CaptureSession open(WindowInfo window, CaptureSettings settings) {
		Sample sample = samples.get((int) window.handle() - 1);
		return new ReportingSession(CaptureLoop.start(window, settings, new FakeGrabber(sample)));
	}

	private final class FakeGrabber implements Grabber {
		private final Sample sample;
		private IntBuffer pixels;
		private int pixelsWidth;
		private int pixelsHeight;
		private TestPattern pattern;
		private long counter;

		FakeGrabber(Sample sample) {
			this.sample = sample;
		}

		@Override
		public GrabResult grab() {
			return switch (mode) {
				case LIVE -> picture();
				case MINIMIZED -> GrabResult.MINIMIZED;
				case FAILED -> new GrabResult.Failed("fake capture failure");
				case CLOSED -> GrabResult.CLOSED;
			};
		}

		private GrabResult picture() {
			int[] size = captureSize;
			int w = size == null ? sample.width() : size[0];
			int h = size == null ? sample.height() : size[1];
			if (pixels == null || w != pixelsWidth || h != pixelsHeight) {
				if (sample.rgb() == PATTERN) {
					pattern = new TestPattern(w, h);
					pixels = IntBuffer.wrap(pattern.pixels());
				} else {
					int[] solid = new int[w * h];
					Arrays.fill(solid, sample.rgb()); // alpha 0, as GDI leaves it
					pixels = IntBuffer.wrap(solid);
				}
				pixelsWidth = w;
				pixelsHeight = h;
			}
			if (pattern != null) {
				pattern.render(counter++);
			}
			return new GrabResult.Picture(pixels, w, h, new PixelRect(0, 0, w, h));
		}

		@Override
		public void close() {
			pixels = null;
			pattern = null;
		}
	}

	/** The capture loop's session, with the rate replaced by {@link #reportFps} once one was measured. */
	private final class ReportingSession implements CaptureSession {
		private final CaptureSession loop;

		ReportingSession(CaptureSession loop) {
			this.loop = loop;
		}

		@Override
		public WindowInfo window() {
			return loop.window();
		}

		@Override
		public Frame takeNewest() {
			return loop.takeNewest();
		}

		@Override
		public void release(Frame frame) {
			loop.release(frame);
		}

		@Override
		public SessionStatus status() {
			SessionStatus status = loop.status();
			double fps = reportedFps;
			if (Double.isNaN(fps) || Double.isNaN(status.fps())) {
				return status;
			}
			return new SessionStatus(status.kind(), status.sourceWidth(), status.sourceHeight(), fps);
		}

		@Override
		public void setDisplaySize(int width, int height) {
			loop.setDisplaySize(width, height);
		}

		@Override
		public void close() {
			loop.close();
		}
	}
}
