package dev.mirrormod.mirror;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.mojang.blaze3d.platform.Window;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorConfig;
import dev.mirrormod.mirror.core.MirrorGeometry;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.RectFractions;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.render.MirrorTexture;
import dev.mirrormod.mirror.ui.panel.PanelWarmup;
import dev.mirrormod.mirror.ui.screen.PreparedPanelPainter;

/**
 * The mod at run time: the saved settings, the capture sources, the daemon worker that lists windows, the
 * {@link MirrorState} and the {@link MirrorTexture}. {@link MirrorClient} creates it at client start ({@link #start}),
 * calls {@link #onFrame} once per rendered frame and {@link #stop} when the client stops.
 *
 * <p>Render thread only, except for the work it hands to its worker.
 */
public final class Mirror {
	private static final String CONFIG_FILE = "mirror.json";

	private static Mirror instance;

	private final Path configFile;
	/** The settings the state was made from and is saved into; replaced only by {@link TestHooks#restartFromFile}. */
	private MirrorConfig config;
	private final List<CaptureSource> defaultSources;
	private final ExecutorService worker;
	private final MirrorTexture texture = new MirrorTexture();
	private MirrorState state;
	private boolean stopped;
	private boolean frameFailureLogged;

	private Mirror(Path configFile, MirrorConfig config, List<CaptureSource> sources, ExecutorService worker) {
		this.configFile = configFile;
		this.config = config;
		this.defaultSources = List.copyOf(sources);
		this.worker = worker;
		this.state = new MirrorState(defaultSources, worker, config);
	}

	/**
	 * Loads {@code configDir/mirror.json} and logs what it holds ({@link #logLoaded}), resolves {@code showTestPattern}
	 * (absent: {@code developmentEnvironment}) and writes it back so the key shows in the file (not over a file it could
	 * not use, {@link MirrorConfig#fileUnusable()}), picks the sources (the test pattern first when shown, then the
	 * platform source) and queues a warm-up of the UI painters on the worker. No windows are listed here: the first
	 * listing is taken in the first world, where the saved window is re-attached ({@link MirrorState#resume()}).
	 */
	static Mirror start(Path configDir, boolean developmentEnvironment) {
		if (instance != null) {
			throw new IllegalStateException("Mirror already started");
		}
		Path file = configDir.resolve(CONFIG_FILE);
		boolean existed = Files.exists(file);
		MirrorConfig config = MirrorConfig.load(file);
		logLoaded(config, existed, developmentEnvironment);
		boolean showTestPattern = config.showTestPattern(developmentEnvironment);
		if (config.showTestPattern() == null) {
			config.setShowTestPattern(showTestPattern);
			if (!config.fileUnusable()) {
				config.save(file);
			}
		}
		List<CaptureSource> sources = new ArrayList<>(2);
		if (showTestPattern) {
			sources.add(CaptureSources.testPattern());
		}
		sources.add(CaptureSources.platform());
		ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "Mirror worker");
			thread.setDaemon(true);
			return thread;
		});
		Mirror mirror = new Mirror(file, config, sources, worker);
		worker.execute(Mirror::warmUpUi);
		instance = mirror;
		return mirror;
	}

	/**
	 * One line with the settings as loaded (no window title: the title goes to its own DEBUG line), at INFO in a
	 * development environment, where it shows what a restart restored, and at DEBUG elsewhere.
	 */
	private static void logLoaded(MirrorConfig config, boolean existed, boolean developmentEnvironment) {
		RectFractions rect = config.mirror();
		String line = String.format(Locale.ROOT,
				"Mirror: settings %s: enabled %s, opacity %d %%, mirror %s, selected window %s, test pattern %s, "
						+ "capture %d fps",
				existed ? "loaded from config/" + CONFIG_FILE : "not saved yet, defaults", config.isEnabled(),
				config.opacity(),
				rect == null ? "default" : "x " + rect.x() + ", y " + rect.y() + ", width " + rect.width()
						+ " of the screen",
				config.selectedApp() == null ? "none" : "of " + config.selectedApp(),
				config.showTestPattern() == null ? "by environment" : config.showTestPattern() ? "shown" : "hidden",
				config.captureFps());
		if (developmentEnvironment) {
			MirrorClient.LOGGER.info(line);
		} else {
			MirrorClient.LOGGER.debug(line);
		}
		if (config.selectedTitle() != null) {
			MirrorClient.LOGGER.debug("Mirror: selected window title: {}", config.selectedTitle());
		}
	}

	/** The running instance; null before {@link #start}. */
	public static Mirror get() {
		return instance;
	}

	public MirrorState state() {
		return state;
	}

	public MirrorTexture texture() {
		return texture;
	}

	/** Copies the state into the config and writes {@code config/mirror.json} (never throws). */
	public void save() {
		state.writeTo(config);
		config.save(configFile);
	}

	/**
	 * Once per rendered frame in a level, before the frame's GUI is extracted (so the HUD element and the settings screen
	 * draw this frame's picture): captures again if leaving the last world stopped it, applies listings and session
	 * changes, then uploads the newest frame at the mirror's current size. Also keeps a settings-panel painter for this
	 * framebuffer prepared on the worker ({@link PreparedPanelPainter}). A failure is logged once and the frame goes on
	 * without a new picture.
	 */
	void onFrame(Window window) {
		if (stopped) {
			return;
		}
		try {
			state.resume();
			state.tick();
			MirrorGeometry geometry = MirrorRenderer.geometry(window);
			IntRect rect = geometry == null ? null : state.mirrorRect(geometry);
			CaptureSession session = state.session();
			texture.onFrame(session, rect == null ? 0 : rect.width(), rect == null ? 0 : rect.height());
			PreparedPanelPainter.prepareFor(window.getWidth(), window.getHeight(), worker);
		} catch (RuntimeException e) {
			if (!frameFailureLogged) {
				frameFailureLogged = true;
				MirrorClient.LOGGER.warn("Mirror: updating the mirror failed; it may not show", e);
			}
		}
	}

	/**
	 * Once per client tick while no world is loaded (the title screen, or between worlds): nothing can show the mirror,
	 * so capturing stops until the next frame in a world ({@link MirrorState#suspend()}). The picture's texture is
	 * freed by that frame or at shutdown.
	 */
	void onNoWorld() {
		if (!stopped) {
			state.suspend();
		}
	}

	/** Client shutdown: saves the settings, stops capturing, frees the GPU texture and stops the worker. */
	void stop() {
		if (stopped) {
			return;
		}
		stopped = true;
		save();
		state.shutdown();
		texture.close();
		worker.shutdownNow();
	}

	private static void warmUpUi() {
		try {
			long nanos = PanelWarmup.run(1f);
			MirrorClient.LOGGER.info("Mirror: UI painters warmed up in {} ms", nanos / 1_000_000);
		} catch (RuntimeException | Error e) {
			// The settings screen reports a broken font itself when it paints; the game goes on either way.
			MirrorClient.LOGGER.warn("Mirror: UI warm-up failed", e);
		}
	}

	/**
	 * Hooks for the client game tests in {@code src/gametest} only; the mod never calls them. Render thread, after
	 * {@link #start}.
	 */
	public static final class TestHooks {
		private TestHooks() {
		}

		/** The live settings object the state was made from (and is saved into). */
		public static MirrorConfig config() {
			return instance.config;
		}

		/**
		 * Replaces the capture sources, for fake windows: the current state is saved into the config and shut down (its
		 * session closes, the picture goes away on the next frame), then a new state over {@code sources} is made from
		 * the config and starts listing.
		 */
		public static void useSources(List<CaptureSource> sources) {
			Mirror mirror = instance;
			mirror.state.writeTo(mirror.config);
			mirror.state.shutdown();
			mirror.state = new MirrorState(sources, mirror.worker, mirror.config);
			mirror.state.refresh();
		}

		/** Back to the sources picked at start. */
		public static void useDefaultSources() {
			useSources(instance.defaultSources);
		}

		/**
		 * A restart as far as the settings go: the current state is shut down without saving, the settings are read
		 * back from {@code config/mirror.json}, and a new state over {@code sources} is made from them, as
		 * {@link #start} does: it lists nothing until the next frame in a world, which lists and re-attaches the saved
		 * window, or not.
		 */
		public static void restartFromFile(List<CaptureSource> sources) {
			Mirror mirror = instance;
			mirror.state.shutdown();
			mirror.config = MirrorConfig.load(mirror.configFile);
			mirror.state = new MirrorState(sources, mirror.worker, mirror.config);
		}

		/** {@link #restartFromFile(List)} over the sources picked at start. */
		public static void restartFromFile() {
			restartFromFile(instance.defaultSources);
		}

		/** Selects the listed window with this display title; false if no such row is listed (yet). */
		public static boolean select(String displayTitle) {
			MirrorState state = instance.state;
			for (WindowInfo window : state.windows()) {
				if (window.displayTitle().equals(displayTitle)) {
					state.select(window);
					return true;
				}
			}
			return false;
		}
	}
}
