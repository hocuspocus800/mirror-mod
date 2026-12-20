package dev.mirrormod.mirror.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Where the mirror (and the settings panel and size badge) go on a screen of one size: the default rectangle, moving,
 * aspect-locked corner resizing, snapping with guides, the aspect-change rule and the conversion to and from the
 * fractions stored in the config.
 *
 * <p>Everything is in framebuffer pixels. Design values (pixels at UI scale 1.0) are multiplied by the UI scale
 * {@code s} given to the constructor and rounded to whole pixels: margin {@code 24·s}, minimum width {@code 160·s},
 * snap distance {@code 8·s} (not rounded). The snap lines are the screen's centre lines ({@code width / 2},
 * {@code height / 2}, rounded down) and the lines {@code 24·s} in from each edge. "On screen" means the mirror
 * rectangle itself; its chrome may run a few pixels past the edge.
 *
 * <p>Pointer positions are framebuffer pixels too and may be fractional (converted from GUI units). Moves and resizes
 * are computed from the drag start (the rectangle and pointer at press time) and the current pointer, so they do not
 * drift and the grabbed point stays under the pointer.
 *
 * <p>Immutable and pure: create one per screen size and scale.
 */
public final class MirrorGeometry {
	/** Distance of the default position and of the edge snap lines from the screen edges (design px). */
	public static final int MARGIN = 24;
	/** The mirror's minimum width (design px). */
	public static final int MIN_WIDTH = 160;
	/** How close an edge or centre must come to a line to snap to it (design px). */
	public static final int SNAP_DISTANCE = 8;
	/** Size badge offset from the dragged corner, away from the mirror (design px). */
	public static final int BADGE_OFFSET_X = 36;
	public static final int BADGE_OFFSET_Y = 15;
	/** Side of the square grab box of a corner handle (design px). */
	public static final int HANDLE_GRAB_SIZE = 24;
	/** How far outside the corner the drawn handle is centred, on the outline's centre line (design px). */
	public static final int HANDLE_CENTER_OUTSET = 1;

	private final int screenWidth;
	private final int screenHeight;
	private final float scale;
	private final int margin;
	private final int minWidth;
	private final double snapDistance;
	private final int[] verticalLines;
	private final int[] horizontalLines;

	/**
	 * @param screenWidth  framebuffer width; values below 1 are treated as 1 (a minimized game window reports 0)
	 * @param screenHeight framebuffer height; same
	 * @param scale        the UI scale {@code s} (positive)
	 */
	public MirrorGeometry(int screenWidth, int screenHeight, float scale) {
		if (!(scale > 0) || Float.isInfinite(scale)) {
			throw new IllegalArgumentException("UI scale must be positive: " + scale);
		}
		this.screenWidth = Math.max(1, screenWidth);
		this.screenHeight = Math.max(1, screenHeight);
		this.scale = scale;
		this.margin = px(MARGIN);
		this.minWidth = px(MIN_WIDTH);
		this.snapDistance = SNAP_DISTANCE * (double) scale;
		this.verticalLines = new int[] {margin, this.screenWidth / 2, this.screenWidth - margin};
		this.horizontalLines = new int[] {margin, this.screenHeight / 2, this.screenHeight - margin};
	}

	public int screenWidth() {
		return screenWidth;
	}

	public int screenHeight() {
		return screenHeight;
	}

	public float scale() {
		return scale;
	}

	/** The default mirror: {@code 24·s} from the top and left edges, a third of the screen wide, height from the aspect. */
	public IntRect defaultRect(Aspect aspect) {
		return fit(new IntRect(margin, margin, (int) Math.round(screenWidth / 3.0), 0), aspect);
	}

	/**
	 * Makes a rectangle valid for this screen and aspect: keeps the top-left corner and the width, sets the height from
	 * the aspect, then enforces the minimum width and keeps it fully on screen (shrinking it if the screen is too small,
	 * moving it otherwise). This is the rule for a source window that changes shape, and the clamp for everything else.
	 * If the screen cannot hold the minimum width at this aspect, staying on screen wins.
	 */
	public IntRect fit(IntRect rect, Aspect aspect) {
		int maxWidth = Math.max(1, aspect.maxWidthWithin(screenWidth, screenHeight));
		int width = clamp(rect.width(), Math.min(minWidth, maxWidth), maxWidth);
		int height = aspect.heightFor(width);
		return new IntRect(
				clamp(rect.x(), 0, screenWidth - width),
				clamp(rect.y(), 0, screenHeight - height),
				width,
				height);
	}

	/**
	 * One step of dragging the mirror. The rectangle moves by the pointer's offset from the drag start. With snapping on,
	 * each axis snaps on its own: of the mirror's left edge, centre and right edge against the vertical lines (top edge,
	 * centre and bottom edge against the horizontal ones), the pair that is closest, within {@code 8·s}, wins, and its
	 * line gets a guide. Pairs that would put the mirror off screen are not candidates. Then the rectangle is clamped on
	 * screen.
	 *
	 * @param start  the mirror when the drag started
	 * @param startX pointer at the drag start
	 * @param startY pointer at the drag start
	 * @param x      pointer now
	 * @param y      pointer now
	 * @param snap   false while Shift is held
	 */
	public MoveResult move(IntRect start, double startX, double startY, double x, double y, boolean snap) {
		List<Guide> guides = new ArrayList<>(2);
		int newX = placeAxis(start.x() + (x - startX), start.width(), screenWidth, verticalLines, snap,
				Guide.Orientation.VERTICAL, guides);
		int newY = placeAxis(start.y() + (y - startY), start.height(), screenHeight, horizontalLines, snap,
				Guide.Orientation.HORIZONTAL, guides);
		return new MoveResult(new IntRect(newX, newY, start.width(), start.height()), guides);
	}

	/**
	 * One step of dragging a corner handle. The opposite corner stays fixed and the aspect is locked.
	 *
	 * <ol>
	 *   <li>The dragged corner's target is its position at the drag start plus the pointer's offset. Its extent from the
	 *       fixed corner is measured in the direction the corner points (so dragging past the fixed corner shrinks the
	 *       mirror to its minimum instead of flipping it), and the width is
	 *       {@code max(extentX, extentY * aspect)}: whichever axis leads drives the size.</li>
	 *   <li>With snapping on, each line offers a width: the moving vertical edge or the centre on a vertical line, the
	 *       moving horizontal edge or the centre on a horizontal line. Their distance from the pointer's width is
	 *       measured in pointer pixels along the leading axis; the closest within {@code 8·s} wins and gets a guide.
	 *       Widths the limits below would change are not candidates. (For a source taller than wide not every height
	 *       is reachable, so a horizontal edge can end up one pixel off its line; see {@link Aspect#widthFor}.)</li>
	 *   <li>The width is limited to at least {@code 160·s} and to what fits on screen from the fixed corner; the height
	 *       follows from the aspect.</li>
	 * </ol>
	 *
	 * @param start  the mirror when the drag started
	 * @param corner the corner being dragged
	 * @param aspect the source's aspect
	 * @param startX pointer at the drag start
	 * @param startY pointer at the drag start
	 * @param x      pointer now
	 * @param y      pointer now
	 * @param snap   false while Shift is held
	 */
	public ResizeResult resize(IntRect start, Corner corner, Aspect aspect, double startX, double startY, double x,
			double y, boolean snap) {
		Corner fixed = corner.opposite();
		int anchorX = start.cornerX(fixed);
		int anchorY = start.cornerY(fixed);
		int dirX = corner.isLeft() ? -1 : 1;
		int dirY = corner.isTop() ? -1 : 1;

		double extentX = (start.cornerX(corner) + (x - startX) - anchorX) * dirX;
		double extentY = (start.cornerY(corner) + (y - startY) - anchorY) * dirY;
		double ratio = aspect.ratio();
		boolean xLeads = extentX >= extentY * ratio;
		double pointerWidth = xLeads ? extentX : extentY * ratio;
		// Width pixels per pointer pixel along the leading axis: converts width differences into pointer distance.
		double widthPerPointerPixel = xLeads ? 1 : ratio;

		int maxWidth = Math.max(1, aspect.maxWidthWithin(
				dirX > 0 ? screenWidth - anchorX : anchorX,
				dirY > 0 ? screenHeight - anchorY : anchorY));
		int lowest = Math.min(minWidth, maxWidth);

		int width = clamp(roundToInt(pointerWidth), lowest, maxWidth);
		List<Guide> guides = List.of();
		if (snap) {
			List<SizeCandidate> candidates = new ArrayList<>(12);
			for (int line : verticalLines) {
				int edgeWidth = (line - anchorX) * dirX;
				candidates.add(new SizeCandidate(edgeWidth, Guide.vertical(line)));
				candidates.add(new SizeCandidate(2 * edgeWidth, Guide.vertical(line)));
			}
			for (int line : horizontalLines) {
				int edgeHeight = (line - anchorY) * dirY;
				if (edgeHeight > 0) {
					candidates.add(new SizeCandidate(aspect.widthFor(edgeHeight), Guide.horizontal(line)));
					candidates.add(new SizeCandidate(aspect.widthFor(2 * edgeHeight), Guide.horizontal(line)));
				}
			}
			SizeCandidate best = null;
			double bestDistance = Double.POSITIVE_INFINITY;
			for (SizeCandidate candidate : candidates) {
				if (candidate.width() < lowest || candidate.width() > maxWidth) {
					continue;
				}
				double distance = Math.abs(candidate.width() - pointerWidth) / widthPerPointerPixel;
				if (distance <= snapDistance && distance < bestDistance) {
					best = candidate;
					bestDistance = distance;
				}
			}
			if (best != null) {
				width = best.width();
				guides = List.of(best.guide());
			}
		}

		int height = aspect.heightFor(width);
		int newX = dirX > 0 ? anchorX : anchorX - width;
		int newY = dirY > 0 ? anchorY : anchorY - height;
		return new ResizeResult(new IntRect(newX, newY, width, height), guides);
	}

	/**
	 * The corner whose handle grab box contains the point, if any. The box is {@code 24·s} square, centred on the drawn
	 * handle, which sits {@code 1·s} outside the corner. The screen checks this before {@link IntRect#contains} so
	 * handles win over moving.
	 */
	public Optional<Corner> handleAt(IntRect mirror, double x, double y) {
		double half = HANDLE_GRAB_SIZE * (double) scale / 2;
		int outset = px(HANDLE_CENTER_OUTSET);
		for (Corner corner : Corner.values()) {
			double centerX = mirror.cornerX(corner) + (corner.isLeft() ? -outset : outset);
			double centerY = mirror.cornerY(corner) + (corner.isTop() ? -outset : outset);
			if (x >= centerX - half && x < centerX + half && y >= centerY - half && y < centerY + half) {
				return Optional.of(corner);
			}
		}
		return Optional.empty();
	}

	/**
	 * Where the size badge goes while {@code corner} is dragged: {@code (36·s, 15·s)} from the corner on the side away
	 * from the mirror (left corners: badge right edge {@code 36·s} left of the corner; top corners: badge bottom
	 * {@code 15·s} above it). On an axis where that leaves the screen it flips to the corner's other side, then it is
	 * clamped on screen.
	 */
	public IntRect badgeRect(IntRect mirror, Corner corner, int badgeWidth, int badgeHeight) {
		int cornerX = mirror.cornerX(corner);
		int cornerY = mirror.cornerY(corner);
		int toRight = cornerX + px(BADGE_OFFSET_X);
		int toLeft = cornerX - px(BADGE_OFFSET_X) - badgeWidth;
		int below = cornerY + px(BADGE_OFFSET_Y);
		int above = cornerY - px(BADGE_OFFSET_Y) - badgeHeight;
		int x = placeBadge(corner.isLeft() ? toLeft : toRight, corner.isLeft() ? toRight : toLeft, badgeWidth, screenWidth);
		int y = placeBadge(corner.isTop() ? above : below, corner.isTop() ? below : above, badgeHeight, screenHeight);
		return new IntRect(x, y, badgeWidth, badgeHeight);
	}

	/**
	 * The settings panel's spot when the screen opens: {@code 24·s} from the right edge, vertically centred with the
	 * half pixel rounded down, kept on screen.
	 */
	public IntRect panelDefault(int panelWidth, int panelHeight) {
		return keepOnScreen(new IntRect(screenWidth - margin - panelWidth,
				Math.floorDiv(screenHeight - panelHeight, 2), panelWidth, panelHeight));
	}

	/** One step of dragging the panel by its header: moved by the pointer's offset from the drag start, kept on screen. */
	public IntRect movePanel(IntRect start, double startX, double startY, double x, double y) {
		return keepOnScreen(new IntRect(roundToInt(start.x() + (x - startX)), roundToInt(start.y() + (y - startY)),
				start.width(), start.height()));
	}

	/** The rectangle as fractions of this screen, for the config. */
	public RectFractions toFractions(IntRect rect) {
		return new RectFractions(rect.x() / (double) screenWidth, rect.y() / (double) screenHeight,
				rect.width() / (double) screenWidth);
	}

	/**
	 * The rectangle for saved fractions on this screen: position and width scaled to this size and rounded, height from
	 * the aspect, then {@link #fit fitted}. On the screen size they were taken on this gives back the same rectangle; on
	 * another size it maps them and clamps.
	 */
	public IntRect fromFractions(RectFractions fractions, Aspect aspect) {
		return fit(new IntRect(
				roundToInt(fractions.x() * screenWidth),
				roundToInt(fractions.y() * screenHeight),
				roundToInt(fractions.width() * screenWidth),
				0), aspect);
	}

	/**
	 * One axis of a move: the snapped position if a feature (start edge, centre, end edge) is within reach of a line and
	 * the result stays on screen, else the rounded proposal clamped on screen.
	 */
	private int placeAxis(double proposed, int size, int extent, int[] lines, boolean snap,
			Guide.Orientation orientation, List<Guide> guides) {
		int max = Math.max(0, extent - size);
		if (snap) {
			int bestPosition = 0;
			int bestLine = 0;
			double bestDistance = Double.POSITIVE_INFINITY;
			for (int line : lines) {
				for (int half = 0; half <= 2; half++) {
					double exact = line - size * half / 2.0;
					int position = roundToInt(exact);
					double distance = Math.abs(proposed - exact);
					if (position >= 0 && position <= max && distance <= snapDistance && distance < bestDistance) {
						bestPosition = position;
						bestLine = line;
						bestDistance = distance;
					}
				}
			}
			if (bestDistance <= snapDistance) {
				guides.add(new Guide(orientation, bestLine));
				return bestPosition;
			}
		}
		return clamp(roundToInt(proposed), 0, max);
	}

	private static int placeBadge(int preferred, int flipped, int size, int extent) {
		int position = preferred < 0 || preferred + size > extent ? flipped : preferred;
		return clamp(position, 0, Math.max(0, extent - size));
	}

	private IntRect keepOnScreen(IntRect rect) {
		return new IntRect(
				clamp(rect.x(), 0, Math.max(0, screenWidth - rect.width())),
				clamp(rect.y(), 0, Math.max(0, screenHeight - rect.height())),
				rect.width(),
				rect.height());
	}

	/** A design value times the UI scale, rounded to a whole pixel (same rule as {@code ui.UiScale.px}). */
	private int px(int designValue) {
		return roundToInt(designValue * (double) scale);
	}

	/** Rounds half up, saturating at the int range. */
	private static int roundToInt(double value) {
		return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Math.round(value)));
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/** A width that puts a mirror feature on a line, and the guide for that line. */
	private record SizeCandidate(int width, Guide guide) {
	}
}
