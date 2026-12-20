package dev.mirrormod.mirror.ui.panel;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * Dev tool: warm repaint cost of the panel and the small painters, offscreen on this thread (the game paints on
 * the render thread, where the cost measures the same). Run with the test runtime classpath:
 * {@code java -Djava.awt.headless=true -cp <test classpath> dev.mirrormod.mirror.ui.panel.PaintBenchmark}.
 * Each panel repaint changes the hovered row, as moving the pointer over the list does.
 */
public final class PaintBenchmark {
	private PaintBenchmark() {
	}

	public static void main(String[] args) {
		System.setProperty("java.awt.headless", "true");
		System.out.println("java " + System.getProperty("java.version") + ", " + System.getProperty("os.name") + " "
				+ System.getProperty("os.arch"));
		for (float s : new float[] {1f, 1.25f, 2f}) {
			panel(s);
		}
		others(1f);
		others(2f);
	}

	private static void panel(float s) {
		PanelLayout layout = new PanelLayout(s);
		PanelPainter painter = new PanelPainter(layout, Samples.TEXT);
		UiCanvas c = painter.newCanvas();
		ByteBuffer rgba = ByteBuffer.allocateDirect(c.width() * c.height() * 4);
		long t0 = System.nanoTime();
		painter.paint(c, Samples.settingsOpen());
		long first = System.nanoTime() - t0;
		List<PanelModel> models = List.of(Samples.settingsOpen(), Samples.settingsOpen().withHover(PanelTarget.row(1)),
				Samples.settingsOpen().withHover(PanelTarget.RESET), Samples.settingsOpen().withOpacity(57));
		for (int i = 0; i < 400; i++) {
			painter.paint(c, models.get(i % models.size()));
			c.writeRgba(rgba);
		}
		int n = 200;
		long[] paint = new long[n], convert = new long[n];
		for (int i = 0; i < n; i++) {
			long a = System.nanoTime();
			painter.paint(c, models.get(i % models.size()));
			long b = System.nanoTime();
			c.writeRgba(rgba);
			convert[i] = System.nanoTime() - b;
			paint[i] = b - a;
		}
		System.out.printf(Locale.ROOT, "panel s=%.2f texture %dx%d: first paint %.1f ms (shadow, static parts and thumb rendered once); "
				+ "warm paint %s; writeRgba %s%n", s, c.width(), c.height(), first / 1e6, stats(paint), stats(convert));
	}

	private static void others(float s) {
		BadgePainter badge = new BadgePainter(s, Samples.TEXT);
		EmptyStatePainter empty = new EmptyStatePainter(s, Samples.TEXT);
		ChromePainter chrome = new ChromePainter(s);
		int n = 200;
		long[] b = new long[n], e = new long[n], h = new long[n];
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < n; i++) {
				long t0 = System.nanoTime();
				badge.paint(badge.label(900 + i, 500 + i)).close();
				long t1 = System.nanoTime();
				empty.paint(EmptyStatePainter.Kind.NO_SELECTION, Math.round((640 + i) * s), Math.round(360 * s)).image().close();
				long t2 = System.nanoTime();
				new ChromePainter(s).handle(true);
				long t3 = System.nanoTime();
				b[i] = t1 - t0;
				e[i] = t2 - t1;
				h[i] = t3 - t2;
			}
		}
		chrome.handle(false);
		System.out.printf(Locale.ROOT, "s=%.2f size badge (new text each time) %s; empty state column (new size each "
				+ "time) %s; handle image %s%n", s, stats(b), stats(e), stats(h));
	}

	private static String stats(long[] nanos) {
		long[] v = nanos.clone();
		Arrays.sort(v);
		return String.format(Locale.ROOT, "median %.2f / p90 %.2f / max %.2f ms", v[v.length / 2] / 1e6,
				v[(int) (v.length * 0.9)] / 1e6, v[v.length - 1] / 1e6);
	}
}
