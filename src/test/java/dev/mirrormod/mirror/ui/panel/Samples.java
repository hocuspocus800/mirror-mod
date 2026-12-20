package dev.mirrormod.mirror.ui.panel;

import java.util.List;

import dev.mirrormod.mirror.ui.panel.PanelModel.ListMode;
import dev.mirrormod.mirror.ui.panel.PanelModel.Row;
import dev.mirrormod.mirror.ui.panel.PanelModel.Status;
import dev.mirrormod.mirror.ui.panel.PanelModel.StatusKind;

/** Sample window rows and panel states as panel models, for tests and {@link PaintBenchmark}. */
final class Samples {
	private Samples() {
	}

	static final UiText TEXT = LangFileText.load();

	static final Row CHROME = new Row("C", "Lofi beats to build to", "Chrome");
	static final Row DISCORD = new Row("D", "#general | Builders Guild", "Discord");
	static final Row SPOTIFY = new Row("S", "Daily Mix 2", "Spotify");
	static final Row VS_CODE = new Row("V", "MirrorMod.java, mirror", "Visual Studio Code");
	static final Row EXPLORER = new Row("F", "Downloads", "File Explorer");

	/**
	 * Five rows in view plus two more below them, out of view, so the list scrolls: the thumb is round(218 * 5 / n)
	 * long, and seven rows give 156, the closest to the design's 150 (eight would give 136).
	 */
	static final List<Row> SCREEN_ROWS = List.of(CHROME, DISCORD, SPOTIFY, VS_CODE, EXPLORER,
			new Row("M", TEXT.get(UiText.Keys.TEST_PATTERN_TITLE), TEXT.get(UiText.Keys.TEST_PATTERN_APP)),
			new Row("N", "Untitled - Notepad", "Notepad"));

	static Status live() {
		return new Status(StatusKind.LIVE, TEXT.get(UiText.Keys.STATUS_LIVE), TEXT.get(UiText.Keys.STATUS_LIVE_DETAIL, 1920, 1080, 30));
	}

	static Status paused() {
		return new Status(StatusKind.PAUSED, TEXT.get(UiText.Keys.STATUS_PAUSED), TEXT.get(UiText.Keys.STATUS_PAUSED_MINIMIZED));
	}

	static Status stopped() {
		return new Status(StatusKind.STOPPED, TEXT.get(UiText.Keys.STATUS_STOPPED), "");
	}

	static Status idle() {
		return new Status(StatusKind.IDLE, TEXT.get(UiText.Keys.STATUS_IDLE), "");
	}

	static Status unavailable() {
		return new Status(StatusKind.UNAVAILABLE, TEXT.get(UiText.Keys.STATUS_UNAVAILABLE), "");
	}

	/** Settings open: row 1 selected, row 4 hovered, Live, 100%, 640 x 360. */
	static PanelModel settingsOpen() {
		return new PanelModel(true, PanelTarget.row(3), PanelTarget.NONE, ListMode.ROWS, SCREEN_ROWS, 0, 0, live(),
				100, 640, 360, false);
	}

	/** Resizing: row 1 selected, no hover, size 936 x 527 in the accent colour. */
	static PanelModel resizing() {
		return settingsOpen().withHover(PanelTarget.NONE).withSize(936, 527, true);
	}

	/** No window selected: nothing selected or hovered, Not mirroring. */
	static PanelModel noWindowSelected() {
		return settingsOpen().withHover(PanelTarget.NONE).withSelected(-1).withStatus(idle());
	}

	/** No windows found: a message instead of the rows. */
	static PanelModel noWindows() {
		return noWindowSelected().withList(ListMode.NO_WINDOWS, List.of(), -1);
	}

	/** Not available on this system: a message instead of the rows, status Not available. */
	static PanelModel unavailableList() {
		return noWindowSelected().withList(ListMode.UNAVAILABLE, List.of(), -1).withStatus(unavailable());
	}

	/** Paused: Chrome (selected) and Discord. */
	static PanelModel pausedList() {
		return noWindowSelected().withList(ListMode.ROWS, List.of(CHROME, DISCORD), 0).withStatus(paused());
	}

	/** Window closed: Discord and Spotify, nothing selected. */
	static PanelModel closedList() {
		return noWindowSelected().withList(ListMode.ROWS, List.of(DISCORD, SPOTIFY), -1).withStatus(stopped());
	}
}
