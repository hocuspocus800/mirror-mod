package dev.mirrormod.mirror.ui.panel;

import java.util.ArrayList;
import java.util.List;

import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;

/**
 * Builds the {@link PanelModel} the settings panel shows from the {@link MirrorState}: the toggle, the window list
 * (rows, message or the empty box while loading), the selected row, the status line with its strings, the opacity
 * and the mirror's size. What the pointer does (hover, pressed, scroll offset) and the resize accent are the
 * screen's: the model comes back with none of them, to be set with the {@code with...} methods.
 *
 * <p>Pure Java; strings come from {@link UiText}.
 */
public final class PanelModelMapper {
	private final UiText text;

	public PanelModelMapper(UiText text) {
		this.text = text;
	}

	/** The panel for {@code state} with the mirror drawn at {@code mirror} (its size is the Size readout). */
	public PanelModel map(MirrorState state, IntRect mirror) {
		MirrorState.ListMode mode = state.listMode();
		List<PanelModel.Row> rows = mode == MirrorState.ListMode.ROWS ? rows(state.windows()) : List.of();
		int selected = mode == MirrorState.ListMode.ROWS ? state.selectedIndex() : -1;
		return new PanelModel(state.isEnabled(), PanelTarget.NONE, PanelTarget.NONE, listMode(mode), rows, selected,
				0, status(state.status()), state.opacity(), mirror.width(), mirror.height(), false);
	}

	/** Loading shows the list box with no rows and no message (no "No windows found" flash before the first listing). */
	public static PanelModel.ListMode listMode(MirrorState.ListMode mode) {
		return switch (mode) {
			case LOADING, ROWS -> PanelModel.ListMode.ROWS;
			case NO_WINDOWS -> PanelModel.ListMode.NO_WINDOWS;
			case UNAVAILABLE -> PanelModel.ListMode.UNAVAILABLE;
		};
	}

	/**
	 * One row per window, in list order: the display title and the app name, with the tile letter from the app name.
	 * The test pattern's row takes its strings from {@link UiText} ("Test pattern", "Mirror").
	 */
	public List<PanelModel.Row> rows(List<WindowInfo> windows) {
		List<PanelModel.Row> rows = new ArrayList<>(windows.size());
		for (WindowInfo window : windows) {
			boolean pattern = CaptureSources.TEST_PATTERN_ID.equals(window.sourceId());
			String title = pattern ? text.get(UiText.Keys.TEST_PATTERN_TITLE) : window.displayTitle();
			String app = pattern ? text.get(UiText.Keys.TEST_PATTERN_APP) : window.appName();
			rows.add(new PanelModel.Row(tileLetter(app), title, app));
		}
		return rows;
	}

	/**
	 * The tile text: the app name's first letter or digit in upper case ("Visual Studio Code" gives "V", "7-Zip"
	 * gives "7"). A name without one gives its first character; an empty name an empty tile.
	 */
	public static String tileLetter(String appName) {
		if (appName == null || appName.isEmpty()) {
			return "";
		}
		int letter = appName.codePoints().filter(Character::isLetterOrDigit).findFirst()
				.orElse(appName.codePointAt(0));
		return Character.toString(Character.toUpperCase(letter));
	}

	/**
	 * The status line: "Live" with "W × H · N fps" (whole frames per second, rounded; only "W × H" until the rate is
	 * measured, nothing while the size is unknown), "Paused" with its reason, "Window closed", "Not mirroring" or
	 * "Not available".
	 */
	public PanelModel.Status status(MirrorStatus status) {
		return switch (status.kind()) {
			case LIVE -> new PanelModel.Status(PanelModel.StatusKind.LIVE, text.get(UiText.Keys.STATUS_LIVE),
					liveDetail(status));
			case PAUSED -> new PanelModel.Status(PanelModel.StatusKind.PAUSED, text.get(UiText.Keys.STATUS_PAUSED),
					text.get(status.pausedReason() == MirrorStatus.PausedReason.MINIMIZED
							? UiText.Keys.STATUS_PAUSED_MINIMIZED : UiText.Keys.STATUS_PAUSED_CAPTURE_FAILED));
			case STOPPED -> new PanelModel.Status(PanelModel.StatusKind.STOPPED, text.get(UiText.Keys.STATUS_STOPPED), "");
			case IDLE -> new PanelModel.Status(PanelModel.StatusKind.IDLE, text.get(UiText.Keys.STATUS_IDLE), "");
			case UNAVAILABLE -> new PanelModel.Status(PanelModel.StatusKind.UNAVAILABLE,
					text.get(UiText.Keys.STATUS_UNAVAILABLE), "");
		};
	}

	private String liveDetail(MirrorStatus status) {
		if (status.sourceWidth() <= 0 || status.sourceHeight() <= 0) {
			return "";
		}
		if (Double.isNaN(status.fps())) {
			return text.get(UiText.Keys.STATUS_LIVE_DETAIL_NO_RATE, status.sourceWidth(), status.sourceHeight());
		}
		return text.get(UiText.Keys.STATUS_LIVE_DETAIL, status.sourceWidth(), status.sourceHeight(),
				Math.round(status.fps()));
	}
}
