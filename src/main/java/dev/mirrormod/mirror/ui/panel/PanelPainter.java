package dev.mirrormod.mirror.ui.panel;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.util.List;

import dev.mirrormod.mirror.ui.panel.Ink.Align;
import dev.mirrormod.mirror.ui.panel.PanelModel.Row;
import dev.mirrormod.mirror.ui.panel.PanelModel.Status;
import dev.mirrormod.mirror.ui.raster.Icons;
import dev.mirrormod.mirror.ui.raster.Shadows;
import dev.mirrormod.mirror.ui.raster.TextShaper;
import dev.mirrormod.mirror.ui.raster.TextStyles;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.UiScale;

/**
 * Paints the settings panel for a {@link PanelModel} into a {@link UiCanvas}: inside borders with the fill under
 * them, Figma line boxes, letter spacing, upper-case labels, and every state of every control.
 *
 * <p>The canvas is {@link #newCanvas()} sized: the panel plus room for the {@code Mirror/Panel shadow} around it.
 * The panel's top-left corner sits at ({@link PanelLayout#textureOffsetX()}, {@link PanelLayout#textureOffsetY()})
 * in it, so blit the texture at {@code panelX - offsetX, panelY - offsetY}.
 *
 * <p>{@link #paint} redraws the whole texture. What never changes at one scale (the shadow, the panel box, the
 * title, labels, dividers, the list box and the footer) is rendered on the first paint, or ahead of it by
 * {@link #prepare()}, and copied after that; the slider thumb with its shadow is rendered once too. The strings come
 * from {@link UiText} when that happens, so make a new painter if the language changes.
 *
 * <p>One painter per UI scale; not thread-safe: one thread at a time (it may be prepared on one thread and handed
 * to another that paints with it). Pure Java, no Minecraft imports.
 */
public final class PanelPainter {
	private final PanelLayout layout;
	private final UiText text;
	private final float s;
	private final TextShaper shaper = new TextShaper();
	private int[] basePixels;
	private UiCanvas thumb;
	private int thumbMargin;

	public PanelPainter(PanelLayout layout, UiText text) {
		this.layout = layout;
		this.text = text;
		this.s = layout.scale();
	}

	public PanelLayout layout() {
		return layout;
	}

	/** A canvas of the panel texture's size: {@link PanelLayout#textureWidth()} x {@link PanelLayout#textureHeight()}. */
	public UiCanvas newCanvas() {
		return new UiCanvas(layout.textureWidth(), layout.textureHeight());
	}

	/**
	 * Renders now what the first {@link #paint} would render once (the shadow and the static parts, the slider
	 * thumb), so that paint costs no more than a repaint. Pure Java2D: call it on a worker thread before handing the
	 * painter to the thread that paints.
	 */
	public void prepare() {
		if (basePixels == null) {
			try (UiCanvas c = newCanvas()) {
				paintBase(c);
			}
		}
		thumbImage();
	}

	/** Repaints the whole texture: shadow, panel and every control in the state {@code model} describes. */
	public void paint(UiCanvas c, PanelModel model) {
		if (c.width() != layout.textureWidth() || c.height() != layout.textureHeight()) {
			throw new IllegalArgumentException("Canvas is " + c.width() + "x" + c.height() + ", the panel texture is "
					+ layout.textureWidth() + "x" + layout.textureHeight());
		}
		int ox = layout.textureOffsetX();
		int oy = layout.textureOffsetY();
		if (basePixels == null) {
			paintBase(c);
		} else {
			System.arraycopy(basePixels, 0, c.pixels(), 0, basePixels.length);
		}
		paintHeaderControls(c, model, ox, oy);
		paintWindowContent(c, model, ox, oy);
		paintOpacityControls(c, model, ox, oy);
		paintSizeControls(c, model, ox, oy);
	}

	/** The shadow, the panel box and the static parts on a cleared canvas, kept in {@link #basePixels}. */
	private void paintBase(UiCanvas c) {
		int ox = layout.textureOffsetX();
		int oy = layout.textureOffsetY();
		c.clear();
		Shape panel = UiCanvas.roundRect(ox, oy, layout.width(), layout.height(), Tokens.RADIUS_PANEL * s);
		Shadows.paint(c, panel, Tokens.EFFECT_PANEL_SHADOW, s);
		paintPanelBox(c, layout.panel().translate(ox, oy));
		paintStaticParts(c, ox, oy);
		basePixels = c.pixels().clone();
	}

	/** The panel box: {@code color/panel} under a 1 px {@code color/border/panel}, radius 12. */
	void paintPanelBox(UiCanvas c, Rect box) {
		c.fillRoundRectWithInsideStroke(box.x(), box.y(), box.w(), box.h(), Tokens.RADIUS_PANEL * s,
				Tokens.COLOR_PANEL, Tokens.COLOR_BORDER_PANEL, layout.hairline());
	}

	// ---- Parts; (ox, oy) is where panel-local (0, 0) lands in the canvas ----

	/** Everything that does not depend on the model: title, dividers, labels, the empty list box, the footer. */
	private void paintStaticParts(UiCanvas c, int ox, int oy) {
		Ink.fitted(c, shaper, TextStyles.TITLE, s, text.get(UiText.Keys.PANEL_TITLE), layout.title().translate(ox, oy),
				Align.LEFT, Tokens.COLOR_TEXT);
		fill(c, layout.headerDivider().translate(ox, oy), Tokens.COLOR_BORDER_DIVIDER);
		paintWindowFrame(c, ox, oy);
		paintLabel(c, layout.opacityLabelRow().translate(ox, oy), UiText.Keys.PANEL_OPACITY);
		paintLabel(c, layout.sizeLabelRow().translate(ox, oy), UiText.Keys.PANEL_SIZE);
		fill(c, layout.footerDivider().translate(ox, oy), Tokens.COLOR_BORDER_DIVIDER);
		Ink.fitted(c, shaper, TextStyles.HINT, s, text.get(UiText.Keys.PANEL_HINT), layout.hint().translate(ox, oy),
				Align.LEFT, Tokens.COLOR_MUTED);
		paintKeyCap(c, layout.keyCap().translate(ox, oy), text.get(UiText.Keys.PANEL_KEY_ESC));
		Ink.text(c, shaper, TextStyles.HINT, s, text.get(UiText.Keys.PANEL_CLOSE_HINT),
				layout.closeHint().translate(ox, oy), Align.LEFT, Tokens.COLOR_MUTED);
	}

	private void paintHeaderControls(UiCanvas c, PanelModel m, int ox, int oy) {
		paintToggle(c, layout.toggle().translate(ox, oy), m.mirrorEnabled());
		paintIconButton(c, layout.close().translate(ox, oy), Icons.CLOSE, 32, Tokens.RADIUS_CONTROL,
				m.hover().equals(PanelTarget.CLOSE));
	}

	/** The Window section whole: label, refresh, list box and its content, status line. */
	void paintWindowSection(UiCanvas c, PanelModel m, int ox, int oy) {
		paintWindowFrame(c, ox, oy);
		paintWindowContent(c, m, ox, oy);
	}

	/** The WINDOW label and the empty list box. */
	private void paintWindowFrame(UiCanvas c, int ox, int oy) {
		paintLabel(c, layout.windowLabelRow().translate(ox, oy), UiText.Keys.PANEL_WINDOW);
		Rect box = layout.listBox().translate(ox, oy);
		c.fillRoundRectWithInsideStroke(box.x(), box.y(), box.w(), box.h(), Tokens.RADIUS_CONTROL * s,
				Tokens.COLOR_SURFACE_LIST, Tokens.COLOR_BORDER_DIVIDER, layout.hairline());
	}

	/** Refresh, the rows or the message in the list box, the status line. */
	private void paintWindowContent(UiCanvas c, PanelModel m, int ox, int oy) {
		paintIconButton(c, layout.refresh().translate(ox, oy), Icons.REFRESH, 28, Tokens.RADIUS_ROW,
				m.hover().equals(PanelTarget.REFRESH));
		Rect box = layout.listBox().translate(ox, oy);
		switch (m.listMode()) {
			case ROWS -> paintRows(c, m, ox, oy);
			case NO_WINDOWS -> paintListMessage(c, box, UiText.Keys.LIST_EMPTY_TITLE, UiText.Keys.LIST_EMPTY_BODY);
			case UNAVAILABLE -> paintListMessage(c, box, UiText.Keys.LIST_UNAVAILABLE_TITLE,
					UiText.Keys.LIST_UNAVAILABLE_BODY);
		}
		paintStatusLine(c, layout.status().translate(ox, oy), m.status());
	}

	private void paintOpacityControls(UiCanvas c, PanelModel m, int ox, int oy) {
		Ink.text(c, shaper, TextStyles.MONO_VALUE, s, text.get(UiText.Keys.PANEL_OPACITY_VALUE, m.opacity()),
				layout.opacityValue().translate(ox, oy), Align.RIGHT, Tokens.COLOR_TEXT);
		// The Opacity section clips its content: the thumb's shadow stops at its right and bottom edges.
		Graphics2D g = c.graphics();
		Shape oldClip = g.getClip();
		Rect section = layout.opacitySection().translate(ox, oy);
		g.clipRect(section.x(), section.y(), section.w(), section.h());
		paintSlider(c, layout.slider().translate(ox, oy), m.opacity());
		g.setClip(oldClip);
	}

	private void paintSizeControls(UiCanvas c, PanelModel m, int ox, int oy) {
		Ink.text(c, shaper, TextStyles.MONO_VALUE, s, text.get(UiText.Keys.PANEL_SIZE_VALUE, m.sizeWidth(), m.sizeHeight()),
				layout.sizeValue().translate(ox, oy), Align.RIGHT, m.sizeAccent() ? Tokens.COLOR_ACCENT : Tokens.COLOR_TEXT);
		ButtonState state = m.pressed().equals(PanelTarget.RESET) ? ButtonState.PRESSED
				: m.hover().equals(PanelTarget.RESET) ? ButtonState.HOVER : ButtonState.DEFAULT;
		paintButton(c, layout.reset().translate(ox, oy), text.get(UiText.Keys.PANEL_RESET), state);
	}

	// ---- List ----

	private void paintRows(UiCanvas c, PanelModel m, int ox, int oy) {
		List<Row> rows = m.rows();
		Rect viewport = layout.listViewport().translate(ox, oy);
		int scroll = layout.clampScroll(m.scrollPx(), rows.size());
		Graphics2D g = c.graphics();
		Shape oldClip = g.getClip();
		g.clipRect(viewport.x(), viewport.y(), viewport.w(), viewport.h());
		for (int i = 0; i < rows.size(); i++) {
			Rect row = layout.row(i, scroll).translate(ox, oy);
			if (row.intersect(viewport).isEmpty()) {
				continue;
			}
			RowState state = i == m.selected() ? RowState.SELECTED
					: m.hover().isRow(i) ? RowState.HOVER : RowState.DEFAULT;
			paintRow(c, row, rows.get(i), state);
		}
		g.setClip(oldClip);
		Rect thumb = layout.scrollThumb(rows.size(), scroll);
		if (!thumb.isEmpty()) {
			fillRound(c, thumb.translate(ox, oy), Tokens.RADIUS_TRACK, Tokens.COLOR_SCROLLBAR);
		}
	}

	enum RowState {
		DEFAULT, HOVER, SELECTED
	}

	/** List row in one of its three states. Selected wins over hover. */
	void paintRow(UiCanvas c, Rect row, Row data, RowState state) {
		switch (state) {
			case HOVER -> fillRound(c, row, Tokens.RADIUS_ROW, Tokens.COLOR_SURFACE_ROW_HOVER);
			case SELECTED -> fillRound(c, row, Tokens.RADIUS_ROW, Tokens.COLOR_ACCENT_SOFT);
			case DEFAULT -> {
			}
		}
		fillRound(c, layout.rowTile(row), Tokens.RADIUS_ROW, Tokens.COLOR_SURFACE_TILE);
		Ink.text(c, shaper, TextStyles.TILE_LETTER, s, data.tileLetter(), layout.rowTileLetter(row), Align.CENTER,
				Tokens.COLOR_TEXT);
		boolean selected = state == RowState.SELECTED;
		Ink.fitted(c, shaper, TextStyles.BODY_MEDIUM, s, data.title(), layout.rowTitle(row, selected), Align.LEFT,
				Tokens.COLOR_TEXT);
		Ink.fitted(c, shaper, TextStyles.CAPTION, s, data.appName(), layout.rowApp(row, selected), Align.LEFT,
				Tokens.COLOR_MUTED);
		if (selected) {
			Rect check = layout.rowCheck(row);
			Icons.CHECK.draw(c, check.x(), check.y(), s, Tokens.COLOR_ACCENT);
		}
	}

	/**
	 * The message that replaces the list: the 28 px window icon, the title and the wrapped body (260 wide), a centred
	 * column with gaps 10 and 6. The column is centred in the box, rounded down to whole pixels (the design has it at
	 * half pixels for a one-line body).
	 */
	void paintListMessage(UiCanvas c, Rect box, String titleKey, String bodyKey) {
		List<String> lines = shaper.wrap(text.get(bodyKey), TextStyles.HINT.font(s), 260 * s);
		double designHeight = 28 + 10 + TextStyles.EMPTY_TITLE.lineHeight() + 6 + TextStyles.HINT.lineHeight() * lines.size();
		int top = box.y() + (int) Math.floor((box.h() - designHeight * s) / 2);
		double iconSize = Icons.WINDOW_28.size() * s;
		Icons.WINDOW_28.draw(c, box.x() + Math.round((box.w() - iconSize) / 2), top, s, Tokens.COLOR_MUTED);
		Rect titleBox = new Rect(box.x(), top + UiScale.px(38, s), box.w(), UiScale.px(18, s));
		Ink.text(c, shaper, TextStyles.EMPTY_TITLE, s, text.get(titleKey), titleBox, Align.CENTER, Tokens.COLOR_TEXT);
		for (int i = 0; i < lines.size(); i++) {
			Rect lineBox = new Rect(box.x(), top + UiScale.px(62 + 17 * i, s), box.w(), UiScale.px(17, s));
			Ink.text(c, shaper, TextStyles.HINT, s, lines.get(i), lineBox, Align.CENTER_LINE, Tokens.COLOR_MUTED);
		}
	}

	/** Status line: dot, label (colour by kind) and the right-aligned mono detail. */
	void paintStatusLine(UiCanvas c, Rect line, Status status) {
		int dotColor = switch (status.kind()) {
			case LIVE -> Tokens.COLOR_STATUS_LIVE;
			case PAUSED -> Tokens.COLOR_STATUS_PAUSED;
			case STOPPED -> Tokens.COLOR_STATUS_STOPPED;
			case IDLE, UNAVAILABLE -> Tokens.COLOR_STATUS_IDLE;
		};
		int labelColor = switch (status.kind()) {
			case LIVE, PAUSED, STOPPED -> Tokens.COLOR_TEXT;
			case IDLE, UNAVAILABLE -> Tokens.COLOR_MUTED;
		};
		fillRound(c, layout.statusDot(line), Tokens.RADIUS_DOT, dotColor);
		float detailWidth = Ink.text(c, shaper, TextStyles.MONO_DETAIL, s, status.detail(), layout.statusDetail(line),
				Align.RIGHT, Tokens.COLOR_MUTED);
		Rect label = layout.statusLabel(line);
		int gap = detailWidth > 0 ? UiScale.px(6, s) : 0;
		Rect labelBox = new Rect(label.x(), label.y(), Math.max(0, label.w() - (int) Math.ceil(detailWidth) - gap), label.h());
		Ink.fitted(c, shaper, TextStyles.STATUS, s, status.label(), labelBox, Align.LEFT, labelColor);
	}

	// ---- Controls ----

	/** Toggle: on is an accent track with the dark knob right, off a white 16% track with the light knob left. */
	void paintToggle(UiCanvas c, Rect track, boolean on) {
		fillRound(c, track, Tokens.RADIUS_TOGGLE, on ? Tokens.COLOR_ACCENT : Tokens.COLOR_TOGGLE_TRACK_OFF);
		fillRound(c, layout.toggleKnob(track, on), Tokens.RADIUS_KNOB,
				on ? Tokens.COLOR_TOGGLE_KNOB_ON : Tokens.COLOR_TOGGLE_KNOB_OFF);
	}

	/** Icon button: hover adds the white 8% fill and turns the icon from muted to the text colour. */
	void paintIconButton(UiCanvas c, Rect button, Icons.Icon icon, int designSize, int radius, boolean hover) {
		if (hover) {
			fillRound(c, button, radius, Tokens.COLOR_SURFACE_ICON_HOVER);
		}
		Rect box = layout.buttonIcon(button, designSize);
		icon.draw(c, box.x(), box.y(), s, hover ? Tokens.COLOR_TEXT : Tokens.COLOR_MUTED);
	}

	enum ButtonState {
		DEFAULT, HOVER, PRESSED
	}

	/** Button: radius 8, 1 px border white 12%, fill white 6 / 10 / 14%, centred Body medium label. */
	void paintButton(UiCanvas c, Rect button, String label, ButtonState state) {
		int fill = switch (state) {
			case DEFAULT -> Tokens.COLOR_SURFACE_BUTTON;
			case HOVER -> Tokens.COLOR_SURFACE_BUTTON_HOVER;
			case PRESSED -> Tokens.COLOR_SURFACE_BUTTON_PRESSED;
		};
		c.fillRoundRectWithInsideStroke(button.x(), button.y(), button.w(), button.h(), Tokens.RADIUS_CONTROL * s,
				fill, Tokens.COLOR_BORDER_BUTTON, layout.hairline());
		Ink.fitted(c, shaper, TextStyles.BODY_MEDIUM, s, label, layout.buttonLabel(button), Align.CENTER,
				Tokens.COLOR_TEXT);
	}

	/** Slider: track, accent fill from the left edge to the thumb centre, white thumb with its shadow. */
	void paintSlider(UiCanvas c, Rect slider, int value) {
		Rect track = layout.sliderTrack(slider);
		fillRound(c, track, Tokens.RADIUS_TRACK, Tokens.COLOR_SLIDER_TRACK);
		int center = layout.sliderThumbCenter(slider, value);
		fillRound(c, new Rect(track.x(), track.y(), center - track.x(), track.h()), Tokens.RADIUS_TRACK,
				Tokens.COLOR_ACCENT);
		Rect box = layout.sliderThumb(slider, value);
		UiCanvas t = thumbImage();
		c.graphics().drawImage(t.image(), box.x() - thumbMargin, box.y() - thumbMargin, null);
	}

	/** The thumb and its {@code Mirror/Thumb shadow}, rendered once per scale with {@link #thumbMargin} around it. */
	private UiCanvas thumbImage() {
		if (thumb == null) {
			int d = layout.sliderThumbSize();
			thumbMargin = 2;
			for (Tokens.DropShadow layer : Tokens.EFFECT_THUMB_SHADOW) {
				double offset = Math.max(Math.abs(layer.offsetX()), Math.abs(layer.offsetY())) * s;
				thumbMargin = Math.max(thumbMargin, (int) Math.ceil(Shadows.blurReach(layer, s) + offset) + 2);
			}
			thumb = new UiCanvas(d + 2 * thumbMargin, d + 2 * thumbMargin);
			Shape circle = UiCanvas.roundRect(thumbMargin, thumbMargin, d, d, d / 2.0);
			Shadows.paint(thumb, circle, Tokens.EFFECT_THUMB_SHADOW, s);
			thumb.fillRoundRect(thumbMargin, thumbMargin, d, d, d / 2.0, Tokens.COLOR_WHITE);
		}
		return thumb;
	}

	/** Key cap: border-only box, radius 4, Mono keycap text. */
	void paintKeyCap(UiCanvas c, Rect cap, String label) {
		c.fillRoundRectWithInsideStroke(cap.x(), cap.y(), cap.w(), cap.h(), Tokens.RADIUS_KEYCAP * s, 0,
				Tokens.COLOR_BORDER_KEYCAP, layout.hairline());
		Ink.text(c, shaper, TextStyles.MONO_KEYCAP, s, label, layout.keyCapText(cap), Align.LEFT, Tokens.COLOR_TEXT);
	}

	/** A section label (Mirror/Label, upper case, muted) in its label row. */
	private void paintLabel(UiCanvas c, Rect row, String key) {
		Ink.text(c, shaper, TextStyles.LABEL, s, text.get(key), row, Align.LEFT, Tokens.COLOR_MUTED);
	}

	private void fillRound(UiCanvas c, Rect r, int designRadius, int argb) {
		c.fillRoundRect(r.x(), r.y(), r.w(), r.h(), designRadius * s, argb);
	}

	private static void fill(UiCanvas c, Rect r, int argb) {
		c.fillRect(r.x(), r.y(), r.w(), r.h(), argb);
	}
}
