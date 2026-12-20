package dev.mirrormod.mirror.ui.panel;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.Ink.Align;
import dev.mirrormod.mirror.ui.raster.Icons;
import dev.mirrormod.mirror.ui.raster.TextShaper;
import dev.mirrormod.mirror.ui.raster.TextStyles;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * The mirror empty state: what the frame shows in the settings screen when there is no picture (no window
 * picked yet, or the mirrored window closed). A column centred in the frame: the 32 px window icon, gap 12, the
 * title ({@code Mirror/Title}), gap 8, the body ({@code Mirror/Body}, {@code color/empty-state/body}), each line
 * centred, no wrapping.
 *
 * <p>The 82% {@code color/empty-state/fill} behind it is a plain rectangle over the whole frame that the screen
 * fills itself; this painter makes only the column, as a small transparent image and where it goes.
 *
 * <p>When the frame is too small the body line is dropped first, then the title: a version is used only if the
 * column plus a 12 margin on every side fits the frame. The icon always stays (clipped to the frame if even it does
 * not fit).
 *
 * <p>Pure Java; not thread-safe.
 */
public final class EmptyStatePainter {
	public enum Kind {
		/** "No window selected" / "Pick a window from the list to start mirroring." */
		NO_SELECTION(UiText.Keys.FRAME_NO_SELECTION_TITLE, UiText.Keys.FRAME_NO_SELECTION_BODY),
		/** "Window closed" / "Pick another window from the list." */
		WINDOW_CLOSED(UiText.Keys.FRAME_CLOSED_TITLE, UiText.Keys.FRAME_CLOSED_BODY);

		final String titleKey;
		final String bodyKey;

		Kind(String titleKey, String bodyKey) {
			this.titleKey = titleKey;
			this.bodyKey = bodyKey;
		}
	}

	/** Which lines a column shows. */
	public enum Lines {
		ICON_TITLE_BODY, ICON_TITLE, ICON
	}

	/**
	 * The painted column: {@code image} goes at ({@code x}, {@code y}) relative to the frame's top-left corner and
	 * lies inside the frame.
	 */
	public record Column(UiCanvas image, int x, int y, Lines lines) {
	}

	private static final int ICON = 32, GAP_ICON = 12, GAP_TITLE = 8, MARGIN = 12;
	/** Room around the text and icon boxes for anti-aliasing and glyph overhang. */
	private static final int PAD = 2;

	private final float s;
	private final UiText text;
	private final TextShaper shaper = new TextShaper();

	public EmptyStatePainter(float s, UiText text) {
		this.s = s;
		this.text = text;
	}

	/** Which lines fit a frame of {@code frameW x frameH} framebuffer pixels. */
	public Lines linesFor(Kind kind, int frameW, int frameH) {
		float title = shaper.width(text.get(kind.titleKey), TextStyles.TITLE.font(s));
		float body = shaper.width(text.get(kind.bodyKey), TextStyles.BODY.font(s));
		if (fits(Math.max(title, body), columnHeight(Lines.ICON_TITLE_BODY), frameW, frameH)) {
			return Lines.ICON_TITLE_BODY;
		}
		if (fits(title, columnHeight(Lines.ICON_TITLE), frameW, frameH)) {
			return Lines.ICON_TITLE;
		}
		return Lines.ICON;
	}

	private boolean fits(float textWidth, float height, int frameW, int frameH) {
		float w = Math.max(ICON * s, textWidth);
		return w + 2 * MARGIN * s <= frameW && height + 2 * MARGIN * s <= frameH;
	}

	/** Column height in pixels (not rounded): 32, 32 + 12 + 20, or 32 + 12 + 20 + 8 + 18. */
	private float columnHeight(Lines lines) {
		float h = ICON;
		if (lines != Lines.ICON) {
			h += GAP_ICON + TextStyles.TITLE.lineHeight();
		}
		if (lines == Lines.ICON_TITLE_BODY) {
			h += GAP_TITLE + TextStyles.BODY.lineHeight();
		}
		return h * s;
	}

	/** Paints the column for a frame of {@code frameW x frameH}. */
	public Column paint(Kind kind, int frameW, int frameH) {
		Lines lines = linesFor(kind, frameW, frameH);
		String title = text.get(kind.titleKey);
		String body = text.get(kind.bodyKey);
		float titleW = lines == Lines.ICON ? 0 : shaper.width(title, TextStyles.TITLE.font(s));
		float bodyW = lines == Lines.ICON_TITLE_BODY ? shaper.width(body, TextStyles.BODY.font(s)) : 0;
		float colW = Math.max(ICON * s, Math.max(titleW, bodyW));

		// Frame-relative boxes: the column is centred, its top rounded down like the panel's centring.
		int top = (int) Math.floor((frameH - columnHeight(lines)) / 2);
		double iconX = Math.round((frameW - ICON * s) / 2);
		int titleTop = top + UiScale.px(ICON + GAP_ICON, s);
		int bodyTop = top + UiScale.px(ICON + GAP_ICON + TextStyles.TITLE.lineHeight() + GAP_TITLE, s);

		int x0 = (int) Math.floor((frameW - colW) / 2) - PAD;
		int x1 = (int) Math.ceil((frameW + colW) / 2) + PAD;
		int y1 = top + (int) Math.ceil(columnHeight(lines)) + PAD;
		Rect bounds = new Rect(x0, top - PAD, x1 - x0, y1 - (top - PAD)).intersect(new Rect(0, 0, frameW, frameH));
		if (bounds.isEmpty()) {
			bounds = new Rect(0, 0, Math.max(1, frameW), Math.max(1, frameH));
		}

		UiCanvas c = new UiCanvas(bounds.w(), bounds.h());
		int dx = -bounds.x();
		int dy = -bounds.y();
		Icons.WINDOW.draw(c, iconX + dx, top + dy, s, Tokens.COLOR_MUTED);
		if (lines != Lines.ICON) {
			Rect box = new Rect(dx, titleTop + dy, frameW, UiScale.px(TextStyles.TITLE.lineHeight(), s));
			Ink.text(c, shaper, TextStyles.TITLE, s, title, box, Align.CENTER, Tokens.COLOR_TEXT);
		}
		if (lines == Lines.ICON_TITLE_BODY) {
			Rect box = new Rect(dx, bodyTop + dy, frameW, UiScale.px(TextStyles.BODY.lineHeight(), s));
			Ink.text(c, shaper, TextStyles.BODY, s, body, box, Align.CENTER, Tokens.COLOR_EMPTY_STATE_BODY);
		}
		return new Column(c, bounds.x(), bounds.y(), lines);
	}
}
