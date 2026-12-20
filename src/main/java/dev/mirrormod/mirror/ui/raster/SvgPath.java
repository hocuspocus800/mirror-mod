package dev.mirrormod.mirror.ui.raster;

import java.awt.geom.Path2D;

/**
 * Parses SVG path data ({@code d} attribute) into a {@link Path2D}, so icon geometry can be kept verbatim as Figma
 * exported it. Supports the commands Figma emits for strokes: {@code M L H V C Z} and their relative forms
 * {@code m l h v c z}, with implicit repeats. Anything else (arcs, quadratics, smooth curves) throws, so a new
 * export that uses them fails loudly in a unit test instead of drawing something wrong.
 */
public final class SvgPath {
	private final String d;
	private int pos;

	private SvgPath(String d) {
		this.d = d;
	}

	/** The path in its own (viewBox) units. */
	public static Path2D.Double parse(String d) {
		return new SvgPath(d).run();
	}

	private Path2D.Double run() {
		Path2D.Double p = new Path2D.Double();
		double x = 0, y = 0, startX = 0, startY = 0;
		char cmd = 0;
		while (true) {
			skipSeparators();
			if (pos >= d.length()) {
				break;
			}
			char c = d.charAt(pos);
			if (Character.isLetter(c)) {
				cmd = c;
				pos++;
			} else if (cmd == 0) {
				throw new IllegalArgumentException("Path data must start with a command: " + d);
			}
			boolean rel = Character.isLowerCase(cmd);
			double ox = rel ? x : 0, oy = rel ? y : 0;
			switch (Character.toUpperCase(cmd)) {
				case 'M' -> {
					x = ox + number();
					y = oy + number();
					p.moveTo(x, y);
					startX = x;
					startY = y;
					// Further pairs after a moveto are implicit linetos (SVG 1.1, 8.3.2).
					cmd = rel ? 'l' : 'L';
				}
				case 'L' -> {
					x = ox + number();
					y = oy + number();
					p.lineTo(x, y);
				}
				case 'H' -> {
					x = ox + number();
					p.lineTo(x, y);
				}
				case 'V' -> {
					y = oy + number();
					p.lineTo(x, y);
				}
				case 'C' -> {
					double x1 = ox + number(), y1 = oy + number();
					double x2 = ox + number(), y2 = oy + number();
					x = ox + number();
					y = oy + number();
					p.curveTo(x1, y1, x2, y2, x, y);
				}
				case 'Z' -> {
					p.closePath();
					x = startX;
					y = startY;
					cmd = 0;
				}
				default -> throw new IllegalArgumentException("Unsupported path command '" + cmd + "' in: " + d);
			}
		}
		return p;
	}

	private void skipSeparators() {
		while (pos < d.length() && (Character.isWhitespace(d.charAt(pos)) || d.charAt(pos) == ',')) {
			pos++;
		}
	}

	private double number() {
		skipSeparators();
		int start = pos;
		if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) {
			pos++;
		}
		boolean dot = false;
		while (pos < d.length()) {
			char c = d.charAt(pos);
			if (Character.isDigit(c)) {
				pos++;
			} else if (c == '.' && !dot) {
				dot = true;
				pos++;
			} else if ((c == 'e' || c == 'E') && pos > start) {
				pos++;
				if (pos < d.length() && (d.charAt(pos) == '-' || d.charAt(pos) == '+')) {
					pos++;
				}
			} else {
				break;
			}
		}
		if (pos == start) {
			throw new IllegalArgumentException("Expected a number at " + start + " in: " + d);
		}
		return Double.parseDouble(d.substring(start, pos));
	}
}
