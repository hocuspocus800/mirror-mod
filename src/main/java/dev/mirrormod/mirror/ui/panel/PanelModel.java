package dev.mirrormod.mirror.ui.panel;

import java.util.List;

/**
 * Everything the settings panel shows, as an immutable value: the screen builds one per frame and repaints the
 * panel texture only when it is not {@code equals} to the last one painted. Texts that come from the game or the
 * capture layer (row titles, app names, status label and detail) arrive already formatted; the fixed UI strings
 * come from {@link UiText}.
 *
 * @param mirrorEnabled the header toggle (on: the mirror is shown and captured)
 * @param hover         what the pointer is over (close, refresh, rows and reset have hover states)
 * @param pressed       what is held down; only the reset button has a pressed look, shown while this is
 *                      {@link PanelTarget#RESET} whether or not the pointer is still over it
 * @param listMode      rows, or one of the two messages that replace the list
 * @param rows          the window list in display order; empty unless {@code listMode} is {@link ListMode#ROWS}
 * @param selected      index of the selected row, or -1
 * @param scrollPx      list scroll offset in framebuffer pixels, 0 at the top; clamp with
 *                      {@link PanelLayout#clampScroll}
 * @param status        the status line under the list
 * @param opacity       10..100 percent
 * @param sizeWidth     the mirror's size in physical pixels, for the Size readout
 * @param sizeHeight    see {@code sizeWidth}
 * @param sizeAccent    show the Size value in the accent colour (while a corner is being dragged)
 */
public record PanelModel(boolean mirrorEnabled, PanelTarget hover, PanelTarget pressed, ListMode listMode,
		List<Row> rows, int selected, int scrollPx, Status status, int opacity, int sizeWidth, int sizeHeight,
		boolean sizeAccent) {

	public static final int MIN_OPACITY = 10;
	public static final int MAX_OPACITY = 100;

	public enum ListMode {
		/** The rows (possibly none, which shows an empty list box). */
		ROWS,
		/** "No windows found": nothing to list. */
		NO_WINDOWS,
		/** "Not available on this system": window capture cannot work here and the test pattern is not listed. */
		UNAVAILABLE
	}

	/**
	 * One list row.
	 *
	 * @param tileLetter the tile text: the first letter of the app name
	 * @param title      the window title as shown (suffix already dropped), truncated with an ellipsis when drawn
	 * @param appName    the app name, truncated with an ellipsis when drawn
	 */
	public record Row(String tileLetter, String title, String appName) {
		public Row {
			requireNonNull(tileLetter, "tileLetter");
			requireNonNull(title, "title");
			requireNonNull(appName, "appName");
		}
	}

	public enum StatusKind {
		/** Green dot, label in {@code color/text}. */
		LIVE,
		/** Amber dot, label in {@code color/text}. */
		PAUSED,
		/** Red dot ("Window closed"), label in {@code color/text}. */
		STOPPED,
		/** Grey dot ("Not mirroring"), label in {@code color/muted}. */
		IDLE,
		/** Grey dot ("Not available"), label in {@code color/muted}. */
		UNAVAILABLE
	}

	/**
	 * The status line.
	 *
	 * @param kind   picks the dot and label colours
	 * @param label  e.g. "Live"
	 * @param detail e.g. "1920 × 1080 · 30 fps" or "window is minimized"; empty for none
	 */
	public record Status(StatusKind kind, String label, String detail) {
		public Status {
			requireNonNull(kind, "kind");
			requireNonNull(label, "label");
			requireNonNull(detail, "detail");
		}
	}

	public PanelModel {
		requireNonNull(hover, "hover");
		requireNonNull(pressed, "pressed");
		requireNonNull(listMode, "listMode");
		requireNonNull(rows, "rows");
		requireNonNull(status, "status");
		rows = List.copyOf(rows);
		if (listMode != ListMode.ROWS && !rows.isEmpty()) {
			throw new IllegalArgumentException(listMode + " shows a message, not rows");
		}
		if (selected < -1 || selected >= rows.size()) {
			throw new IllegalArgumentException("selected " + selected + " with " + rows.size() + " rows");
		}
		if (scrollPx < 0) {
			throw new IllegalArgumentException("scrollPx " + scrollPx);
		}
		if (opacity < MIN_OPACITY || opacity > MAX_OPACITY) {
			throw new IllegalArgumentException("opacity " + opacity);
		}
		if (sizeWidth < 0 || sizeHeight < 0) {
			throw new IllegalArgumentException("size " + sizeWidth + "x" + sizeHeight);
		}
	}

	private static void requireNonNull(Object o, String name) {
		if (o == null) {
			throw new IllegalArgumentException(name + " is null");
		}
	}

	public PanelModel withMirrorEnabled(boolean v) {
		return new PanelModel(v, hover, pressed, listMode, rows, selected, scrollPx, status, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withHover(PanelTarget v) {
		return new PanelModel(mirrorEnabled, v, pressed, listMode, rows, selected, scrollPx, status, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withPressed(PanelTarget v) {
		return new PanelModel(mirrorEnabled, hover, v, listMode, rows, selected, scrollPx, status, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	/** Replaces the list: a new mode, rows and selection. */
	public PanelModel withList(ListMode mode, List<Row> newRows, int newSelected) {
		return new PanelModel(mirrorEnabled, hover, pressed, mode, newRows, newSelected, scrollPx, status, opacity,
				sizeWidth, sizeHeight, sizeAccent);
	}

	public PanelModel withSelected(int v) {
		return new PanelModel(mirrorEnabled, hover, pressed, listMode, rows, v, scrollPx, status, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withScrollPx(int v) {
		return new PanelModel(mirrorEnabled, hover, pressed, listMode, rows, selected, v, status, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withStatus(Status v) {
		return new PanelModel(mirrorEnabled, hover, pressed, listMode, rows, selected, scrollPx, v, opacity, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withOpacity(int v) {
		return new PanelModel(mirrorEnabled, hover, pressed, listMode, rows, selected, scrollPx, status, v, sizeWidth,
				sizeHeight, sizeAccent);
	}

	public PanelModel withSize(int width, int height, boolean accent) {
		return new PanelModel(mirrorEnabled, hover, pressed, listMode, rows, selected, scrollPx, status, opacity, width,
				height, accent);
	}
}
