package dev.mirrormod.mirror.test;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;

import com.mojang.blaze3d.systems.DeviceInfo;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.mixin.client.gametest.input.MouseHandlerAccessor;
import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.render.MirrorTexture;
import dev.mirrormod.mirror.ui.gpu.UiTexture;
import dev.mirrormod.mirror.ui.panel.PanelModel;
import dev.mirrormod.mirror.ui.screen.MirrorSettingsScreen;

/**
 * GAMETEST-ONLY MEASURING CODE, OFF BY DEFAULT. The frame rate in a quiet flat world at a 1920 × 1080 framebuffer,
 * uncapped (maxFps 260 = unlimited, vsync off, the AFK limit off), from a fixed view, with (a) the mirror off, (b) the
 * test pattern at the default 640 × 360 (3× area downscale on the capture thread), (c) the test pattern at 1280 × 720
 * (full 1920 × 1080 uploads), (c15) the same at a 15 fps capture rate (to tell a per-upload cost from a per-frame one),
 * (d) the settings screen open over (b), and the opacity slider dragged with the pointer moving (e1) every frame and
 * (e2) at 60 Hz. Each sample is {@value #DEFAULT_SAMPLE_TICKS} ticks (5 s) after {@value #SETTLE_TICKS} ticks of
 * settling; the conditions are repeated in rounds with a rotated order. Per frame, on the render thread: the frame
 * interval, the time of the level-extraction hook ({@code Mirror.onFrame}: state tick + upload), the mirror's uploads
 * ({@link MirrorTexture#uploads()}, {@link MirrorTexture#uploadNanos()}) and, with the screen open, the time of the
 * screen's extraction (which includes the panel repaint when its model changed: Java2D paint, RGBA convert, upload).
 * This measures upload and draw only: the test pattern costs nothing like a {@code PrintWindow} capture does.
 *
 * <p>The game-test harness hands control between the client, the integrated server and the test thread once per tick
 * ({@code ThreadingImpl}): the client waits there until the server has slept to its own next tick time, a fixed
 * 0..50 ms per tick that depends on the world. A real game never waits like that, so the test makes the server sprint
 * ({@code /tick sprint}: it no longer sleeps, still one server tick per client tick) and measures what wait is left
 * in every frame ({@code harness_wait_ms_per_s}); {@code net_fps} leaves it out. {@code MIRROR_PERF_SPRINT=0} turns
 * the sprint off, to show the effect.
 *
 * <p>Runs only when the environment variable {@value #ENV} is set ({@code MIRROR_PERF=1 ./gradlew runClientGameTest});
 * otherwise it returns at once and the normal suite is unchanged. Last in the entrypoint list, so the other tests run
 * as usual before it. Results: {@code mirror-perf-results.txt} and {@code mirror-perf-samples.csv} in the game
 * directory. Optional: {@code MIRROR_PERF_ROUNDS} (default 5), {@code MIRROR_PERF_SAMPLE_TICKS} (default 100).
 */
@SuppressWarnings("UnstableApiUsage")
public class MirrorPerfGameTest implements FabricClientGameTest {
	/** Set (to anything) to run this test. */
	static final String ENV = "MIRROR_PERF";
	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror/perf");
	private static final int FB_W = 1920;
	private static final int FB_H = 1080;
	private static final int DEFAULT_SAMPLE_TICKS = 100;
	private static final int SETTLE_TICKS = 40;
	/** A fixed view over the flat world: the horizon, half sky and half ground. */
	private static final float YAW = 45f;
	private static final float PITCH = 0f;
	private static final IntRect LARGE = new IntRect(24, 24, 1280, 720);

	enum Condition {
		OFF("a", "mirror off (toggle off: no capture, no upload, no draw)"),
		PATTERN_640("b", "test pattern at 640 × 360 (uploads 640 × 360, 3× area downscale)"),
		PATTERN_1280("c", "test pattern at 1280 × 720 (uploads full 1920 × 1080 frames)"),
		PATTERN_1280_15("c15", "as (c) with the capture rate at 15 fps: half the uploads"),
		SETTINGS("d", "settings screen open over (b), pointer at rest"),
		DRAG_EVERY_FRAME("e1", "settings screen, opacity slider dragged, pointer moves every frame"),
		DRAG_60HZ("e2", "settings screen, opacity slider dragged, pointer moves at 60 Hz");

		final String key;
		final String what;

		Condition(String key, String what) {
			this.key = key;
			this.what = what;
		}

		boolean screen() {
			return ordinal() >= SETTINGS.ordinal();
		}

		boolean drag() {
			return this == DRAG_EVERY_FRAME || this == DRAG_60HZ;
		}

		/** Width of the uploaded picture, 0 when the mirror is off. */
		int uploadWidth() {
			return switch (this) {
				case OFF -> 0;
				case PATTERN_1280, PATTERN_1280_15 -> 1920;
				default -> 640;
			};
		}

		/** The capture rate ({@code captureFps} in config/mirror.json). */
		int captureFps() {
			return this == PATTERN_1280_15 ? 15 : 30;
		}
	}

	/**
	 * One sample of one condition. Times in ms unless named otherwise. {@code fps} is frames over wall time;
	 * {@code waitMsPerS} is how long per second the render thread sat in the game-test harness's tick hand-off
	 * (client, server and test thread meet once per tick: {@code ThreadingImpl}), which a real game does not have;
	 * {@code netFps} leaves that wait out, and the frame-time percentiles are of the frame intervals minus it.
	 */
	record Sample(Condition condition, int round, int frames, double seconds, double fps, int ticks, double waitMsPerS,
			double netFps, double p50, double p95, double p99, double max, double rawP99, double hookMeanUs,
			double hookP99Us, long uploads, double uploadMean, double uploadPerFrame, int extracts, double extractMean,
			double extractP95, int repaints, double repaintExtractMean, double restExtractMean,
			double repaintConvertMean, double repaintUploadMean, int moves, long gcCount, long gcMillis,
			double captureFps) {
		static final String CSV_HEADER = "condition,round,frames,seconds,fps,ticks,harness_wait_ms_per_s,net_fps,"
				+ "net_frame_p50_ms,net_frame_p95_ms,net_frame_p99_ms,net_frame_max_ms,raw_frame_p99_ms,hook_mean_us,"
				+ "hook_p99_us,uploads,upload_mean_ms,upload_per_frame_ms,screen_extracts,extract_mean_ms,"
				+ "extract_p95_ms,repaints,repaint_extract_mean_ms,other_extract_mean_ms,repaint_convert_mean_ms,"
				+ "repaint_upload_mean_ms,pointer_moves,gc_count,gc_ms,capture_fps";

		String csv() {
			return String.format(Locale.ROOT, "%s,%d,%d,%.3f,%.1f,%d,%.2f,%.1f,%.3f,%.3f,%.3f,%.3f,%.3f,%.1f,%.1f,%d,"
					+ "%.4f,%.4f,%d,%.4f,%.4f,%d,%.4f,%.4f,%.4f,%.4f,%d,%d,%d,%.1f", condition.key, round, frames,
					seconds, fps, ticks, waitMsPerS, netFps, p50, p95, p99, max, rawP99, hookMeanUs, hookP99Us, uploads,
					uploadMean, uploadPerFrame, extracts, extractMean, extractP95, repaints, repaintExtractMean,
					restExtractMean, repaintConvertMean, repaintUploadMean, moves, gcCount, gcMillis, captureFps);
		}
	}

	private final List<String> report = new ArrayList<>();
	private final List<Sample> samples = new ArrayList<>();
	private Condition current;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv(ENV) == null) {
			LOGGER.info("Perf: skipped (set {}=1 to run it)", ENV);
			return;
		}
		int rounds = intEnv("MIRROR_PERF_ROUNDS", 5);
		int sampleTicks = intEnv("MIRROR_PERF_SAMPLE_TICKS", DEFAULT_SAMPLE_TICKS);
		context.waitForScreen(TitleScreen.class);
		context.getInput().resizeWindow(FB_W, FB_H);
		context.waitTicks(2);
		int[] fb = context.computeOnClient(c -> new int[] {c.getWindow().getWidth(), c.getWindow().getHeight()});
		Checks.require(fb[0] == FB_W && fb[1] == FB_H, "framebuffer 1920 × 1080, got " + fb[0] + " × " + fb[1]);
		Object[] saved = context.computeOnClient(c -> new Object[] {c.options.framerateLimit().get(),
				c.options.enableVsync().get(), c.options.inactivityFpsLimit().get()});
		context.runOnClient(c -> {
			c.options.framerateLimit().set(260); // 260 = unlimited
			c.options.enableVsync().set(false);
			// Without input the game drops to 30 fps after a minute (FramerateLimitTracker, AFK): not while measuring.
			c.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
			Probe.install();
		});
		boolean sprint = !"0".equals(System.getenv("MIRROR_PERF_SPRINT"));
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			if (sprint) {
				// The harness makes the client wait each tick until the integrated server has slept to its own next
				// tick time (a random 0..50 ms offset per world): that is not in a real game and swamps the numbers.
				// Sprinting, the server never sleeps, so it is always waiting first. The phase hand-off keeps it at one
				// server tick per client tick, so the world runs at the normal 20 ticks per second.
				world.getServer().runCommand("tick sprint 1d");
			}
			context.getInput().lookAt(YAW, PITCH);
			context.waitTicks(100); // let the new world settle (lighting, chunk meshes, JIT)
			context.runOnClient(c -> Mirror.TestHooks.useDefaultSources());
			context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
			context.runOnClient(c -> {
				state().setEnabled(true);
				state().setOpacity(100);
				state().resetMirrorRect();
			});
			Checks.require(context.computeOnClient(c -> Mirror.TestHooks.select("Test pattern")), "Test pattern selected");
			context.waitFor(c -> texture().hasPicture());
			environment(context, rounds, sampleTicks, sprint);

			Condition[] order = Condition.values();
			for (int round = 1; round <= rounds; round++) {
				for (int i = 0; i < order.length; i++) {
					Condition condition = order[(i + round - 1) % order.length];
					apply(context, condition);
					context.waitTicks(SETTLE_TICKS);
					context.runOnClient(c -> Probe.start());
					context.waitTicks(sampleTicks);
					int r = round;
					Sample sample = context.computeOnClient(c -> Probe.stop(condition, r));
					samples.add(sample);
					LOGGER.info("Perf sample: {}", sample.csv());
				}
			}
			apply(context, Condition.PATTERN_640); // ends any drag, closes the screen
			context.runOnClient(c -> {
				state().resetMirrorRect();
				state().setOpacity(100);
			});
			if (sprint) {
				world.getServer().runCommand("tick sprint stop");
			}
		} finally {
			context.runOnClient(c -> {
				Probe.motion = null;
				c.options.framerateLimit().set((Integer) saved[0]);
				c.options.enableVsync().set((Boolean) saved[1]);
				c.options.inactivityFpsLimit().set((InactivityFpsLimit) saved[2]);
			});
			summarize();
			write();
		}
	}

	private void environment(ClientGameTestContext context, int rounds, int sampleTicks, boolean sprint) {
		report.add("Mirror performance game test (MirrorPerfGameTest), " + rounds + " rounds, samples of "
				+ sampleTicks + " ticks after " + SETTLE_TICKS + " ticks of settling; integrated server "
				+ (sprint ? "sprinting (/tick sprint)" : "at its normal pace"));
		report.add(context.computeOnClient(c -> {
			DeviceInfo info = RenderSystem.getDevice().getDeviceInfo();
			long window = c.getWindow().handle();
			return String.format(Locale.ROOT, "backend %s, driver %s, device %s (%s); framebuffer %d × %d, GUI scale %d; "
					+ "render distance %d (effective %d), maxFps %d, vsync %s, inactivity limit %s, window focused %s; "
					+ "view yaw %.0f pitch %.0f; Java %s, %s %s, %d cores; capture %s",
					info.backendName(), info.driverInfo(), info.name(), info.vendorName(), c.getWindow().getWidth(),
					c.getWindow().getHeight(), c.getWindow().getGuiScale(), c.options.renderDistance().get(),
					c.options.getEffectiveRenderDistance(), c.options.framerateLimit().get(),
					c.options.enableVsync().get(), c.options.inactivityFpsLimit().get(),
					GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE, YAW, PITCH,
					System.getProperty("java.version"), System.getProperty("os.name"), System.getProperty("os.version"),
					Runtime.getRuntime().availableProcessors(), state().status());
		}));
		report.forEach(line -> LOGGER.info("Perf: {}", line));
	}

	/** Puts the game into {@code condition} from whatever the last one left. */
	private void apply(ClientGameTestContext context, Condition condition) {
		if (current != null && current.drag()) {
			context.runOnClient(c -> Probe.motion = null);
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTick();
		}
		boolean open = context.computeOnClient(c -> c.gui.screen() instanceof MirrorSettingsScreen);
		if (open && !condition.screen()) {
			context.setScreen(() -> null);
			context.waitForScreen(null);
		}
		int captureFps = condition.captureFps();
		if (context.computeOnClient(c -> Mirror.TestHooks.config().captureFps()) != captureFps) {
			// A new state over the same sources, made from the config with the other rate; the selection carries
			// over through the config and is attached again after the first listing.
			context.runOnClient(c -> {
				Mirror.TestHooks.config().setCaptureFps(captureFps);
				Mirror.TestHooks.useDefaultSources();
			});
			context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
			context.waitFor(c -> state().selected() != null || Mirror.TestHooks.select("Test pattern"));
		}
		context.runOnClient(c -> {
			state().setOpacity(100);
			if (condition == Condition.PATTERN_1280 || condition == Condition.PATTERN_1280_15) {
				state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()), LARGE);
			} else {
				state().resetMirrorRect();
			}
			state().setEnabled(condition != Condition.OFF);
		});
		if (condition != Condition.OFF) {
			int width = condition.uploadWidth();
			context.waitFor(c -> texture().hasPicture() && texture().width() == width);
		}
		context.getInput().lookAt(YAW, PITCH);
		if (condition.screen() && !open) {
			context.setScreen(MirrorSettingsScreen::new);
			context.waitForScreen(MirrorSettingsScreen.class);
		}
		if (condition.screen()) {
			// With a screen open the pointer is free: moving it does not turn the player.
			context.getInput().setCursorPos(Ui.AWAY_X, Ui.AWAY_Y);
			context.waitTick();
		}
		if (condition.drag()) {
			context.getInput().setCursorPos(Ui.sliderX(100), Ui.sliderY());
			context.waitTick();
			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTick();
			long interval = condition == Condition.DRAG_60HZ ? 1_000_000_000L / 60 : 0;
			context.runOnClient(c -> Probe.motion = new Motion(interval));
		}
		current = condition;
	}

	// ---- Results ----

	private void summarize() {
		if (samples.isEmpty()) {
			return;
		}
		report.add("");
		report.add("Medians over the rounds (per-round values in mirror-perf-samples.csv):");
		double offFps = median(of(Condition.OFF), Sample::fps);
		double offNet = median(of(Condition.OFF), Sample::netFps);
		for (Condition condition : Condition.values()) {
			List<Sample> list = of(condition);
			if (list.isEmpty()) {
				continue;
			}
			double fps = median(list, Sample::fps);
			double net = median(list, Sample::netFps);
			// Paired with the same round's mirror-off sample, so slow drift between rounds cancels out.
			double[] ratios = list.stream().mapToDouble(s -> s.fps() / roundOff(s.round(), Sample::fps)).toArray();
			double[] netRatios = list.stream().mapToDouble(s -> s.netFps() / roundOff(s.round(), Sample::netFps))
					.toArray();
			report.add(String.format(Locale.ROOT, "(%s) %s", condition.key, condition.what));
			report.add(String.format(Locale.ROOT, "    fps median %.1f (min %.1f, max %.1f; samples %s); vs (a): median "
					+ "%+.1f %%, per-round ratio median %+.1f %%", fps, min(list, Sample::fps), max(list, Sample::fps),
					join(list, Sample::fps, "%.0f"), (fps / offFps - 1) * 100, (median(ratios) - 1) * 100));
			report.add(String.format(Locale.ROOT, "    harness wait %.1f ms/s; net fps median %.1f (samples %s); vs (a): "
					+ "median %+.1f %%, per-round ratio median %+.1f %%", median(list, Sample::waitMsPerS), net,
					join(list, Sample::netFps, "%.0f"), (net / offNet - 1) * 100, (median(netRatios) - 1) * 100));
			report.add(String.format(Locale.ROOT, "    net frame time p50 %.2f ms, p95 %.2f ms, p99 %.2f ms (raw p99 "
					+ "%.2f ms); level hook (Mirror.onFrame) %.1f µs per frame (p99 %.1f µs)", median(list, Sample::p50),
					median(list, Sample::p95), median(list, Sample::p99), median(list, Sample::rawP99),
					median(list, Sample::hookMeanUs), median(list, Sample::hookP99Us)));
			if (condition != Condition.OFF) {
				report.add(String.format(Locale.ROOT, "    uploads %.0f per sample, %.3f ms each, %.4f ms per rendered "
						+ "frame (%.2f %% of the frame time); capture %.1f fps", median(list, s -> s.uploads()),
						median(list, Sample::uploadMean), median(list, Sample::uploadPerFrame),
						median(list, s -> s.uploadPerFrame() / (1000 / s.fps())) * 100, median(list, Sample::captureFps)));
			}
			if (condition.screen()) {
				report.add(String.format(Locale.ROOT, "    screen extraction %.3f ms per frame (p95 %.3f ms); %.0f "
						+ "repaints per sample (%.1f %% of frames); a repaint frame %.3f ms (RGBA convert %.3f ms, "
						+ "upload %.3f ms), the other frames %.3f ms; pointer moves %.0f",
						median(list, Sample::extractMean), median(list, Sample::extractP95),
						median(list, s -> s.repaints()), median(list, s -> 100.0 * s.repaints() / Math.max(1, s.extracts())),
						median(list, Sample::repaintExtractMean), median(list, Sample::repaintConvertMean),
						median(list, Sample::repaintUploadMean), median(list, Sample::restExtractMean),
						median(list, s -> s.moves())));
			}
		}
		if (!Probe.openHitches.isEmpty()) {
			report.add("");
			report.add("First frame of each newly opened settings screen (painters made, first panel paint), "
					+ "screen extraction: " + Probe.openHitches.stream()
							.map(n -> String.format(Locale.ROOT, "%.1f ms", n / 1e6)).toList());
		}
		report.add("");
		report.add("Raw samples:");
		report.add(Sample.CSV_HEADER);
		samples.forEach(s -> report.add(s.csv()));
		report.forEach(line -> LOGGER.info("Perf: {}", line));
	}

	private void write() {
		Path dir = FabricLoader.getInstance().getGameDir();
		try {
			Files.write(dir.resolve("mirror-perf-results.txt"), report);
			List<String> csv = new ArrayList<>();
			csv.add(Sample.CSV_HEADER);
			samples.forEach(s -> csv.add(s.csv()));
			Files.write(dir.resolve("mirror-perf-samples.csv"), csv);
			LOGGER.info("Perf results written to {}", dir.resolve("mirror-perf-results.txt").toAbsolutePath());
		} catch (IOException e) {
			throw new AssertionError("Cannot write the perf results", e);
		}
	}

	private List<Sample> of(Condition condition) {
		return samples.stream().filter(s -> s.condition() == condition).toList();
	}

	private double roundOff(int round, ToDoubleFunction<Sample> f) {
		return samples.stream().filter(s -> s.condition() == Condition.OFF && s.round() == round)
				.mapToDouble(f).findFirst().orElse(Double.NaN);
	}

	private static double median(List<Sample> list, ToDoubleFunction<Sample> f) {
		return median(list.stream().mapToDouble(f).toArray());
	}

	private static double median(double[] values) {
		if (values.length == 0) {
			return Double.NaN;
		}
		double[] v = values.clone();
		Arrays.sort(v);
		int n = v.length;
		return n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2;
	}

	private static double min(List<Sample> list, ToDoubleFunction<Sample> f) {
		return list.stream().mapToDouble(f).min().orElse(Double.NaN);
	}

	private static double max(List<Sample> list, ToDoubleFunction<Sample> f) {
		return list.stream().mapToDouble(f).max().orElse(Double.NaN);
	}

	private static String join(List<Sample> list, ToDoubleFunction<Sample> f, String format) {
		return String.join(" ", list.stream().map(s -> String.format(Locale.ROOT, format, f.applyAsDouble(s))).toList());
	}

	private static int intEnv(String name, int fallback) {
		String value = System.getenv(name);
		try {
			return value == null ? fallback : Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static MirrorState state() {
		return Mirror.get().state();
	}

	private static MirrorTexture texture() {
		return Mirror.get().texture();
	}

	// ---- Render-thread probes (all fields touched on the render thread only) ----

	/**
	 * The pointer of a slider drag: one move every {@code intervalNanos} (0: every frame) along the thumb positions of
	 * 100 → 10 → 100 %, one percent per move, so every move changes the opacity and the panel's model.
	 */
	static final class Motion {
		private final long intervalNanos;
		private long last;
		private int step;

		Motion(long intervalNanos) {
			this.intervalNanos = intervalNanos;
		}

		void maybeStep(Minecraft minecraft, long now) {
			if (intervalNanos > 0 && now - last < intervalNanos) {
				return;
			}
			last = now;
			step++;
			int phase = step % 180;
			int value = phase <= 90 ? 100 - phase : 10 + (phase - 90);
			// Into the mouse handler as GLFW would; the next frame's handleAccumulatedMovement sends mouseDragged.
			((MouseHandlerAccessor) minecraft.mouseHandler).invokeOnMove(minecraft.getWindow().handle(),
					Ui.sliderX(value), Ui.sliderY());
			Probe.moves++;
		}
	}

	/** What one open settings screen has shown, for the repaint detection. */
	private static final class ScreenProbe {
		int extracted;
		PanelModel lastModel;
		long start;
	}

	static final class Probe {
		private static final int CAP = 1 << 15;
		private static final Identifier BEFORE = Identifier.fromNamespaceAndPath("mirror-gametest", "perf_before");
		private static final Identifier AFTER = Identifier.fromNamespaceAndPath("mirror-gametest", "perf_after");
		private static final Set<MirrorSettingsScreen> TIMED = Collections.newSetFromMap(new WeakHashMap<>());
		private static boolean installed;
		private static Field panelTexture;

		static Motion motion;
		static int moves;
		static final List<Long> openHitches = new ArrayList<>();

		private static boolean recording;
		private static long hookStart;
		private static final long[] frameEnd = new long[CAP];
		private static final long[] hookNanos = new long[CAP];
		/** The harness's tick hand-off in the interval that ends at frame i (0 in frames without a tick). */
		private static final long[] waitNanos = new long[CAP];
		private static int frames;
		private static int ticks;
		/** Set by {@link #MARK} in the frame's task queue, which runs right before the harness's hand-off. */
		private static long beforeHandOff;
		private static long waitThisFrame;
		private static final Runnable MARK = () -> beforeHandOff = System.nanoTime();
		private static final long[] extractNanos = new long[CAP];
		private static final boolean[] extractRepaint = new boolean[CAP];
		private static int extracts;
		private static long repaintConvertNanos;
		private static long repaintUploadNanos;
		private static int repaintsTimed;
		private static long uploads0;
		private static long uploadNanos0;
		private static long gcCount0;
		private static long gcMillis0;

		/**
		 * Once: listeners in phases around END_EXTRACTION's default phase (where {@code Mirror.onFrame} is), and the
		 * extraction of every settings screen opened from now on.
		 */
		static void install() {
			if (installed) {
				return;
			}
			installed = true;
			Event<LevelExtractionEvents.EndExtraction> event = LevelExtractionEvents.END_EXTRACTION;
			event.addPhaseOrdering(BEFORE, Event.DEFAULT_PHASE);
			event.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER);
			event.register(BEFORE, context -> hookStart = System.nanoTime());
			event.register(AFTER, context -> frameEnd(Minecraft.getInstance()));
			// Minecraft.runTick: runAllTasks (MARK) → the harness's hand-off (only in frames with a tick) →
			// textures tick → Minecraft.tick (START_CLIENT_TICK). The gap is the hand-off (plus the tiny textures tick).
			ClientTickEvents.START_CLIENT_TICK.register(client -> {
				if (beforeHandOff != 0) {
					waitThisFrame += System.nanoTime() - beforeHandOff;
					beforeHandOff = 0;
				}
				if (recording) {
					ticks++;
				}
			});
			ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
				if (screen instanceof MirrorSettingsScreen settings && !TIMED.contains(settings)) {
					TIMED.add(settings);
					ScreenProbe probe = new ScreenProbe();
					ScreenEvents.beforeExtract(settings).register((s, g, x, y, d) -> probe.start = System.nanoTime());
					ScreenEvents.afterExtract(settings).register((s, g, x, y, d) ->
							screenExtracted(settings, probe, System.nanoTime() - probe.start));
				}
			});
			try {
				panelTexture = MirrorSettingsScreen.class.getDeclaredField("panelTexture");
				panelTexture.setAccessible(true);
			} catch (ReflectiveOperationException | RuntimeException e) {
				LOGGER.warn("Perf: the panel texture's timers are not readable ({}); convert/upload split unavailable", e.toString());
				panelTexture = null;
			}
		}

		private static void frameEnd(Minecraft minecraft) {
			long now = System.nanoTime();
			if (recording && frames < CAP) {
				frameEnd[frames] = now;
				hookNanos[frames] = now - hookStart;
				waitNanos[frames] = waitThisFrame;
				frames++;
			}
			waitThisFrame = 0;
			beforeHandOff = 0;
			minecraft.schedule(MARK);
			if (motion != null) {
				motion.maybeStep(minecraft, now);
			}
		}

		private static void screenExtracted(MirrorSettingsScreen screen, ScreenProbe probe, long nanos) {
			if (probe.extracted++ == 0) {
				openHitches.add(nanos);
			}
			PanelModel model = screen.panelModel();
			boolean repaint = model != null && !model.equals(probe.lastModel);
			probe.lastModel = model;
			if (recording && extracts < CAP) {
				extractNanos[extracts] = nanos;
				extractRepaint[extracts] = repaint;
				extracts++;
				if (repaint && panelTexture != null) {
					try {
						UiTexture texture = (UiTexture) panelTexture.get(screen);
						if (texture != null) {
							repaintConvertNanos += texture.lastConvertNanos();
							repaintUploadNanos += texture.lastUploadNanos();
							repaintsTimed++;
						}
					} catch (ReflectiveOperationException | RuntimeException e) {
						panelTexture = null;
					}
				}
			}
		}

		static void start() {
			frames = 0;
			ticks = 0;
			extracts = 0;
			moves = 0;
			repaintConvertNanos = 0;
			repaintUploadNanos = 0;
			repaintsTimed = 0;
			uploads0 = texture().uploads();
			uploadNanos0 = texture().uploadNanos();
			long[] gc = gc();
			gcCount0 = gc[0];
			gcMillis0 = gc[1];
			recording = true;
		}

		static Sample stop(Condition condition, int round) {
			recording = false;
			long uploads = texture().uploads() - uploads0;
			long uploadNanos = texture().uploadNanos() - uploadNanos0;
			long[] gc = gc();
			int n = frames;
			double seconds = n > 1 ? (frameEnd[n - 1] - frameEnd[0]) / 1e9 : Double.NaN;
			double fps = (n - 1) / seconds;
			double[] raw = new double[Math.max(0, n - 1)];
			double[] intervals = new double[Math.max(0, n - 1)];
			long wait = 0;
			for (int i = 1; i < n; i++) {
				raw[i - 1] = (frameEnd[i] - frameEnd[i - 1]) / 1e6;
				intervals[i - 1] = (frameEnd[i] - frameEnd[i - 1] - waitNanos[i]) / 1e6;
				wait += waitNanos[i];
			}
			double netFps = (n - 1) / (seconds - wait / 1e9);
			Arrays.sort(raw);
			Arrays.sort(intervals);
			double[] hook = new double[n];
			for (int i = 0; i < n; i++) {
				hook[i] = hookNanos[i] / 1e3;
			}
			double[] sortedHook = hook.clone();
			Arrays.sort(sortedHook);
			double[] extract = new double[extracts];
			double repaintSum = 0;
			double restSum = 0;
			int repaints = 0;
			for (int i = 0; i < extracts; i++) {
				extract[i] = extractNanos[i] / 1e6;
				if (extractRepaint[i]) {
					repaints++;
					repaintSum += extract[i];
				} else {
					restSum += extract[i];
				}
			}
			double extractMean = mean(extract);
			Arrays.sort(extract);
			double captureFps = state().status().fps();
			return new Sample(condition, round, n, seconds, fps, ticks, wait / 1e6 / seconds, netFps,
					pct(intervals, 50), pct(intervals, 95), pct(intervals, 99),
					intervals.length == 0 ? Double.NaN : intervals[intervals.length - 1], pct(raw, 99), mean(hook),
					pct(sortedHook, 99), uploads, uploads == 0 ? 0 : uploadNanos / 1e6 / uploads,
					n == 0 ? 0 : uploadNanos / 1e6 / n, extracts, extracts == 0 ? Double.NaN : extractMean,
					pct(extract, 95), repaints, repaints == 0 ? Double.NaN : repaintSum / repaints,
					extracts - repaints == 0 ? Double.NaN : restSum / (extracts - repaints),
					repaintsTimed == 0 ? Double.NaN : repaintConvertNanos / 1e6 / repaintsTimed,
					repaintsTimed == 0 ? Double.NaN : repaintUploadNanos / 1e6 / repaintsTimed, moves,
					gc[0] - gcCount0, gc[1] - gcMillis0, condition == Condition.OFF ? Double.NaN : captureFps);
		}

		private static long[] gc() {
			long count = 0;
			long millis = 0;
			for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
				count += Math.max(0, bean.getCollectionCount());
				millis += Math.max(0, bean.getCollectionTime());
			}
			return new long[] {count, millis};
		}

		private static double mean(double[] v) {
			if (v.length == 0) {
				return Double.NaN;
			}
			double sum = 0;
			for (double x : v) {
				sum += x;
			}
			return sum / v.length;
		}

		/** Nearest-rank percentile of sorted values. */
		private static double pct(double[] sorted, int p) {
			if (sorted.length == 0) {
				return Double.NaN;
			}
			int rank = (int) Math.ceil(p / 100.0 * sorted.length);
			return sorted[Math.min(sorted.length, Math.max(1, rank)) - 1];
		}
	}
}
