package dev.mirrormod.mirror.test;

import dev.mirrormod.mirror.core.IntRect;

/**
 * Where two screenshots of the same size differ: the bounding box of the differing pixels (null if none), their
 * number, and which ones they are.
 */
record Difference(IntRect bounds, int count, int width, boolean[] differs) {
	static Difference of(Shot a, Shot b) {
		if (a.width() != b.width() || a.height() != b.height()) {
			throw new AssertionError(a.name() + " and " + b.name() + " differ in size");
		}
		int w = a.width();
		int h = a.height();
		boolean[] differs = new boolean[w * h];
		int count = 0;
		int left = w;
		int top = h;
		int right = -1;
		int bottom = -1;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int i = y * w + x;
				if ((a.argb()[i] & 0xFFFFFF) != (b.argb()[i] & 0xFFFFFF)) {
					differs[i] = true;
					count++;
					left = Math.min(left, x);
					top = Math.min(top, y);
					right = Math.max(right, x);
					bottom = Math.max(bottom, y);
				}
			}
		}
		IntRect bounds = count == 0 ? null : new IntRect(left, top, right - left + 1, bottom - top + 1);
		return new Difference(bounds, count, w, differs);
	}

	/** Differing pixels inside {@code area} (clipped to the screenshot). */
	int inside(IntRect area) {
		int height = differs.length / width;
		int n = 0;
		for (int y = Math.max(0, area.y()); y < Math.min(height, area.bottom()); y++) {
			for (int x = Math.max(0, area.x()); x < Math.min(width, area.right()); x++) {
				if (differs[y * width + x]) {
					n++;
				}
			}
		}
		return n;
	}

	int outside(IntRect area) {
		return count - inside(area);
	}
}
