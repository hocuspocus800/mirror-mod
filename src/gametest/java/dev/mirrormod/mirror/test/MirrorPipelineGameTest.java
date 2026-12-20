package dev.mirrormod.mirror.test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;
import dev.mirrormod.mirror.pattern.PatternCheck;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;
import dev.mirrormod.mirror.render.DrawsMirror;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.render.MirrorTexture;

/**
 * The pipeline: the test pattern through capture, upload and the HUD, asserted on game screenshots at 1920 × 1080:
 * quadrant colours, orientation and alpha, a counter that changes between two screenshots, status Live with the right
 * size and rate, the drawn rectangle, opacity blending, the geometry of a larger mirror in game, F1, a screen that
 * draws the mirror itself, the toggle, chat on top, and a mirrored window that pauses and closes. Ends with a quick
 * FPS sample. Screenshots and {@code mirror-pipeline-results.txt} land in the game directory
 * ({@code build/run/clientGameTest/}).
 */
@SuppressWarnings("UnstableApiUsage")
public class MirrorPipelineGameTest implements FabricClientGameTest {
	private static final int FB_W = 1920;
	private static final int FB_H = 1080;
	/** The default mirror at 1920 × 1080: 24 from the top and left, a third of the width, 16:9. */
	private static final IntRect DEFAULT_RECT = new IntRect(24, 24, 640, 360);
	/** Largest per-channel difference accepted between a computed and a drawn colour (8-bit rounding in the GPU). */
	private static final int COLOUR_SLACK = 2;

	private final Checks checks = new Checks("Pipeline");

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitForScreen(TitleScreen.class);
		context.getInput().resizeWindow(FB_W, FB_H);
		context.waitTicks(2);
		int[] fb = context.computeOnClient(c -> new int[] {c.getWindow().getWidth(), c.getWindow().getHeight()});
		Checks.require(fb[0] == FB_W && fb[1] == FB_H, "framebuffer 1920 × 1080, got " + fb[0] + " × " + fb[1]);
		// The vignette fades towards the light level for many seconds after joining (1 % per tick) and would change
		// every pixel between screenshots; without it the test world is still, so screenshots differ only where the
		// mirror is.
		context.runOnClient(c -> c.options.vignette().set(false));
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(20);
			note(context.computeOnClient(c -> String.format(Locale.ROOT,
					"framebuffer %d × %d, GUI scale %d, backend %s", c.getWindow().getWidth(), c.getWindow().getHeight(),
					c.getWindow().getGuiScale(), RenderSystem.getDevice().getDeviceInfo().backendName())));
			pipeline(context);
		} finally {
			checks.write("mirror-pipeline-results.txt");
		}
		checks.throwIfFailed();
	}

	private void pipeline(ClientGameTestContext context) {
		// Nothing selected yet: the HUD draws nothing. This picture is "the world behind the mirror" from here on.
		// Without a saved window nothing is listed until the settings screen opens; list as it would.
		check(context.computeOnClient(c -> state().listMode() == MirrorState.ListMode.LOADING),
				"nothing listed at game start or on joining without a saved window");
		context.runOnClient(c -> state().refresh());
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		List<String> titles = context.computeOnClient(c -> state().windows().stream().map(WindowInfo::displayTitle).toList());
		check(!titles.isEmpty() && titles.getFirst().equals("Test pattern"), "the test pattern is the first row");
		check(context.computeOnClient(c -> state().selected() == null && state().isEnabled()),
				"starts with nothing selected and the toggle on");
		Shot world = shot(context, "pipeline-00-nothing-selected");

		testPattern(context, world);
		opacity(context, world);
		inGameScreen(context, world);
		hudHidden(context, world);
		screenDrawsMirror(context, world);
		toggleOff(context, world);
		chatOnTop(context);
		windowPausesAndCloses(context, world);
		performance(context);

		// The test pattern stays selected, so the client shuts down with a live session: CLIENT_STOPPING closes it,
		// frees the texture and saves it as the selection (build/run/clientGameTest/config/mirror.json).
		context.runOnClient(c -> state().resetMirrorRect());
	}

	/** Select the test pattern, wait for frames, two screenshots half a second apart. */
	private void testPattern(ClientGameTestContext context, Shot world) {
		check(context.computeOnClient(c -> Mirror.TestHooks.select("Test pattern")), "Test pattern selected");
		int waited = context.waitFor(c -> texture().hasPicture() && !Double.isNaN(state().status().fps()));
		context.waitTicks(20); // a full second for the rate meter
		note("first picture and a measured rate after " + waited + " ticks");

		MirrorStatus status = context.computeOnClient(c -> state().status());
		note(String.format(Locale.ROOT, "status %s %d × %d at %.1f fps", status.kind(), status.sourceWidth(),
				status.sourceHeight(), status.fps()));
		check(status.kind() == MirrorStatus.Kind.LIVE, "status Live");
		check(status.sourceWidth() == 1920 && status.sourceHeight() == 1080, "source size 1920 × 1080");
		check(status.fps() >= 25 && status.fps() <= 31, "capture rate 25..31 fps");
		IntRect rect = context.computeOnClient(c -> state().mirrorRect(MirrorRenderer.geometry(c.getWindow())));
		int[] picture = context.computeOnClient(c -> new int[] {texture().width(), texture().height()});
		note("mirror rect " + rect + ", picture uploaded at " + picture[0] + " × " + picture[1]);
		check(rect.equals(DEFAULT_RECT), "the default rectangle is (24, 24) 640 × 360");
		check(picture[0] == 640 && picture[1] == 360, "the capture thread shrank 1920 × 1080 by 3 to 640 × 360");

		Shot a = shot(context, "pipeline-01-pattern-a");
		context.waitTicks(10);
		Shot b = shot(context, "pipeline-02-pattern-b");
		OptionalInt counterA = verifyPattern(a);
		OptionalInt counterB = verifyPattern(b);
		check(counterA.isPresent() && counterB.isPresent() && counterA.getAsInt() != counterB.getAsInt(),
				"the counter differs between the two screenshots (" + counterA + " → " + counterB + ")");

		for (Quadrant q : Quadrant.values()) {
			int[] p = quadrantCentre(q);
			int drawn = a.rgb(p[0], p[1]);
			check(Shot.maxChannelDiff(drawn, q.rgb()) <= 1, String.format(Locale.ROOT,
					"100 %%: %s at (%d, %d) is #%06X, drawn #%06X (opaque, not blended)", q, p[0], p[1], q.rgb(), drawn));
		}
		Difference diff = Difference.of(a, world);
		note("pixels changed by the mirror: bounds " + diff.bounds() + ", " + diff.outside(DEFAULT_RECT)
				+ " outside the default rectangle");
		check(DEFAULT_RECT.equals(diff.bounds()), "drawn exactly at (24, 24)-(664, 384)");
		check(diff.outside(DEFAULT_RECT) == 0, "nothing drawn outside the rectangle");
	}

	private OptionalInt verifyPattern(Shot shot) {
		PatternCheck.Result result = PatternCheck.verifyArgb(shot.argb(), FB_W, FB_H,
				new PatternCheck.Region(DEFAULT_RECT.x(), DEFAULT_RECT.y(), DEFAULT_RECT.width(), DEFAULT_RECT.height()));
		note(shot.name() + ": " + result.describe());
		check(result.allPassed(), shot.name() + ": quadrants, orientation, alpha and counter");
		return result.counter();
	}

	/** 60 %: each quadrant is the pattern colour mixed with the world behind it. */
	private void opacity(ClientGameTestContext context, Shot world) {
		context.runOnClient(c -> state().setOpacity(60));
		Shot shot = shot(context, "pipeline-03-opacity-60");
		double a = Math.round(60 * 255 / 100f) / 255.0;
		for (Quadrant q : Quadrant.values()) {
			int[] p = quadrantCentre(q);
			int behind = world.rgb(p[0], p[1]);
			int expected = Shot.mix(q.rgb(), behind, a);
			int drawn = shot.rgb(p[0], p[1]);
			note(String.format(Locale.ROOT, "60 %%: %s at (%d, %d): pattern #%06X over #%06X → expected #%06X, drawn #%06X",
					q, p[0], p[1], q.rgb(), behind, expected, drawn));
			check(Shot.maxChannelDiff(drawn, expected) <= COLOUR_SLACK, "60 % blend of " + q);
		}
		check(DEFAULT_RECT.equals(Difference.of(shot, world).bounds()), "60 %: still exactly the default rectangle");
		context.runOnClient(c -> state().setOpacity(100));
	}

	/**
	 * A larger mirror in game: at (24, 24) 936 × 527 at 60 %, no outline, no handles. Only the geometry is compared
	 * here: the pixels that change are exactly that rectangle.
	 */
	private void inGameScreen(ClientGameTestContext context, Shot world) {
		IntRect expected = new IntRect(24, 24, 936, 527);
		context.runOnClient(c -> {
			state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()), expected);
			state().setOpacity(60);
		});
		context.waitFor(c -> texture().width() == 960); // 1920 / 936 = 2: the capture thread halves the frame
		Shot shot = shot(context, "pipeline-10-in-game-936x527-60");
		IntRect drawn = Difference.of(shot, world).bounds();
		note("in game: mirror " + context.computeOnClient(c -> state().mirrorRect(MirrorRenderer.geometry(
				c.getWindow()))) + ", picture " + context.computeOnClient(c -> texture().width() + " × " + texture().height())
				+ ", changed pixels " + drawn);
		check(expected.equals(drawn), "in game: exactly (24, 24) 936 × 527, no outline or handles");
		context.runOnClient(c -> {
			state().resetMirrorRect();
			state().setOpacity(100);
		});
		context.waitFor(c -> texture().width() == 640);
	}

	/** F1 hides the HUD and the mirror with it; capture and uploads go on. */
	private void hudHidden(ClientGameTestContext context, Shot world) {
		long before = context.computeOnClient(c -> texture().sequence());
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.gui.hud.isHidden()), "F1 hid the HUD");
		Shot shot = shot(context, "pipeline-04-f1-hud-hidden");
		long after = context.computeOnClient(c -> texture().sequence());
		int left = Difference.of(shot, world).inside(DEFAULT_RECT);
		note("F1: " + left + " pixels of the rectangle differ from the world; frame " + before + " → " + after);
		check(left == 0, "F1: nothing drawn where the mirror was");
		check(after > before, "F1: uploads go on while the HUD is hidden");
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTick();
		check(!context.computeOnClient(c -> c.gui.hud.isHidden()), "F1 again shows the HUD");
	}

	/** While a {@link DrawsMirror} screen is open the HUD copy is skipped, and uploads go on. */
	private void screenDrawsMirror(ClientGameTestContext context, Shot world) {
		context.setScreen(DrawsMirrorScreen::new);
		context.waitTick();
		long before = context.computeOnClient(c -> texture().sequence());
		Shot shot = shot(context, "pipeline-05-screen-draws-mirror");
		context.waitTicks(10);
		long after = context.computeOnClient(c -> texture().sequence());
		int left = Difference.of(shot, world).inside(DEFAULT_RECT);
		note("DrawsMirror screen open: " + left + " pixels of the rectangle differ from the world; frame "
				+ before + " → " + after);
		check(left == 0, "the HUD skips the mirror while a DrawsMirror screen is open");
		check(after > before, "uploads go on while a screen is open");
		context.setScreen(() -> null);
		context.waitTick();
	}

	/** Toggle off: the session closes, the picture goes, the screenshot is the world alone. */
	private void toggleOff(ClientGameTestContext context, Shot world) {
		context.runOnClient(c -> state().setEnabled(false));
		context.waitTicks(2);
		check(context.computeOnClient(c -> state().session() == null && !texture().hasPicture()),
				"toggle off: no session, no picture");
		Shot shot = shot(context, "pipeline-06-toggle-off");
		Difference diff = Difference.of(shot, world);
		note("toggle off: " + diff.count() + " pixels differ from the screenshot before anything was selected");
		check(diff.count() == 0, "toggle off draws nothing");
		context.runOnClient(c -> state().setEnabled(true));
		context.waitFor(c -> texture().hasPicture());
	}

	/** Chat is drawn above the mirror: chat lines over an opaque mirror change its pixels. */
	private void chatOnTop(ClientGameTestContext context) {
		// Bottom-left, so chat (lines up from about 920 px at GUI scale 4) crosses the mirror's lower quadrants.
		IntRect low = new IntRect(24, 600, 640, 360);
		context.runOnClient(c -> state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()), low));
		context.waitTicks(2);
		Shot without = shot(context, "pipeline-07a-mirror-under-chat-area");
		context.runOnClient(c -> {
			for (int i = 1; i <= 12; i++) {
				c.gui.hud.getChat().addClientSystemMessage(Component.literal("Chat line " + i + " drawn above the mirror"));
			}
		});
		context.waitTicks(2);
		Shot with = shot(context, "pipeline-07b-chat-over-mirror");
		// Only the solid lower quadrants: the counter in the middle band changes from frame to frame anyway.
		int bandBottom = low.height() - (int) Math.round(low.height() / 3.0);
		IntRect lowerQuadrants = new IntRect(low.x(), low.y() + bandBottom, low.width(), low.height() - bandBottom);
		int changed = Difference.of(with, without).inside(lowerQuadrants);
		note("chat over the mirror at " + low + ": " + changed + " pixels of its lower quadrants changed");
		check(changed > 0, "chat is drawn above the mirror");
		context.runOnClient(c -> {
			c.gui.hud.getChat().clearMessages(false);
			state().resetMirrorRect();
		});
	}

	/**
	 * A mirrored window that is minimized or fails (Paused: the last frame stays on screen, capture resumes by itself),
	 * then closes (the mirror disappears in game and the selection clears).
	 */
	private void windowPausesAndCloses(ClientGameTestContext context, Shot world) {
		FakeWindowSource fake = new FakeWindowSource(FakeWindowSource.DESIGN_SAMPLES);
		context.runOnClient(c -> Mirror.TestHooks.useSources(List.of(fake)));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		String title = "Lofi beats to build to";
		check(context.computeOnClient(c -> Mirror.TestHooks.select(title)), "fake Chrome window selected");
		context.waitFor(c -> texture().hasPicture());
		Shot live = shot(context, "pipeline-08-fake-window-live");
		int drawn = live.rgb(DEFAULT_RECT.x() + 320, DEFAULT_RECT.y() + 180);
		check(Shot.maxChannelDiff(drawn, fake.rgbOf(title)) <= 1, String.format(Locale.ROOT,
				"fake window drawn in its colour #%06X (got #%06X)", fake.rgbOf(title), drawn));

		for (FakeWindowSource.Mode mode : List.of(FakeWindowSource.Mode.MINIMIZED, FakeWindowSource.Mode.FAILED)) {
			MirrorStatus.PausedReason reason = mode == FakeWindowSource.Mode.MINIMIZED
					? MirrorStatus.PausedReason.MINIMIZED : MirrorStatus.PausedReason.CAPTURE_FAILED;
			fake.setMode(mode);
			context.waitFor(c -> state().status().kind() == MirrorStatus.Kind.PAUSED);
			MirrorStatus paused = context.computeOnClient(c -> state().status());
			Shot shot = shot(context, "pipeline-08-fake-window-paused-" + mode.name().toLowerCase(Locale.ROOT));
			int kept = shot.rgb(DEFAULT_RECT.x() + 320, DEFAULT_RECT.y() + 180);
			note("fake window " + mode + ": status " + paused.kind() + " (" + paused.pausedReason() + "), "
					+ String.format(Locale.ROOT, "mirror shows #%06X", kept));
			check(paused.pausedReason() == reason, mode + ": status Paused, " + reason);
			check(kept == drawn, mode + ": the last frame stays on screen");
			fake.setMode(FakeWindowSource.Mode.LIVE);
			context.waitFor(c -> state().status().kind() == MirrorStatus.Kind.LIVE);
		}

		fake.setMode(FakeWindowSource.Mode.CLOSED);
		context.waitFor(c -> state().frameState() == MirrorState.FrameState.WINDOW_CLOSED);
		context.waitTick();
		MirrorStatus status = context.computeOnClient(c -> state().status());
		check(status.kind() == MirrorStatus.Kind.STOPPED, "closed window: status Window closed");
		check(context.computeOnClient(c -> state().selected() == null && !texture().hasPicture()),
				"closed window: selection cleared, no picture");
		Shot closed = shot(context, "pipeline-09-fake-window-closed");
		Difference diff = Difference.of(closed, world);
		note("window closed: status " + status.kind() + ", " + diff.count() + " pixels differ from the world");
		check(diff.count() == 0, "closed window: the mirror disappears in game");

		context.runOnClient(c -> Mirror.TestHooks.useDefaultSources());
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
	}

	/**
	 * Quick sample: FPS with the mirror off and with the test pattern at the default size and at 1280 × 720 (no
	 * downscale: full 1920 × 1080 uploads), uncapped, no vsync. Rough only: the game-test harness makes the client wait
	 * for the integrated server every tick (0 to 50 ms, different per world), which these readings include. The real
	 * measurement is {@code MirrorPerfGameTest}.
	 */
	private void performance(ClientGameTestContext context) {
		context.runOnClient(c -> {
			c.options.framerateLimit().set(260); // 260 = unlimited
			c.options.enableVsync().set(false);
			state().setEnabled(false);
		});
		double off = fps(context);
		check(context.computeOnClient(c -> Mirror.TestHooks.select("Test pattern")), "Test pattern selected again");
		context.runOnClient(c -> state().setEnabled(true));
		context.waitFor(c -> texture().hasPicture());
		String small = sample(context, "test pattern 640 × 360 (uploads 640 × 360)");
		context.runOnClient(c -> state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()),
				new IntRect(24, 24, 1280, 720)));
		context.waitFor(c -> texture().width() == 1920);
		String large = sample(context, "test pattern 1280 × 720 (uploads 1920 × 1080)");
		note(String.format(Locale.ROOT, "performance: mirror off %.0f fps", off));
		note("performance: " + small);
		note("performance: " + large);
	}

	private String sample(ClientGameTestContext context, String what) {
		long[] start = context.computeOnClient(c -> new long[] {texture().uploads(), texture().uploadNanos()});
		double fps = fps(context);
		long[] end = context.computeOnClient(c -> new long[] {texture().uploads(), texture().uploadNanos()});
		long uploads = end[0] - start[0];
		return String.format(Locale.ROOT, "%s %.0f fps, %d uploads, %.3f ms per upload on the render thread", what, fps,
				uploads, uploads == 0 ? Double.NaN : (end[1] - start[1]) / 1e6 / uploads);
	}

	/** Median of four one-second FPS readings after two seconds of settling. */
	private static double fps(ClientGameTestContext context) {
		context.waitTicks(40);
		double[] readings = new double[4];
		for (int i = 0; i < readings.length; i++) {
			context.waitTicks(20);
			readings[i] = context.computeOnClient(c -> c.getFps());
		}
		Arrays.sort(readings);
		return (readings[1] + readings[2]) / 2;
	}

	// ---- Helpers ----

	private static MirrorState state() {
		return Mirror.get().state();
	}

	private static MirrorTexture texture() {
		return Mirror.get().texture();
	}

	/** The middle of a quadrant's solid part, in screen pixels, for the default rectangle. */
	private static int[] quadrantCentre(Quadrant q) {
		boolean left = q == Quadrant.TOP_LEFT || q == Quadrant.BOTTOM_LEFT;
		boolean top = q == Quadrant.TOP_LEFT || q == Quadrant.TOP_RIGHT;
		int w = DEFAULT_RECT.width();
		int h = DEFAULT_RECT.height();
		int bandTop = (int) Math.round(h / 3.0);
		return new int[] {DEFAULT_RECT.x() + (left ? w / 4 : 3 * w / 4),
				DEFAULT_RECT.y() + (top ? bandTop / 2 : h - bandTop / 2)};
	}

	private Shot shot(ClientGameTestContext context, String name) {
		Shot shot = Shot.take(context, name);
		Checks.require(shot.width() == FB_W && shot.height() == FB_H, name + " is " + shot.width() + " × " + shot.height());
		return shot;
	}

	private void check(boolean condition, String what) {
		checks.check(condition, what);
	}

	private void note(String line) {
		checks.note(line);
	}

	/** A screen that draws the mirror itself (here: nothing at all), like the settings screen. */
	private static final class DrawsMirrorScreen extends Screen implements DrawsMirror {
		DrawsMirrorScreen() {
			super(Component.literal("Draws the mirror"));
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}

		@Override
		public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			// No blur, dim or menu background, so the world shows as it is.
		}
	}
}
