package dev.mirrormod.mirror.ui.panel;

import java.nio.ByteBuffer;
import java.util.List;

import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.raster.UiFonts;

/**
 * Pays the one-off cost of the first UI paint ahead of time, on a worker thread at client start, so the first
 * {@code /mirror} does not stall the render thread. That cost (about 165 ms cold) is global, not per painter:
 * parsing the fonts, starting Java2D's font, layout and rasterizer machinery, and the JIT. Painting a throwaway
 * panel, size badge and empty state and converting the panel to RGBA bytes touches all of it.
 *
 * <p>Pure Java (offscreen Java2D only). Safe on any thread: the painters and canvases made here are used by nothing
 * else and {@link UiFonts} is thread-safe.
 */
public final class PanelWarmup {
	/** Strings for the throwaway paint: the keys themselves, so no game language is needed. */
	private static final UiText KEYS = (key, args) -> key;

	private PanelWarmup() {
	}

	/** Paints the throwaway UI at scale {@code s}; returns how long it took, in nanoseconds. Throws if a font is broken. */
	public static long run(float s) {
		long start = System.nanoTime();
		UiFonts.ensureLoaded();
		PanelPainter panel = new PanelPainter(new PanelLayout(s), KEYS);
		PanelModel model = new PanelModel(true, PanelTarget.NONE, PanelTarget.NONE, PanelModel.ListMode.ROWS,
				List.of(new PanelModel.Row("M", "Test pattern", "Mirror")), 0, 0,
				new PanelModel.Status(PanelModel.StatusKind.LIVE, "Live", "1920 × 1080 · 30 fps"), 100, 640, 360, false);
		try (UiCanvas canvas = panel.newCanvas()) {
			panel.paint(canvas, model);
			// The RGBA conversion every UI texture upload starts with (the GPU part stays on the render thread).
			canvas.writeRgba(ByteBuffer.allocateDirect(canvas.width() * canvas.height() * 4));
		}
		BadgePainter badge = new BadgePainter(s, KEYS);
		badge.paint("640 × 360").close();
		new EmptyStatePainter(s, KEYS).paint(EmptyStatePainter.Kind.NO_SELECTION, UiScale.px(640, s), UiScale.px(360, s))
				.image().close();
		return System.nanoTime() - start;
	}
}
