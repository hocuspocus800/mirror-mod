package dev.mirrormod.mirror.ui.panel;

/**
 * A part of the settings panel: what a point hits ({@link PanelLayout#hit}) and what is hovered or pressed in a
 * {@link PanelModel}. {@code row} is the list row index for {@link Kind#ROW} and -1 otherwise.
 */
public record PanelTarget(Kind kind, int row) {
	public enum Kind {
		/** Outside the panel. */
		NONE,
		/** Inside the panel but on nothing interactive: the panel still takes the click. */
		PANEL,
		/** The header, minus the toggle and the close button: drags the panel. */
		HEADER_DRAG,
		TOGGLE,
		CLOSE,
		REFRESH,
		/** A visible list row. */
		ROW,
		/** The opacity slider's 326 x 20 hit area. */
		SLIDER,
		/** The "Reset position and size" button. */
		RESET
	}

	public static final PanelTarget NONE = new PanelTarget(Kind.NONE, -1);
	public static final PanelTarget PANEL = new PanelTarget(Kind.PANEL, -1);
	public static final PanelTarget HEADER_DRAG = new PanelTarget(Kind.HEADER_DRAG, -1);
	public static final PanelTarget TOGGLE = new PanelTarget(Kind.TOGGLE, -1);
	public static final PanelTarget CLOSE = new PanelTarget(Kind.CLOSE, -1);
	public static final PanelTarget REFRESH = new PanelTarget(Kind.REFRESH, -1);
	public static final PanelTarget SLIDER = new PanelTarget(Kind.SLIDER, -1);
	public static final PanelTarget RESET = new PanelTarget(Kind.RESET, -1);

	public PanelTarget {
		if (kind == null) {
			throw new IllegalArgumentException("kind is null");
		}
		if ((kind == Kind.ROW) != (row >= 0) || row < -1) {
			throw new IllegalArgumentException("row " + row + " does not fit kind " + kind);
		}
	}

	public static PanelTarget row(int index) {
		return new PanelTarget(Kind.ROW, index);
	}

	/** Whether this is row {@code index}. */
	public boolean isRow(int index) {
		return kind == Kind.ROW && row == index;
	}
}
