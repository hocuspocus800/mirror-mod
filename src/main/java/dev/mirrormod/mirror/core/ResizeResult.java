package dev.mirrormod.mirror.core;

import java.util.List;

/**
 * The outcome of one step of resizing the mirror by a corner.
 *
 * @param rect   the mirror's new rectangle (aspect locked, opposite corner unchanged, fully on screen)
 * @param guides the guide for the line snapped to (the size has one degree of freedom, so at most one), or empty
 */
public record ResizeResult(IntRect rect, List<Guide> guides) {
	public ResizeResult {
		guides = List.copyOf(guides);
	}
}
