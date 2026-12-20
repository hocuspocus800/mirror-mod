package dev.mirrormod.mirror.ui.raster;

import java.util.List;

/**
 * The design tokens as constants: colours, radii and effect styles.
 *
 * <p>One constant per design variable, named after it: {@code color/border/panel} is {@link #COLOR_BORDER_PANEL},
 * {@code radius/panel} is {@link #RADIUS_PANEL} ({@code /} and {@code -} become {@code _}, upper case). A change in
 * the design maps to exactly one constant here.
 *
 * <p>Colors are straight (non-premultiplied) ARGB ints: Figma {@code #RRGGBBAA} is {@code 0xAARRGGBB}. Radii and
 * effect values are pixels at UI scale 1.0; multiply by the UI scale {@code s}.
 */
public final class Tokens {
	private Tokens() {
	}

	// ---- Colors ----

	/** {@code color/accent} #7fdcff. */
	public static final int COLOR_ACCENT = 0xFF7FDCFF;
	/** {@code color/accent-soft} #7fdcff26: selected list row fill. */
	public static final int COLOR_ACCENT_SOFT = 0x267FDCFF;
	/** {@code color/border/badge} #ffffff24: size badge border. */
	public static final int COLOR_BORDER_BADGE = 0x24FFFFFF;
	/** {@code color/border/button} #ffffff1f: button border. */
	public static final int COLOR_BORDER_BUTTON = 0x1FFFFFFF;
	/** {@code color/border/divider} #ffffff14: header and footer dividers, list box border. */
	public static final int COLOR_BORDER_DIVIDER = 0x14FFFFFF;
	/** {@code color/border/keycap} #ffffff2e: key cap border. */
	public static final int COLOR_BORDER_KEYCAP = 0x2EFFFFFF;
	/** {@code color/border/panel} #ffffff1a: panel border. */
	public static final int COLOR_BORDER_PANEL = 0x1AFFFFFF;
	/** {@code color/empty-state/body} #c5cbd3: mirror empty state body text. */
	public static final int COLOR_EMPTY_STATE_BODY = 0xFFC5CBD3;
	/** {@code color/empty-state/fill} #14171cd1: mirror empty state fill (82%, the game shows through). */
	public static final int COLOR_EMPTY_STATE_FILL = 0xD114171C;
	/** {@code color/frame/guide-edge} #00000059: snap guide band. */
	public static final int COLOR_FRAME_GUIDE_EDGE = 0x59000000;
	/** {@code color/frame/handle-ring} #00000080: ring around a resize handle. */
	public static final int COLOR_FRAME_HANDLE_RING = 0x80000000;
	/** {@code color/frame/outline-shadow} #0000008c: 1 px line outside the frame outline. */
	public static final int COLOR_FRAME_OUTLINE_SHADOW = 0x8C000000;
	/** {@code color/muted} #9aa3af: labels, captions, hint, status detail, idle status, icon default stroke. */
	public static final int COLOR_MUTED = 0xFF9AA3AF;
	/** {@code color/panel} #14171c: panel fill, size badge fill. */
	public static final int COLOR_PANEL = 0xFF14171C;
	/** {@code color/scrollbar} #ffffff38: scrollbar thumb. */
	public static final int COLOR_SCROLLBAR = 0x38FFFFFF;
	/** {@code color/slider/track} #ffffff24: slider track. */
	public static final int COLOR_SLIDER_TRACK = 0x24FFFFFF;
	/** {@code color/status/idle} #6b7380: status dot for Idle and Unavailable. */
	public static final int COLOR_STATUS_IDLE = 0xFF6B7380;
	/** {@code color/status/live} #5ee0a0: status dot for Live. */
	public static final int COLOR_STATUS_LIVE = 0xFF5EE0A0;
	/** {@code color/status/paused} #ffb454: status dot for Paused. */
	public static final int COLOR_STATUS_PAUSED = 0xFFFFB454;
	/** {@code color/status/stopped} #ff8a7a: status dot for Stopped (window closed). */
	public static final int COLOR_STATUS_STOPPED = 0xFFFF8A7A;
	/** {@code color/surface/button} #ffffff0f: button fill, default. */
	public static final int COLOR_SURFACE_BUTTON = 0x0FFFFFFF;
	/** {@code color/surface/button-hover} #ffffff1a: button fill, hover. */
	public static final int COLOR_SURFACE_BUTTON_HOVER = 0x1AFFFFFF;
	/** {@code color/surface/button-pressed} #ffffff24: button fill, pressed. */
	public static final int COLOR_SURFACE_BUTTON_PRESSED = 0x24FFFFFF;
	/** {@code color/surface/icon-hover} #ffffff14: icon button fill, hover. */
	public static final int COLOR_SURFACE_ICON_HOVER = 0x14FFFFFF;
	/** {@code color/surface/list} #ffffff0a: window list box fill. */
	public static final int COLOR_SURFACE_LIST = 0x0AFFFFFF;
	/** {@code color/surface/row-hover} #ffffff12: list row fill, hover. */
	public static final int COLOR_SURFACE_ROW_HOVER = 0x12FFFFFF;
	/** {@code color/surface/tile} #ffffff1a: list row tile fill. */
	public static final int COLOR_SURFACE_TILE = 0x1AFFFFFF;
	/** {@code color/text} #f3f5f7: primary text, icon hover stroke. */
	public static final int COLOR_TEXT = 0xFFF3F5F7;
	/** {@code color/toggle/knob-off} #e6eaf0: toggle knob, off. */
	public static final int COLOR_TOGGLE_KNOB_OFF = 0xFFE6EAF0;
	/** {@code color/toggle/knob-on} #0e1014: toggle knob, on. */
	public static final int COLOR_TOGGLE_KNOB_ON = 0xFF0E1014;
	/** {@code color/toggle/track-off} #ffffff29: toggle track, off. */
	public static final int COLOR_TOGGLE_TRACK_OFF = 0x29FFFFFF;
	/** {@code color/white} #ffffff: slider thumb, handle body (rest), handle border (active). */
	public static final int COLOR_WHITE = 0xFFFFFFFF;

	// ---- Radii (design pixels) ----

	/** {@code radius/control} 8: buttons, close button, list box. */
	public static final int RADIUS_CONTROL = 8;
	/** {@code radius/handle} 3: handle body, rest. */
	public static final int RADIUS_HANDLE = 3;
	/** {@code radius/handle-active} 4: handle body, active. */
	public static final int RADIUS_HANDLE_ACTIVE = 4;
	/** {@code radius/keycap} 4: key cap. */
	public static final int RADIUS_KEYCAP = 4;
	/** {@code radius/panel} 12: panel. */
	public static final int RADIUS_PANEL = 12;
	/** {@code radius/row} 6: list rows, tile, refresh button, size badge. */
	public static final int RADIUS_ROW = 6;
	/** {@code radius/toggle} 10: toggle track. */
	public static final int RADIUS_TOGGLE = 10;
	/** {@code radius/track} 2: slider track and fill, scrollbar thumb. */
	public static final int RADIUS_TRACK = 2;

	// ---- Radii hard-coded in the design, not backed by a variable ----

	/** Toggle knob, 16 x 16 circle. */
	public static final int RADIUS_KNOB = 8;
	/** Slider thumb, 16 x 16 circle. */
	public static final int RADIUS_THUMB = 8;
	/** Status dot, 6 x 6 circle. */
	public static final int RADIUS_DOT = 3;
	/** Handle ring, rest. */
	public static final int RADIUS_HANDLE_RING = 4;
	/** Handle ring, active. */
	public static final int RADIUS_HANDLE_RING_ACTIVE = 5;

	// ---- Effect styles ----

	/**
	 * One Figma drop shadow layer in design pixels. {@code blur} is Figma's blur radius: drawn as a Gaussian with
	 * sigma = blur / 2.4 ({@link Shadows#sigma}). {@code argb} is straight ARGB.
	 */
	public record DropShadow(float offsetX, float offsetY, float blur, float spread, int argb) {
	}

	/** {@code Mirror/Panel shadow}: offset (0, 16), blur 40, spread 0, #00000073. */
	public static final List<DropShadow> EFFECT_PANEL_SHADOW = List.of(
			new DropShadow(0, 16, 40, 0, 0x73000000));

	/**
	 * {@code Mirror/Thumb shadow}, bottom layer first: a soft shadow offset (0, 2), blur 6, #00000066, under a 1 px
	 * ring (spread 1, no blur, #0000004d).
	 */
	public static final List<DropShadow> EFFECT_THUMB_SHADOW = List.of(
			new DropShadow(0, 2, 6, 0, 0x66000000),
			new DropShadow(0, 0, 0, 1, 0x4D000000));
}
