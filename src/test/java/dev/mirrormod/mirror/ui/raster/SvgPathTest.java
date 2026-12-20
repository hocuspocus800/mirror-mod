package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class SvgPathTest {
	/** Segments as "M x y", "L x y", "C x1 y1 x2 y2 x y", "Z". */
	private static List<String> segments(Path2D p) {
		List<String> out = new ArrayList<>();
		double[] c = new double[6];
		for (PathIterator it = p.getPathIterator(null); !it.isDone(); it.next()) {
			int type = it.currentSegment(c);
			out.add(switch (type) {
				case PathIterator.SEG_MOVETO -> String.format("M %s %s", n(c[0]), n(c[1]));
				case PathIterator.SEG_LINETO -> String.format("L %s %s", n(c[0]), n(c[1]));
				case PathIterator.SEG_CUBICTO -> String.format("C %s %s %s %s %s %s", n(c[0]), n(c[1]), n(c[2]), n(c[3]), n(c[4]), n(c[5]));
				case PathIterator.SEG_CLOSE -> "Z";
				default -> "?" + type;
			});
		}
		return out;
	}

	private static String n(double v) {
		return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
	}

	@Test
	void absoluteCommands() {
		assertEquals(List.of("M 4 4", "L 12 12", "M 12 4", "L 4 12"), segments(SvgPath.parse("M4 4L12 12M12 4L4 12")));
		assertEquals(List.of("M 14 2", "L 14 5.33333", "L 10.6667 5.33333"), segments(SvgPath.parse("M14 2V5.33333H10.6667")));
		assertEquals(List.of("M 1 2", "C 3 4 5 6 7 8", "L 7 1", "Z"), segments(SvgPath.parse("M1 2C3 4 5 6 7 8V1Z")));
	}

	@Test
	void relativeCommandsImplicitRepeatsAndNumberForms() {
		assertEquals(List.of("M 1 1", "L 3 1", "L 3 4", "L 2 4", "Z", "M 2 2", "L 3 3"),
				segments(SvgPath.parse("m1 1h2v3l-1 0zm1 1 1 1")));
		assertEquals(List.of("M 0.5 -0.5", "L 100 0.01"), segments(SvgPath.parse("M.5-.5L1e2,1E-2")));
		assertEquals(List.of("M 0 0", "C 1 1 2 2 3 3", "C 4 4 5 5 6 6"), segments(SvgPath.parse("M0 0C1 1 2 2 3 3 4 4 5 5 6 6")));
	}

	@Test
	void rejectsWhatFigmaDoesNotExportForStrokes() {
		assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("M0 0A1 1 0 0 1 2 2"));
		assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("M0 0Q1 1 2 2"));
		assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("4 4"));
		assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("M4"));
	}

	@Test
	void refreshArcEndsAtTheArrowheadCorner() {
		Path2D p = SvgPath.parse(Icons.REFRESH.strokes().getFirst().d());
		double[] c = new double[6];
		double[] last = null;
		for (PathIterator it = p.getPathIterator(null); !it.isDone(); it.next()) {
			int t = it.currentSegment(c);
			last = t == PathIterator.SEG_CUBICTO ? new double[] {c[4], c[5]} : new double[] {c[0], c[1]};
		}
		assertArrayEquals(new double[] {14, 5.33333}, last, 1e-9);
	}
}
