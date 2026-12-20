package dev.mirrormod.mirror.ui.panel;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.raster.Shadows;
import dev.mirrormod.mirror.ui.raster.Tokens;

/**
 * Geometry of the settings panel at UI scale {@code s}, in panel-local framebuffer pixels (origin at the panel's
 * outer top-left corner, the 1 px border included), plus hit testing, scrolling and the slider math.
 *
 * <p>Every rectangle is a design rectangle (design pixels at UI scale 1) with each edge scaled by {@code s} and
 * rounded separately ({@link Rect#design}), so at {@code s = 1} they are exactly the design values, neighbouring boxes
 * share edges at any scale, and hairlines ({@link #hairline()}) stay whole pixels. List rows use one whole-pixel pitch
 * ({@code round(44 * s)}) so every row looks the same.
 *
 * <p>Where the panel goes on screen (its default spot and dragging by the header) is decided by
 * {@link dev.mirrormod.mirror.core.MirrorGeometry#panelDefault} and
 * {@link dev.mirrormod.mirror.core.MirrorGeometry#movePanel}.
 *
 * <p>Pure Java, immutable, cheap to build: make a new one when {@code s} changes.
 */
public final class PanelLayout {
	public static final int DESIGN_WIDTH = UiScale.PANEL_WIDTH;
	public static final int DESIGN_HEIGHT = UiScale.PANEL_HEIGHT;
	/** The list box always has room for this many rows. */
	public static final int VISIBLE_ROWS = 5;

	// Design values, in design pixels at UI scale 1.
	private static final int ROW_X = 22, ROW_Y0 = 107, ROW_W = 309, ROW_PITCH = 44;
	private static final int TRACK_TOP = 108, TRACK_BOTTOM = 326, THUMB_X = 336, THUMB_W = 3, THUMB_MIN = 16;
	private static final int SLIDER_THUMB = 16;

	private final float s;
	private final int width, height, hairline;

	private final Rect header, title, toggle, close, headerDivider;
	private final Rect windowLabelRow, refresh, listBox, listViewport, status;
	private final Rect opacityLabelRow, opacityValue, slider, opacitySection, sizeLabelRow, sizeValue, reset;
	private final Rect footerDivider, footer, hint, keyCap, closeHint;

	private final int rowX, rowW, rowTop0, rowPitch;
	private final int trackTop, trackLength, thumbX, thumbW, thumbMin;
	private final int sliderThumb;

	public PanelLayout(float s) {
		if (!(s > 0f)) {
			throw new IllegalArgumentException("UI scale must be positive: " + s);
		}
		this.s = s;
		width = UiScale.px(DESIGN_WIDTH, s);
		height = UiScale.px(DESIGN_HEIGHT, s);
		hairline = UiScale.stroke(1, s);

		header = d(1, 1, 358, 56);
		title = d(17, 19, 238, 20);
		toggle = d(267, 19, 36, 20);
		close = d(315, 13, 32, 32);
		headerDivider = new Rect(UiScale.px(1, s), UiScale.px(57, s), UiScale.px(359, s) - UiScale.px(1, s), hairline);

		windowLabelRow = d(17, 74, 326, 20);
		refresh = d(315, 70, 28, 28);
		listBox = d(17, 102, 326, 230);

		status = d(17, 340, 326, 16);

		opacityLabelRow = d(17, 376, 326, 20);
		opacityValue = d(314, 378, 29, 16);
		slider = d(17, 406, 326, 20);
		opacitySection = d(17, 376, 326, 50);

		sizeLabelRow = d(17, 446, 326, 20);
		sizeValue = d(278, 448, 65, 16);
		reset = d(17, 476, 326, 36);

		footerDivider = new Rect(UiScale.px(1, s), UiScale.px(528, s), UiScale.px(359, s) - UiScale.px(1, s), hairline);
		footer = d(1, 529, 358, 45);
		hint = d(17, 543, 244, 17);
		keyCap = d(273, 541, 32, 21);
		closeHint = d(311, 543, 32, 17);

		rowX = UiScale.px(ROW_X, s);
		rowW = UiScale.px(ROW_X + ROW_W, s) - rowX;
		rowTop0 = UiScale.px(ROW_Y0, s);
		rowPitch = Math.max(1, UiScale.px(ROW_PITCH, s));
		int rowsBottom = Math.min(rowTop0 + VISIBLE_ROWS * rowPitch, listBox.bottom() - hairline);
		listViewport = new Rect(listBox.x() + hairline, rowTop0, listBox.w() - 2 * hairline, rowsBottom - rowTop0);

		trackTop = UiScale.px(TRACK_TOP, s);
		trackLength = UiScale.px(TRACK_BOTTOM, s) - trackTop;
		thumbX = UiScale.px(THUMB_X, s);
		thumbW = Math.max(1, UiScale.px(THUMB_X + THUMB_W, s) - thumbX);
		thumbMin = UiScale.px(THUMB_MIN, s);

		sliderThumb = UiScale.px(SLIDER_THUMB, s);
	}

	private Rect d(double x, double y, double w, double h) {
		return Rect.design(x, y, w, h, s);
	}

	public float scale() {
		return s;
	}

	/** Panel width in framebuffer pixels ({@code round(360 * s)}). */
	public int width() {
		return width;
	}

	/** Panel height in framebuffer pixels ({@code round(575 * s)}). */
	public int height() {
		return height;
	}

	/** Border and divider width: {@code max(1, round(s))}. */
	public int hairline() {
		return hairline;
	}

	public Rect panel() {
		return new Rect(0, 0, width, height);
	}

	// ---- Texture with the panel shadow ----

	/** How far the {@code Mirror/Panel shadow} reaches past the shadow shape: 3 sigma, so its cut-off is invisible. */
	private int shadowReach() {
		return (int) Math.ceil(Shadows.blurReach(Tokens.EFFECT_PANEL_SHADOW.getFirst(), s));
	}

	private int shadowDy() {
		return UiScale.px(Tokens.EFFECT_PANEL_SHADOW.getFirst().offsetY(), s);
	}

	/** Where the panel's top-left corner is inside the panel texture ({@code PanelPainter} paints the shadow around it). */
	public int textureOffsetX() {
		return shadowReach();
	}

	/** See {@link #textureOffsetX()}. */
	public int textureOffsetY() {
		return Math.max(0, shadowReach() - shadowDy());
	}

	public int textureWidth() {
		return width + 2 * shadowReach();
	}

	public int textureHeight() {
		return textureOffsetY() + height + shadowReach() + shadowDy();
	}

	// ---- Elements (panel-local) ----

	/** Header: 358 x 56 inside the border. */
	public Rect header() {
		return header;
	}

	/** Title "Mirror" line box. */
	public Rect title() {
		return title;
	}

	/** Show-mirror toggle track, also its hit box. */
	public Rect toggle() {
		return toggle;
	}

	/** Close icon button, 32 x 32, also its hit box. */
	public Rect close() {
		return close;
	}

	public Rect headerDivider() {
		return headerDivider;
	}

	/** "WINDOW" label row; the label's line box is the row. */
	public Rect windowLabelRow() {
		return windowLabelRow;
	}

	/** Refresh icon button, 28 x 28, also its hit box. */
	public Rect refresh() {
		return refresh;
	}

	/** Window list box, border included. */
	public Rect listBox() {
		return listBox;
	}

	/**
	 * Where rows are drawn and hit-tested: the list box inside its border horizontally, and exactly the five rows'
	 * height (y 107..327 at s = 1), so the list shows five whole rows and nothing of the next one in its 4 px
	 * padding.
	 */
	public Rect listViewport() {
		return listViewport;
	}

	/** Status line. */
	public Rect status() {
		return status;
	}

	/** "OPACITY" label row. */
	public Rect opacityLabelRow() {
		return opacityLabelRow;
	}

	/** Opacity value line box; the text is right-aligned to its right edge. */
	public Rect opacityValue() {
		return opacityValue;
	}

	/** Opacity slider: also its 326 x 20 hit area. */
	public Rect slider() {
		return slider;
	}

	/** The Opacity section (label row, value and slider), which clips its content. */
	public Rect opacitySection() {
		return opacitySection;
	}

	/** "SIZE" label row. */
	public Rect sizeLabelRow() {
		return sizeLabelRow;
	}

	/** Size value line box; the text is right-aligned to its right edge. */
	public Rect sizeValue() {
		return sizeValue;
	}

	/** Reset button, also its hit box. */
	public Rect reset() {
		return reset;
	}

	public Rect footerDivider() {
		return footerDivider;
	}

	/** Footer. */
	public Rect footer() {
		return footer;
	}

	/** Footer hint line box. */
	public Rect hint() {
		return hint;
	}

	/** Esc key cap; its size hugs "Esc" in {@code Mirror/Mono keycap}. */
	public Rect keyCap() {
		return keyCap;
	}

	/** "Close" line box. */
	public Rect closeHint() {
		return closeHint;
	}

	// ---- Inside a control, relative to the control's own rectangle (so it looks the same wherever it is) ----

	/** Toggle knob: 16 x 16, 2 in from the track's right end (on) or left end (off). */
	public Rect toggleKnob(Rect toggle, boolean on) {
		return d(on ? 18 : 2, 2, 16, 16).translate(toggle.x(), toggle.y());
	}

	/** The 16 x 16 icon centred in an icon button that is {@code designSize} (32 for close, 28 for refresh) square. */
	public Rect buttonIcon(Rect button, int designSize) {
		double inset = (designSize - 16) / 2.0;
		return d(inset, inset, 16, 16).translate(button.x(), button.y());
	}

	/** Status dot: 6 x 6 at (0, 5). */
	public Rect statusDot(Rect line) {
		return d(0, 5, 6, 6).translate(line.x(), line.y());
	}

	/** Status label line box (16 high) from x = 12; it takes the width the detail leaves. */
	public Rect statusLabel(Rect line) {
		int x = UiScale.px(12, s);
		return new Rect(line.x() + x, line.y(), line.w() - x, line.h());
	}

	/** Status detail line box (14 high, y 1..15); the text is right-aligned to its right edge. */
	public Rect statusDetail(Rect line) {
		return new Rect(line.x(), line.y() + UiScale.px(1, s), line.w(), UiScale.px(15, s) - UiScale.px(1, s));
	}

	/** Slider track: the slider's full width, 4 high at y 8..12. */
	public Rect sliderTrack(Rect slider) {
		int y0 = UiScale.px(8, s);
		return new Rect(slider.x(), slider.y() + y0, slider.w(), UiScale.px(12, s) - y0);
	}

	/** Button label line box (16 high at y 10); the text is centred in it. */
	public Rect buttonLabel(Rect button) {
		int y0 = UiScale.px(10, s);
		return new Rect(button.x(), button.y() + y0, button.w(), UiScale.px(26, s) - y0);
	}

	/** Key cap text line box (17 high) at (6, 2): the 1 px border plus padding 1 5. */
	public Rect keyCapText(Rect keyCap) {
		return d(6, 2, 20, 17).translate(keyCap.x(), keyCap.y());
	}

	// ---- List rows and scrolling ----

	/** Row pitch and height: {@code round(44 * s)}; one wheel notch scrolls this far. */
	public int rowPitch() {
		return rowPitch;
	}

	/**
	 * Row {@code i} at scroll offset {@code scrollPx}, unclipped (it may lie partly or wholly outside
	 * {@link #listViewport()}).
	 */
	public Rect row(int i, int scrollPx) {
		return new Rect(rowX, rowTop0 + i * rowPitch - scrollPx, rowW, rowPitch);
	}

	/** Tile of a row. */
	public Rect rowTile(Rect row) {
		return d(10, 8, 28, 28).translate(row.x(), row.y());
	}

	/** Tile letter line box (16 high, centred in the tile). */
	public Rect rowTileLetter(Rect row) {
		return d(10, 14, 28, 16).translate(row.x(), row.y());
	}

	/** Row title line box: 251 wide, or 217 in a selected row to leave room for the check. */
	public Rect rowTitle(Rect row, boolean selected) {
		return d(48, 7, selected ? 217 : 251, 16).translate(row.x(), row.y());
	}

	/** Row app name line box: widths as {@link #rowTitle}. */
	public Rect rowApp(Rect row, boolean selected) {
		return d(48, 23, selected ? 217 : 251, 14).translate(row.x(), row.y());
	}

	/** Check icon box of a selected row. */
	public Rect rowCheck(Rect row) {
		return d(275, 14, 16, 16).translate(row.x(), row.y());
	}

	/** Largest scroll offset: the last row then sits where row 5 sits unscrolled. 0 with 5 rows or fewer. */
	public int maxScroll(int rowCount) {
		return Math.max(0, rowCount - VISIBLE_ROWS) * rowPitch;
	}

	public int clampScroll(int scrollPx, int rowCount) {
		return Math.clamp(scrollPx, 0, maxScroll(rowCount));
	}

	/**
	 * The scroll offset after a wheel movement of {@code wheelDelta} notches (Minecraft's {@code scrollY}: positive
	 * when the wheel turns away from the user, which shows earlier rows). One notch is one row.
	 */
	public int scrollBy(int scrollPx, double wheelDelta, int rowCount) {
		long next = Math.round(scrollPx - wheelDelta * rowPitch);
		return (int) Math.clamp(next, 0, maxScroll(rowCount));
	}

	/** Whether the list shows a scrollbar: only with more rows than fit. */
	public boolean hasScrollbar(int rowCount) {
		return rowCount > VISIBLE_ROWS;
	}

	/**
	 * The scrollbar thumb: x 336..339, on a track from y 108 to 326 (218 long), length
	 * {@code max(16, round(218 * 5 / rows))}, positioned in proportion to the scroll offset. Empty without a scrollbar.
	 */
	public Rect scrollThumb(int rowCount, int scrollPx) {
		if (!hasScrollbar(rowCount)) {
			return Rect.EMPTY;
		}
		int length = Math.max(thumbMin, (int) Math.round(trackLength * (double) VISIBLE_ROWS / rowCount));
		int max = maxScroll(rowCount);
		int offset = (int) Math.round((trackLength - length) * (double) clampScroll(scrollPx, rowCount) / max);
		return new Rect(thumbX, trackTop + offset, thumbW, length);
	}

	/** The visible row under a point, or -1: inside the list viewport, on a row, respecting the scroll offset. */
	public int rowAt(double x, double y, int rowCount, int scrollPx) {
		if (!listViewport.contains(x, y) || x < rowX || x >= rowX + rowW) {
			return -1;
		}
		int i = (int) Math.floor((y - rowTop0 + scrollPx) / rowPitch);
		return i >= 0 && i < rowCount ? i : -1;
	}

	// ---- Slider ----

	/** Slider thumb diameter, {@code round(16 * s)}. */
	public int sliderThumbSize() {
		return sliderThumb;
	}

	/**
	 * Thumb centre x for an opacity value: {@code 8 + f * (w - 16)} from the slider's left edge with
	 * {@code f = (v - 10) / 90}, scaled, snapped to a whole pixel.
	 */
	public int sliderThumbCenter(Rect slider, int value) {
		double f = (Math.clamp(value, PanelModel.MIN_OPACITY, PanelModel.MAX_OPACITY) - PanelModel.MIN_OPACITY)
				/ (double) (PanelModel.MAX_OPACITY - PanelModel.MIN_OPACITY);
		return (int) Math.round(slider.x() + sliderThumb / 2.0 + f * (slider.w() - sliderThumb));
	}

	/** The thumb's box: {@link #sliderThumbSize()} square, centred on the track. */
	public Rect sliderThumb(Rect slider, int value) {
		int x = sliderThumbCenter(slider, value) - sliderThumb / 2;
		int y = slider.y() + (slider.h() - sliderThumb) / 2;
		return new Rect(x, y, sliderThumb, sliderThumb);
	}

	/** The opacity value for a pointer at panel-local {@code x}: the thumb formula inverted, rounded, clamped to 10..100. */
	public int sliderValueAt(double x) {
		double f = (x - slider.x() - sliderThumb / 2.0) / (slider.w() - sliderThumb);
		long v = Math.round(PanelModel.MIN_OPACITY + f * (PanelModel.MAX_OPACITY - PanelModel.MIN_OPACITY));
		return (int) Math.clamp(v, PanelModel.MIN_OPACITY, PanelModel.MAX_OPACITY);
	}

	// ---- Hit testing ----

	/** What the panel-local point hits, for the list state in {@code model}. */
	public PanelTarget hit(double x, double y, PanelModel model) {
		int rowCount = model.listMode() == PanelModel.ListMode.ROWS ? model.rows().size() : 0;
		return hit(x, y, rowCount, model.scrollPx());
	}

	/**
	 * What the panel-local point hits. Anything inside the panel's bounding box that is not a control is
	 * {@link PanelTarget#PANEL}: the panel absorbs every click on it. {@code rowCount} is 0 while the list shows a
	 * message.
	 */
	public PanelTarget hit(double x, double y, int rowCount, int scrollPx) {
		if (!panel().contains(x, y)) {
			return PanelTarget.NONE;
		}
		if (close.contains(x, y)) {
			return PanelTarget.CLOSE;
		}
		if (toggle.contains(x, y)) {
			return PanelTarget.TOGGLE;
		}
		if (header.contains(x, y)) {
			return PanelTarget.HEADER_DRAG;
		}
		if (refresh.contains(x, y)) {
			return PanelTarget.REFRESH;
		}
		int row = rowAt(x, y, rowCount, scrollPx);
		if (row >= 0) {
			return PanelTarget.row(row);
		}
		if (slider.contains(x, y)) {
			return PanelTarget.SLIDER;
		}
		if (reset.contains(x, y)) {
			return PanelTarget.RESET;
		}
		return PanelTarget.PANEL;
	}
}
