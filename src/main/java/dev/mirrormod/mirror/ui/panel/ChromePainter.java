package dev.mirrormod.mirror.ui.panel;

import java.util.ArrayList;
import java.util.List;

import dev.mirrormod.mirror.core.Corner;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * The mirror frame chrome at UI scale {@code s}: drawn around the mirror rectangle only while the settings screen is
 * open. Square corners.
 *
 * <ul>
 * <li>The outline and its shadow line are plain rectangles ({@link #outline}), for the screen to fill: a
 * {@code 2 * s} {@code color/accent} ring just outside the mirror and a {@code 1 * s}
 * {@code color/frame/outline-shadow} ring outside that.</li>
 * <li>The four handles are small images ({@link #handle}): Rest 14 x 14, Active 18 x 18 (the corner being
 * dragged), each centred on the outline's centre line at its corner ({@link #handleRect}).</li>
 * </ul>
 *
 * <p>Handle images are rendered once per painter. Pure Java; not thread-safe.
 */
public final class ChromePainter {
	/** A rectangle to fill with a straight ARGB colour. */
	public record Fill(Rect rect, int argb) {
	}

	private final float s;
	private final int outlineWidth;
	private final int shadowWidth;
	private UiCanvas rest;
	private UiCanvas active;

	public ChromePainter(float s) {
		this.s = s;
		this.outlineWidth = UiScale.stroke(2, s);
		this.shadowWidth = UiScale.stroke(1, s);
	}

	/**
	 * The outline and outline shadow around {@code mirror}, as eight non-overlapping rectangles (shadow ring first).
	 * At s = 1 the accent covers X-2..X and X+W..X+W+2 (same vertically), the shadow X-3 and X+W+2.
	 */
	public List<Fill> outline(Rect mirror) {
		List<Fill> out = new ArrayList<>(8);
		ring(out, mirror, outlineWidth + shadowWidth, shadowWidth, Tokens.COLOR_FRAME_OUTLINE_SHADOW);
		ring(out, mirror, outlineWidth, outlineWidth, Tokens.COLOR_ACCENT);
		return List.copyOf(out);
	}

	/** A ring {@code width} thick whose outer edge is {@code reach} outside {@code m}: top, bottom, then the sides between them. */
	private static void ring(List<Fill> out, Rect m, int reach, int width, int argb) {
		int sideH = m.h() + 2 * (reach - width);
		out.add(new Fill(new Rect(m.x() - reach, m.y() - reach, m.w() + 2 * reach, width), argb));
		out.add(new Fill(new Rect(m.x() - reach, m.bottom() + reach - width, m.w() + 2 * reach, width), argb));
		out.add(new Fill(new Rect(m.x() - reach, m.y() - reach + width, width, sideH), argb));
		out.add(new Fill(new Rect(m.right() + reach - width, m.y() - reach + width, width, sideH), argb));
	}

	/** Handle box size: 14 (rest) or 18 (active) design pixels. */
	public int handleSize(boolean isActive) {
		return UiScale.px(isActive ? 18 : 14, s);
	}

	/**
	 * Where a handle image goes for a corner of {@code mirror}: centred on the outline's centre line, which is one
	 * outline half-width outside the corner (at s = 1: rest TL at (X-8, Y-8), BR at (X+W-6, Y+H-6); active BR at
	 * (X+W-8, Y+H-8)).
	 */
	public Rect handleRect(Corner corner, Rect mirror, boolean isActive) {
		int size = handleSize(isActive);
		double half = outlineWidth / 2.0;
		double cx = corner.isLeft() ? mirror.x() - half : mirror.right() + half;
		double cy = corner.isTop() ? mirror.y() - half : mirror.bottom() + half;
		return new Rect((int) Math.round(cx - size / 2.0), (int) Math.round(cy - size / 2.0), size, size);
	}

	/**
	 * The handle image: ring {@code color/frame/handle-ring} (radius 4 rest, 5 active) under the body at (1, 1):
	 * rest 12 x 12 white with a 2 px accent inside border, radius 3; active 16 x 16 accent with a 2 px white border,
	 * radius 4. Premultiplied, {@link #handleSize} square, cached.
	 */
	public UiCanvas handle(boolean isActive) {
		if (isActive) {
			if (active == null) {
				active = paintHandle(true);
			}
			return active;
		}
		if (rest == null) {
			rest = paintHandle(false);
		}
		return rest;
	}

	private UiCanvas paintHandle(boolean isActive) {
		int size = handleSize(isActive);
		UiCanvas c = new UiCanvas(size, size);
		c.fillRoundRect(0, 0, size, size, (isActive ? Tokens.RADIUS_HANDLE_RING_ACTIVE : Tokens.RADIUS_HANDLE_RING) * s,
				Tokens.COLOR_FRAME_HANDLE_RING);
		Rect body = Rect.design(1, 1, isActive ? 16 : 12, isActive ? 16 : 12, s);
		c.fillRoundRectWithInsideStroke(body.x(), body.y(), body.w(), body.h(),
				(isActive ? Tokens.RADIUS_HANDLE_ACTIVE : Tokens.RADIUS_HANDLE) * s,
				isActive ? Tokens.COLOR_ACCENT : Tokens.COLOR_WHITE,
				isActive ? Tokens.COLOR_WHITE : Tokens.COLOR_ACCENT, UiScale.stroke(2, s));
		return c;
	}
}
