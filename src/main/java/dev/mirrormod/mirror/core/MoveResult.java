package dev.mirrormod.mirror.core;

import java.util.List;

/**
 * The outcome of one step of moving the mirror.
 *
 * @param rect   the mirror's new rectangle (same size, fully on screen)
 * @param guides the guides for the lines snapped to: at most one vertical and one horizontal, empty without snapping
 */
public record MoveResult(IntRect rect, List<Guide> guides) {
	public MoveResult {
		guides = List.copyOf(guides);
	}
}
