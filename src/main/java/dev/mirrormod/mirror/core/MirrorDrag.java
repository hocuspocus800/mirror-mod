package dev.mirrormod.mirror.core;

import java.util.List;
import java.util.Optional;

/**
 * One drag of the mirror in the settings screen: a press on a corner handle resizes the mirror by that corner, a press
 * anywhere else inside it moves it. Handles win over moving, so a press in the part of a grab box that lies inside the
 * mirror resizes.
 *
 * <p>{@link #at} is the drag a press at a point would start (or none: the point misses the mirror and its handles);
 * the screen also asks it which cursor to show over the mirror. {@link #update} takes every later pointer position;
 * each step is computed from the press ({@link MirrorGeometry#move}, {@link MirrorGeometry#resize}), so the mirror
 * does not drift and the grabbed point stays under the pointer. Until the first update the mirror is where it was
 * pressed and no guide shows.
 *
 * <p>Pure Java; not thread-safe. Made for one screen size: the screen ends the drag when the framebuffer changes.
 */
public final class MirrorDrag {
	private final MirrorGeometry geometry;
	private final IntRect start;
	/** The corner being dragged; null while moving. */
	private final Corner corner;
	private final Aspect aspect;
	private final double startX;
	private final double startY;
	private IntRect rect;
	private List<Guide> guides = List.of();

	private MirrorDrag(MirrorGeometry geometry, IntRect start, Corner corner, Aspect aspect, double startX,
			double startY) {
		this.geometry = geometry;
		this.start = start;
		this.corner = corner;
		this.aspect = aspect;
		this.startX = startX;
		this.startY = startY;
		this.rect = start;
	}

	/**
	 * The drag a press at ({@code x}, {@code y}) on {@code mirror} starts: a resize when the point is in a handle's grab
	 * box ({@link MirrorGeometry#handleAt}), else a move when it is inside the mirror, else none.
	 *
	 * @param aspect the source's aspect, locked while resizing
	 */
	public static Optional<MirrorDrag> at(MirrorGeometry geometry, IntRect mirror, Aspect aspect, double x, double y) {
		Optional<Corner> handle = geometry.handleAt(mirror, x, y);
		if (handle.isPresent() || mirror.contains(x, y)) {
			return Optional.of(new MirrorDrag(geometry, mirror, handle.orElse(null), aspect, x, y));
		}
		return Optional.empty();
	}

	/** The corner being dragged, or empty while moving. */
	public Optional<Corner> corner() {
		return Optional.ofNullable(corner);
	}

	public boolean isResize() {
		return corner != null;
	}

	/** One step: the pointer is now at ({@code x}, {@code y}); {@code snap} is false while Shift is held. */
	public void update(double x, double y, boolean snap) {
		if (corner == null) {
			MoveResult moved = geometry.move(start, startX, startY, x, y, snap);
			rect = moved.rect();
			guides = moved.guides();
		} else {
			ResizeResult resized = geometry.resize(start, corner, aspect, startX, startY, x, y, snap);
			rect = resized.rect();
			guides = resized.guides();
		}
	}

	/** The mirror after the last {@link #update} (where it was pressed before the first). */
	public IntRect rect() {
		return rect;
	}

	/** The guides of the lines the last {@link #update} snapped to; empty without snapping. */
	public List<Guide> guides() {
		return guides;
	}
}
