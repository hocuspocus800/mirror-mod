package dev.mirrormod.mirror.ui.panel;

import dev.mirrormod.mirror.ui.UiScale;

/**
 * An integer rectangle in framebuffer pixels: the pixels {@code x .. x + w - 1} by {@code y .. y + h - 1}.
 * Pure data; empty when {@code w} or {@code h} is not positive.
 */
public record Rect(int x, int y, int w, int h) {
	public static final Rect EMPTY = new Rect(0, 0, 0, 0);

	/**
	 * A design-pixel rectangle at UI scale {@code s} with each edge snapped to a whole pixel separately
	 * ({@code round(x * s)} to {@code round((x + w) * s)}), so neighbouring boxes share edges exactly.
	 */
	public static Rect design(double x, double y, double w, double h, float s) {
		int x0 = UiScale.px(x, s);
		int y0 = UiScale.px(y, s);
		return new Rect(x0, y0, UiScale.px(x + w, s) - x0, UiScale.px(y + h, s) - y0);
	}

	public int right() {
		return x + w;
	}

	public int bottom() {
		return y + h;
	}

	public boolean isEmpty() {
		return w <= 0 || h <= 0;
	}

	/** Whether the pixel at ({@code px}, {@code py}) lies inside. Fractional points count by their pixel. */
	public boolean contains(double px, double py) {
		return px >= x && px < x + w && py >= y && py < y + h;
	}

	public Rect translate(int dx, int dy) {
		return new Rect(x + dx, y + dy, w, h);
	}

	/** The overlap of the two rectangles, or an empty rectangle. */
	public Rect intersect(Rect o) {
		int x0 = Math.max(x, o.x);
		int y0 = Math.max(y, o.y);
		int x1 = Math.min(right(), o.right());
		int y1 = Math.min(bottom(), o.bottom());
		return x1 > x0 && y1 > y0 ? new Rect(x0, y0, x1 - x0, y1 - y0) : EMPTY;
	}
}
