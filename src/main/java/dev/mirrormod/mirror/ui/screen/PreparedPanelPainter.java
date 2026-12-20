package dev.mirrormod.mirror.ui.screen;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.locale.Language;

import dev.mirrormod.mirror.MirrorClient;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.PanelLayout;
import dev.mirrormod.mirror.ui.panel.PanelPainter;

/**
 * A settings-panel painter made ready before the settings screen needs it, so opening {@code /mirror} does not
 * render the panel's shadow and static parts on the render thread (a new painter's first paint is 13 to 21 ms at UI
 * scale 1 on the Mac; with this, the screen's first frame took 12 ms instead of 22 at the first open of a session and
 * 2 to 4 ms instead of about 10 after that).
 *
 * <p>{@link #prepareFor} runs every frame in a world: when the framebuffer's UI scale or the game language differs
 * from what it last asked for, the worker makes a {@link PanelPainter} for them and {@link PanelPainter#prepare()
 * prepares} it (offscreen Java2D only; the GPU texture is still made and uploaded by the screen on the render
 * thread). The screen {@link #take takes} it when it opens and {@link #giveBack gives it back} when it closes, so the
 * next screen at that scale reuses it. A painter belongs to one thread at a time: the worker until it publishes it,
 * then whoever took it; it passes between threads through an {@link AtomicReference}.
 *
 * <p>The language is part of the key because a painter keeps the static strings it rendered: a resource reload makes
 * a new {@link Language} instance, and a painter of the old one is not used again.
 */
public final class PreparedPanelPainter {
	private record Entry(float scale, Language language, PanelPainter painter) {
	}

	/** The painter ready to be taken; written by the worker and the render thread. */
	private static final AtomicReference<Entry> READY = new AtomicReference<>();
	/** The newest request; a worker task that is not the newest when it starts does nothing. */
	private static final AtomicInteger LATEST = new AtomicInteger();

	// Render thread only: what was asked for last.
	private static float requestedScale = -1f;
	private static Language requestedLanguage;
	/** Worker only. */
	private static boolean failureLogged;

	private PreparedPanelPainter() {
	}

	/**
	 * Render thread, once per frame: if the UI scale of a {@code width} x {@code height} framebuffer or the game
	 * language changed since the last call that asked, prepares a painter for them on {@code worker}.
	 */
	public static void prepareFor(int width, int height, Executor worker) {
		if (width <= 0 || height <= 0) {
			return;
		}
		float s = UiScale.forFramebuffer(width, height);
		Language language = Language.getInstance();
		if (s == requestedScale && language == requestedLanguage) {
			return;
		}
		requestedScale = s;
		requestedLanguage = language;
		int request = LATEST.incrementAndGet();
		try {
			worker.execute(() -> prepare(request, s, language));
		} catch (RejectedExecutionException e) {
			// The client is stopping.
		}
	}

	/** Worker thread. */
	private static void prepare(int request, float s, Language language) {
		if (request != LATEST.get()) {
			return; // a newer request (the window is being resized) makes this one useless
		}
		try {
			PanelPainter painter = new PanelPainter(new PanelLayout(s), MirrorSettingsScreen.TEXT);
			painter.prepare();
			READY.set(new Entry(s, language, painter));
		} catch (RuntimeException | Error e) {
			// The screen makes its own painter on the render thread and reports a broken drawing path itself.
			if (!failureLogged) {
				failureLogged = true;
				MirrorClient.LOGGER.warn("Mirror: preparing the settings panel failed", e);
			}
		}
	}

	/**
	 * Render thread: the painter prepared for UI scale {@code s} and the current language, or null (none yet, or for
	 * another scale). The caller owns it from now on.
	 */
	public static PanelPainter take(float s) {
		Entry entry = READY.get();
		if (entry != null && entry.scale() == s && entry.language() == Language.getInstance()
				&& READY.compareAndSet(entry, null)) {
			return entry.painter();
		}
		return null;
	}

	/**
	 * Render thread: a painter the closing screen no longer uses, kept for the next screen, unless the worker has
	 * already prepared another one (for a newer scale).
	 */
	public static void giveBack(PanelPainter painter) {
		READY.compareAndSet(null, new Entry(painter.layout().scale(), Language.getInstance(), painter));
	}
}
