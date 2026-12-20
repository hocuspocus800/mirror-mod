package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorConfig;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;
import dev.mirrormod.mirror.ui.panel.PanelModel.ListMode;
import dev.mirrormod.mirror.ui.panel.PanelModel.Row;
import dev.mirrormod.mirror.ui.panel.PanelModel.Status;
import dev.mirrormod.mirror.ui.panel.PanelModel.StatusKind;

class PanelModelMapperTest {
	private static final IntRect MIRROR = new IntRect(24, 24, 640, 360);

	private final PanelModelMapper mapper = new PanelModelMapper(Samples.TEXT);

	@Test
	void statusLinesAsInTheDesign() {
		assertEquals(new Status(StatusKind.LIVE, "Live", "1920 × 1080 · 30 fps"),
				mapper.status(MirrorStatus.live(1920, 1080, 29.6)));
		assertEquals(new Status(StatusKind.LIVE, "Live", "1920 × 1080 · 29 fps"),
				mapper.status(MirrorStatus.live(1920, 1080, 29.4)), "whole fps, rounded");
		assertEquals(new Status(StatusKind.LIVE, "Live", "1280 × 720"),
				mapper.status(MirrorStatus.live(1280, 720, Double.NaN)), "only the size before the first measurement");
		assertEquals(new Status(StatusKind.LIVE, "Live", ""), mapper.status(MirrorStatus.live(0, 0, Double.NaN)),
				"nothing while the size is unknown (a window listed while minimized)");
		assertEquals(new Status(StatusKind.PAUSED, "Paused", "window is minimized"),
				mapper.status(MirrorStatus.paused(MirrorStatus.PausedReason.MINIMIZED)));
		assertEquals(new Status(StatusKind.PAUSED, "Paused", "capture failed"),
				mapper.status(MirrorStatus.paused(MirrorStatus.PausedReason.CAPTURE_FAILED)));
		assertEquals(new Status(StatusKind.STOPPED, "Window closed", ""), mapper.status(MirrorStatus.stopped()));
		assertEquals(new Status(StatusKind.IDLE, "Not mirroring", ""), mapper.status(MirrorStatus.idle()));
		assertEquals(new Status(StatusKind.UNAVAILABLE, "Not available", ""), mapper.status(MirrorStatus.unavailable()));
		assertEquals(Samples.live(), mapper.status(MirrorStatus.live(1920, 1080, 30)), "the samples the painter tests use");
	}

	@Test
	void tileLetterIsTheAppNamesFirstLetterInUpperCase() {
		assertEquals("C", PanelModelMapper.tileLetter("Chrome"));
		assertEquals("V", PanelModelMapper.tileLetter("Visual Studio Code"));
		assertEquals("F", PanelModelMapper.tileLetter("file explorer"));
		assertEquals("7", PanelModelMapper.tileLetter("7-Zip"));
		assertEquals("D", PanelModelMapper.tileLetter("  [Discord]"), "skips what is not a letter or digit");
		assertEquals("É", PanelModelMapper.tileLetter("éditeur"));
		assertEquals("😀", PanelModelMapper.tileLetter("😀"), "a name without a letter: its first character");
		assertEquals("", PanelModelMapper.tileLetter(""));
	}

	@Test
	void listModes() {
		assertEquals(ListMode.ROWS, PanelModelMapper.listMode(MirrorState.ListMode.LOADING), "empty box while loading");
		assertEquals(ListMode.ROWS, PanelModelMapper.listMode(MirrorState.ListMode.ROWS));
		assertEquals(ListMode.NO_WINDOWS, PanelModelMapper.listMode(MirrorState.ListMode.NO_WINDOWS));
		assertEquals(ListMode.UNAVAILABLE, PanelModelMapper.listMode(MirrorState.ListMode.UNAVAILABLE));
	}

	@Test
	void rowsShowTheDisplayTitleAndTheAppName() {
		WindowInfo chrome = new WindowInfo("w", 1, 1, "Lofi beats to build to - Chrome", "Lofi beats to build to", "Chrome",
				1920, 1080);
		assertEquals(List.of(new Row("C", "Lofi beats to build to", "Chrome")), mapper.rows(List.of(chrome)));
	}

	@Test
	void theTestPatternRowTakesItsStringsFromTheLangFile() {
		WindowInfo pattern = CaptureSources.testPattern().listWindows().getFirst();
		assertEquals(List.of(new Row("M", "Test pattern", "Mirror")), mapper.rows(List.of(pattern)));
		UiText german = (key, args) -> key.equals(UiText.Keys.TEST_PATTERN_TITLE) ? "Testbild"
				: key.equals(UiText.Keys.TEST_PATTERN_APP) ? "Spiegel" : Samples.TEXT.get(key, args);
		assertEquals(List.of(new Row("S", "Testbild", "Spiegel")), new PanelModelMapper(german).rows(List.of(pattern)));
	}

	@Test
	void beforeTheFirstListingTheListBoxIsEmpty() {
		Source source = new Source(true, List.of());
		MirrorState state = new MirrorState(List.of(source), task -> { }, new MirrorConfig());
		state.refresh(); // never runs: the listing is still "loading"
		state.tick();
		PanelModel m = mapper.map(state, MIRROR);
		assertEquals(ListMode.ROWS, m.listMode());
		assertEquals(List.of(), m.rows());
		assertEquals(-1, m.selected());
		assertEquals(Samples.idle(), m.status());
	}

	@Test
	void settingsOpenAndNoWindowSelected() {
		List<Row> rows = Samples.SCREEN_ROWS;
		Source source = new Source(true, IntStream.range(0, rows.size())
				.mapToObj(i -> new WindowInfo("fake", i + 1, 1, rows.get(i).title() + " - " + rows.get(i).appName(),
						rows.get(i).title(), rows.get(i).appName(), 1920, 1080))
				.toList());
		MirrorState state = listed(source);

		PanelModel none = mapper.map(state, MIRROR);
		assertEquals(Samples.noWindowSelected(), none, "no window selected");

		state.select(state.windows().getFirst());
		state.tick();
		PanelModel chrome = mapper.map(state, MIRROR);
		assertEquals(Samples.settingsOpen().withHover(PanelTarget.NONE), chrome, "settings open (without the hover)");

		state.setOpacity(60);
		state.setEnabled(false);
		state.tick();
		PanelModel off = mapper.map(state, new IntRect(24, 24, 936, 527));
		assertEquals(false, off.mirrorEnabled());
		assertEquals(60, off.opacity());
		assertEquals(936, off.sizeWidth());
		assertEquals(527, off.sizeHeight());
		assertEquals(0, off.selected(), "the toggle keeps the selection");
		assertEquals(Samples.idle(), off.status(), "nothing is captured: Not mirroring");
	}

	@Test
	void messagesReplaceTheList() {
		PanelModel noWindows = mapper.map(listed(new Source(true, List.of())), MIRROR);
		assertEquals(Samples.noWindows(), noWindows, "no windows found (with the 640 × 360 size readout)");
		PanelModel unavailable = mapper.map(listed(new Source(false, List.of())), MIRROR);
		assertEquals(Samples.unavailableList(), unavailable, "not available on this system");
	}

	/** A state over {@code source} after its first listing, with the default settings. */
	private static MirrorState listed(Source source) {
		MirrorState state = new MirrorState(List.of(source), Runnable::run, new MirrorConfig());
		state.refresh();
		state.tick();
		return state;
	}

	/** Lists fixed windows; its sessions are live at 1920 × 1080, 30 fps. */
	private record Source(boolean available, List<WindowInfo> windows) implements CaptureSource {
		@Override
		public String id() {
			return "fake";
		}

		@Override
		public boolean isAvailable() {
			return available;
		}

		@Override
		public String describe() {
			return "fake";
		}

		@Override
		public List<WindowInfo> listWindows() {
			return windows;
		}

		@Override
		public CaptureSession open(WindowInfo window, CaptureSettings settings) {
			return new CaptureSession() {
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
					return new SessionStatus(SessionStatus.Kind.LIVE, 1920, 1080, 30);
				}

				@Override
				public void setDisplaySize(int width, int height) {
				}

				@Override
				public void close() {
				}
			};
		}
	}
}
