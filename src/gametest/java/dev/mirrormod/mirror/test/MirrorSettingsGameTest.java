package dev.mirrormod.mirror.test;

import static dev.mirrormod.mirror.test.Ui.AWAY_X;
import static dev.mirrormod.mirror.test.Ui.AWAY_Y;
import static dev.mirrormod.mirror.test.Ui.DEFAULT_MIRROR;
import static dev.mirrormod.mirror.test.Ui.PANEL;
import static dev.mirrormod.mirror.test.Ui.click;
import static dev.mirrormod.mirror.test.Ui.drag;
import static dev.mirrormod.mirror.test.Ui.mirrorRect;
import static dev.mirrormod.mirror.test.Ui.pointer;
import static dev.mirrormod.mirror.test.Ui.rowX;
import static dev.mirrormod.mirror.test.Ui.rowY;
import static dev.mirrormod.mirror.test.Ui.savedConfig;
import static dev.mirrormod.mirror.test.Ui.screen;
import static dev.mirrormod.mirror.test.Ui.sliderX;
import static dev.mirrormod.mirror.test.Ui.sliderY;
import static dev.mirrormod.mirror.test.Ui.state;
import static dev.mirrormod.mirror.test.Ui.texture;

import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.language.I18n;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.MirrorClient;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;
import dev.mirrormod.mirror.pattern.PatternCheck;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.PanelLayout;
import dev.mirrormod.mirror.ui.panel.PanelModel;
import dev.mirrormod.mirror.ui.panel.PanelPainter;
import dev.mirrormod.mirror.ui.panel.PanelTarget;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.screen.MirrorSettingsScreen;

/**
 * The settings screen at 1920 × 1080, with sample windows as fake windows ({@link FakeWindowSource#SETTINGS_SAMPLES};
 * Chrome shows the test pattern at a reported 30 fps).
 *
 * <ul>
 *   <li>{@code /mirror} typed into chat opens it, it stays open, and the game keeps running behind it.</li>
 *   <li>Screenshots with no window selected, with Chrome selected by a click (the pointer over row 4), of the list
 *       states "No windows found" and "Not available on this system" (the real sources on this Mac with the test
 *       pattern hidden), and of the screen at GUI Scale 1 and 4. In them the panel's opaque pixels are checked
 *       against the same panel painted offscreen (the GPU path must not change a pixel), and the chrome, the empty
 *       state and the picture against the colours they must have.</li>
 *   <li>Every control through real mouse input: rows (also scrolled and where the panel lies over the mirror), the
 *       wheel, refresh, the toggle (nothing of the mirror drawn, config saved), the opacity slider (click and live
 *       drag), the Size readout, reset, dragging the header (stays on screen, back at its spot on reopening),
 *       clicks on empty space, the close button (config saved) and Esc.</li>
 * </ul>
 * Results go to {@code mirror-settings-results.txt} in the game directory. Ends with the test pattern selected and
 * no screen open.
 */
@SuppressWarnings("UnstableApiUsage")
public class MirrorSettingsGameTest implements FabricClientGameTest {
	private static final int FB_W = 1920;
	private static final int FB_H = 1080;
	/** The default mirror with its chrome: the shadow line 3 px out, the handles 8 px out, and 3 px to spare. */
	private static final IntRect FRAME_AREA = new IntRect(13, 13, 662, 382);
	private static final int COLOUR_SLACK = 2;

	private final Checks checks = new Checks("Settings");
	/** The first extraction of the next settings screen to open, in nanoseconds; -1 until it happened. */
	private static volatile long firstFrameNanos = -1;
	private static volatile boolean timeNextScreen;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitForScreen(TitleScreen.class);
		context.getInput().resizeWindow(FB_W, FB_H);
		context.waitTicks(2);
		int[] fb = context.computeOnClient(c -> new int[] {c.getWindow().getWidth(), c.getWindow().getHeight()});
		Checks.require(fb[0] == FB_W && fb[1] == FB_H, "framebuffer 1920 × 1080, got " + fb[0] + " × " + fb[1]);
		context.runOnClient(c -> c.options.vignette().set(false)); // see MirrorPipelineGameTest
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(20);
			checks.note(context.computeOnClient(c -> String.format(Locale.ROOT,
					"framebuffer %d × %d, GUI scale %d, UI scale %s, backend %s", c.getWindow().getWidth(),
					c.getWindow().getHeight(), c.getWindow().getGuiScale(), UiScale.forFramebuffer(FB_W, FB_H),
					RenderSystem.getDevice().getDeviceInfo().backendName())));
			settings(context);
		}
		try {
			queuedWithoutAWorld(context);
		} finally {
			checks.write("mirror-settings-results.txt");
		}
		checks.throwIfFailed();
	}

	private void settings(ClientGameTestContext context) {
		FakeWindowSource fake = new FakeWindowSource(FakeWindowSource.SETTINGS_SAMPLES);
		fake.reportFps(30);
		context.runOnClient(c -> {
			Mirror.TestHooks.useSources(List.of(fake));
			state().resetMirrorRect();
			state().setOpacity(100);
			state().setEnabled(true);
		});
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		Checks.require(context.computeOnClient(c -> state().selected() == null), "nothing selected at the start");
		pointer(context, AWAY_X, AWAY_Y);
		Shot world = shot(context, "settings-00-world");

		openThroughChat(context, fake);
		paintCost(context);
		noWindowSelected(context, world);
		settingsOpen(context);
		guiScales(context);
		resizeWhileOpen(context);
		listMessages(context, fake);
		emptySpaceAndRefresh(context, fake);
		wheel(context);
		toggle(context, world);
		opacity(context, world);
		sizeAndReset(context);
		dragAndOverlap(context);
		closeAndReopen(context);

		context.runOnClient(c -> {
			state().setOpacity(100);
			state().resetMirrorRect();
			Mirror.TestHooks.useDefaultSources();
		});
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		// As the pipeline test left it: the client shuts down with a live session.
		check(context.computeOnClient(c -> Mirror.TestHooks.select("Test pattern")), "Test pattern selected at the end");
	}

	/** {@code /mirror} opens the settings screen; it must survive the chat screen closing, and not pause the game. */
	private void openThroughChat(ClientGameTestContext context, FakeWindowSource fake) {
		int listings = fake.listings();
		timeFirstFrameOfTheNextScreen();
		context.setScreen(() -> new ChatScreen("", false));
		context.getInput().typeChars("/mirror");
		context.getInput().pressKey(GLFW.GLFW_KEY_ENTER);
		context.waitForScreen(MirrorSettingsScreen.class);
		long before = context.computeOnClient(c -> c.level.getGameTime());
		context.waitTicks(5);
		long after = context.computeOnClient(c -> c.level.getGameTime());
		check(context.computeOnClient(c -> c.gui.screen() instanceof MirrorSettingsScreen),
				"/mirror typed into chat opens the settings screen and it is still open 5 ticks later");
		check(!context.computeOnClient(c -> c.isPaused() || c.gui.isPausing()), "the screen does not pause the game");
		check(after > before, "the game runs behind it (game time " + before + " → " + after + ")");
		check(fake.listings() > listings, "opening lists the windows again (" + listings + " → " + fake.listings() + ")");
		check(PANEL.equals(screen(context).panelRect()), "the panel opens at (1536, 252) 360 × 575: "
				+ screen(context).panelRect());
		check(screen(context).painterPrepared(), "the panel painter was prepared on the worker before /mirror");
		checks.note(String.format(Locale.ROOT, "the screen's first frame: %.1f ms of extraction on the render thread",
				firstFrameNanos / 1e6));
	}

	/** Times the first extraction of the next settings screen (Fabric's screen events cannot be unregistered). */
	private static void timeFirstFrameOfTheNextScreen() {
		firstFrameNanos = -1;
		if (!timeNextScreen) {
			ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
				if (timeNextScreen && screen instanceof MirrorSettingsScreen) {
					timeNextScreen = false;
					long[] start = new long[1];
					ScreenEvents.beforeExtract(screen).register((s, g, x, y, d) -> start[0] = System.nanoTime());
					ScreenEvents.afterExtract(screen).register((s, g, x, y, d) -> {
						if (firstFrameNanos < 0) {
							firstFrameNanos = System.nanoTime() - start[0];
						}
					});
				}
			});
		}
		timeNextScreen = true;
	}

	/**
	 * A {@code /mirror} queued for the next tick while the world goes away (a kick, a lost connection) is dropped: the
	 * settings screen never covers the title or disconnect screen.
	 */
	private void queuedWithoutAWorld(ClientGameTestContext context) {
		context.waitForScreen(TitleScreen.class);
		context.runOnClient(c -> MirrorClient.openNextTick(MirrorSettingsScreen::new));
		context.waitTicks(3);
		check(context.computeOnClient(c -> c.gui.screen() instanceof TitleScreen),
				"a settings screen queued with no world loaded is not opened (the title screen stays)");
	}

	/**
	 * What a panel paint costs on the render thread, for the report: a new painter's first paint (it renders the
	 * shadow and the static parts once) and a repaint (a hover change). The UI warm-up at client start has already
	 * paid the one-off Java2D and font start-up.
	 */
	private void paintCost(ClientGameTestContext context) {
		checks.note("panel paint on the render thread: " + context.computeOnClient(c -> {
			PanelModel model = ((MirrorSettingsScreen) c.gui.screen()).panelModel();
			PanelPainter painter = new PanelPainter(new PanelLayout(UiScale.forFramebuffer(FB_W, FB_H)), I18n::get);
			PanelPainter prepared = new PanelPainter(new PanelLayout(UiScale.forFramebuffer(FB_W, FB_H)), I18n::get);
			prepared.prepare(); // what the worker does ahead of /mirror
			try (UiCanvas canvas = painter.newCanvas()) {
				long t0 = System.nanoTime();
				painter.paint(canvas, model);
				long t1 = System.nanoTime();
				painter.paint(canvas, model.withHover(PanelTarget.row(1)));
				long t2 = System.nanoTime();
				prepared.paint(canvas, model);
				long t3 = System.nanoTime();
				return String.format(Locale.ROOT, "a new painter's first paint %.1f ms, repaint %.2f ms; a prepared "
						+ "painter's first paint %.2f ms", (t1 - t0) / 1e6, (t2 - t1) / 1e6, (t3 - t2) / 1e6);
			}
		}));
	}

	/** No window selected: no row selected, Not mirroring, the frame's empty state. */
	private void noWindowSelected(ClientGameTestContext context, Shot world) {
		pointer(context, AWAY_X, AWAY_Y);
		PanelModel model = screen(context).panelModel();
		check(model.listMode() == PanelModel.ListMode.ROWS && model.rows().size() == 7 && model.selected() == -1
				&& model.hover().equals(PanelTarget.NONE), "nothing selected: seven rows, none selected or hovered");
		check(model.status().kind() == PanelModel.StatusKind.IDLE && model.status().label().equals("Not mirroring"),
				"nothing selected: status Not mirroring");
		check(context.computeOnClient(c -> state().frameState() == MirrorState.FrameState.NO_SELECTION),
				"nothing selected: the frame shows No window selected");
		Shot shot = shot(context, "settings-03-no-window-selected");
		panelMatchesOffscreen(context, shot);
		chrome(shot, world, DEFAULT_MIRROR);
		// The 82 % empty-state fill over the world, away from its text.
		int behind = world.rgb(40, 300);
		int fill = Tokens.COLOR_EMPTY_STATE_FILL;
		int expected = Shot.mix(fill & 0xFFFFFF, behind, (fill >>> 24) / 255.0);
		check(Shot.maxChannelDiff(shot.rgb(40, 300), expected) <= COLOUR_SLACK, String.format(Locale.ROOT,
				"nothing selected: empty-state fill #14171C at 82 %% over the world: expected #%06X, drawn #%06X",
				expected, shot.rgb(40, 300)));
	}

	/** A window selected: Chrome picked by a click, Live 1920 × 1080 · 30 fps, the pointer over row 4. */
	private void settingsOpen(ClientGameTestContext context) {
		click(context, rowX(), rowY(0));
		context.waitFor(c -> texture().hasPicture() && texture().width() == 640 && state().status().fps() == 30);
		check(context.computeOnClient(c -> state().selected() != null
				&& state().selected().displayTitle().equals("Lofi beats to build to")),
				"Chrome selected: a click on row 1 selects it");
		pointer(context, rowX(), rowY(3));
		PanelModel model = screen(context).panelModel();
		check(model.selected() == 0 && model.hover().isRow(3), "Chrome selected: row 1 selected, row 4 hovered");
		check(model.status().equals(new PanelModel.Status(PanelModel.StatusKind.LIVE, "Live", "1920 × 1080 · 30 fps")),
				"Chrome selected: status Live, 1920 × 1080 · 30 fps: " + model.status());
		check(model.opacity() == 100 && model.sizeWidth() == 640 && model.sizeHeight() == 360 && model.mirrorEnabled(),
				"Chrome selected: toggle on, opacity 100 %, size 640 × 360");
		Shot shot = shot(context, "settings-01-settings-open");
		panelMatchesOffscreen(context, shot);
		PatternCheck.Result pattern = PatternCheck.verifyArgb(shot.argb(), FB_W, FB_H, new PatternCheck.Region(
				DEFAULT_MIRROR.x(), DEFAULT_MIRROR.y(), DEFAULT_MIRROR.width(), DEFAULT_MIRROR.height()));
		checks.note("Chrome selected, picture: " + pattern.describe());
		check(pattern.allPassed(),
				"Chrome selected: the screen draws the picture at (24, 24) 640 × 360, right way up, opaque");
		chromeOutline(shot, DEFAULT_MIRROR);
	}

	/** The Mirror UI is the same size and equally sharp at GUI Scale 1 and 4. */
	private void guiScales(ClientGameTestContext context) {
		context.runOnClient(c -> state().deselect()); // nothing selected: nothing in the frame changes between frames
		pointer(context, AWAY_X, AWAY_Y);
		int auto = context.computeOnClient(c -> c.options.guiScale().get());
		Shot one = shotAtGuiScale(context, 1);
		Shot four = shotAtGuiScale(context, 4);
		context.runOnClient(c -> c.options.guiScale().set(auto));
		context.waitTicks(2);
		Difference diff = Difference.of(one, four);
		IntRect panelTexture = new IntRect(PANEL.x() - 60, PANEL.y() - 44, 480, 695);
		checks.note("GUI Scale 1 vs 4: " + diff.count() + " pixels differ in the whole screenshot (the vanilla HUD), "
				+ "bounds " + diff.bounds() + "; " + diff.inside(panelTexture) + " in the panel with its shadow "
				+ panelTexture + ", " + diff.inside(FRAME_AREA) + " in the frame " + FRAME_AREA);
		check(diff.inside(panelTexture) == 0, "GUI Scale 1 and 4: the panel and its shadow are identical");
		check(diff.inside(FRAME_AREA) == 0, "GUI Scale 1 and 4: the frame, chrome and empty state are identical");
	}

	private Shot shotAtGuiScale(ClientGameTestContext context, int guiScale) {
		context.runOnClient(c -> c.options.guiScale().set(guiScale));
		context.waitTicks(2);
		check(context.computeOnClient(c -> c.getWindow().getGuiScale()) == guiScale, "GUI Scale " + guiScale + " applied");
		return shot(context, "settings-04-gui-scale-" + guiScale);
	}

	/**
	 * Other window sizes while the screen is open: 2560 × 1440 (UI scale 1.25, 1440 / 1080 rounded to a quarter) and
	 * the game's default 854 × 480 (below 1, so the panel fits): each time the layout and the painters are rebuilt and
	 * the panel goes to its default spot for that size; back at 1920 × 1080 likewise.
	 */
	private void resizeWhileOpen(ClientGameTestContext context) {
		context.getInput().resizeWindow(2560, 1440);
		context.waitTicks(2);
		IntRect big = screen(context).panelRect();
		check(new IntRect(2560 - 30 - 450, (1440 - 719) / 2, 450, 719).equals(big),
				"2560 × 1440: the panel is 450 × 719 (s = 1.25), 30 from the right, centred: " + big);
		Shot shot = Shot.take(context, "settings-11-2560x1440");
		check(shot.width() == 2560 && shot.height() == 1440, "2560 × 1440 screenshot");
		panelMatchesOffscreen(context, shot);
		chromeOutline(shot, context.computeOnClient(c -> state().mirrorRect(MirrorRenderer.geometry(c.getWindow()))));

		// The game's default window: the panel and its 24 margins only fit below UI scale 1 (480 / 623).
		context.getInput().resizeWindow(854, 480);
		context.waitTicks(2);
		float s = UiScale.forFramebuffer(854, 480);
		int w = UiScale.px(360, s);
		int h = UiScale.px(575, s);
		IntRect small = screen(context).panelRect();
		check(new IntRect(854 - UiScale.px(24, s) - w, (480 - h) / 2, w, h).equals(small) && small.y() >= 0,
				"854 × 480: the panel is " + w + " × " + h + " (s = " + s + "), on screen with its margins: " + small);
		Shot tiny = Shot.take(context, "settings-12-854x480");
		panelMatchesOffscreen(context, tiny, 100_000);
		context.getInput().resizeWindow(FB_W, FB_H);
		context.waitTicks(2);
		check(PANEL.equals(screen(context).panelRect()), "back at 1920 × 1080: the panel at (1536, 252) again");
	}

	/** The two messages that replace the list, and their status lines. */
	private void listMessages(ClientGameTestContext context, FakeWindowSource fake) {
		context.runOnClient(c -> Mirror.TestHooks.useSources(List.of(new FakeWindowSource(List.of()))));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.NO_WINDOWS);
		context.waitTicks(2);
		PanelModel noWindows = screen(context).panelModel();
		check(noWindows.listMode() == PanelModel.ListMode.NO_WINDOWS
				&& noWindows.status().label().equals("Not mirroring"), "no windows: No windows found, Not mirroring");
		panelMatchesOffscreen(context, shot(context, "settings-05-no-windows-found"));

		// What this Mac really shows with the test pattern hidden: the platform source alone, which is unavailable.
		context.runOnClient(c -> Mirror.TestHooks.useSources(List.of(CaptureSources.platform())));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.UNAVAILABLE);
		context.waitTicks(2);
		PanelModel unavailable = screen(context).panelModel();
		check(unavailable.listMode() == PanelModel.ListMode.UNAVAILABLE
				&& unavailable.status().kind() == PanelModel.StatusKind.UNAVAILABLE
				&& unavailable.status().label().equals("Not available"),
				"no capture source: Not available on this system, status Not available");
		panelMatchesOffscreen(context, shot(context, "settings-06-not-available"));

		context.runOnClient(c -> Mirror.TestHooks.useSources(List.of(fake)));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
	}

	/** Clicks on empty space or on the panel's background change nothing; refresh lists again. */
	private void emptySpaceAndRefresh(ClientGameTestContext context, FakeWindowSource fake) {
		String before = describe(context);
		click(context, AWAY_X, AWAY_Y);
		click(context, PANEL.x() + 100, PANEL.y() + 366); // between the status line and OPACITY
		boolean open = context.computeOnClient(c -> c.gui.screen() instanceof MirrorSettingsScreen);
		check(open && describe(context).equals(before),
				"clicks on empty space and on the panel's background do nothing (" + before + ")");
		int listings = fake.listings();
		click(context, PANEL.x() + 329, PANEL.y() + 84);
		context.waitFor(c -> fake.listings() > listings);
		check(fake.listings() > listings, "the refresh button lists the windows again");
	}

	/** Seven rows: the wheel scrolls one row per notch, within 0..2 rows; clicks hit the scrolled rows. */
	private void wheel(ClientGameTestContext context) {
		pointer(context, rowX(), rowY(2));
		context.getInput().scroll(-1);
		context.waitTicks(2);
		check(screen(context).scrollOffset() == 44,
				"one wheel notch scrolls one row (44 px): " + screen(context).scrollOffset());
		Shot scrolled = shot(context, "settings-07-list-scrolled");
		panelMatchesOffscreen(context, scrolled);
		click(context, rowX(), rowY(0));
		check(context.computeOnClient(c -> state().selected() != null
				&& state().selected().displayTitle().equals("#general | Builders Guild")),
				"scrolled by one row, the top row is row 2 (Discord) and a click selects it");
		context.getInput().scroll(-5);
		context.waitTicks(2);
		check(screen(context).scrollOffset() == 88,
				"the list scrolls no further than its last row: " + screen(context).scrollOffset());
		context.getInput().scroll(10);
		context.waitTicks(2);
		check(screen(context).scrollOffset() == 0, "and back to the top: " + screen(context).scrollOffset());
		pointer(context, sliderX(50), sliderY());
		context.getInput().scroll(-1);
		context.waitTicks(2);
		check(screen(context).scrollOffset() == 0, "the wheel outside the list does not scroll it");
		context.runOnClient(c -> state().deselect());
	}

	/** The toggle hides the mirror in settings, stops capturing and saves the config; on again brings it back. */
	private void toggle(ClientGameTestContext context, Shot world) {
		click(context, rowX(), rowY(0));
		context.waitFor(c -> texture().hasPicture());
		Ui.clickToggle(context);
		context.waitTicks(2);
		check(context.computeOnClient(c -> !state().isEnabled() && state().session() == null && !texture().hasPicture()
				&& state().selected() != null), "toggle off: not capturing, no picture, the selection kept");
		check(!screen(context).panelModel().mirrorEnabled(), "toggle off: drawn off");
		check(!savedConfig().get("enabled").getAsBoolean(), "toggle off: saved to config/mirror.json at once");
		Shot off = shot(context, "settings-08-toggle-off");
		int drawn = Difference.of(off, world).inside(FRAME_AREA);
		checks.note("toggle off: " + drawn + " pixels of the frame area differ from the world");
		check(drawn == 0, "toggle off: nothing of the mirror is drawn (no picture, chrome or empty state)");
		panelMatchesOffscreen(context, off);
		Ui.clickToggle(context);
		context.waitFor(c -> texture().hasPicture());
		check(context.computeOnClient(c -> state().isEnabled() && state().session() != null), "toggle on: capturing again");
		check(savedConfig().get("enabled").getAsBoolean(), "toggle on: saved");
	}

	/** A click on the track jumps to that value; dragging applies the value live, clamped to 10..100. */
	private void opacity(ClientGameTestContext context, Shot world) {
		click(context, sliderX(60), sliderY());
		check(context.computeOnClient(c -> state().opacity()) == 60, "a click on the slider track jumps to 60 %: "
				+ context.computeOnClient(c -> state().opacity()));
		Shot shot = shot(context, "settings-09-opacity-60");
		int[] p = {DEFAULT_MIRROR.x() + 160, DEFAULT_MIRROR.y() + 60}; // the middle of the top-left quadrant
		int expected = Shot.mix(Quadrant.TOP_LEFT.rgb(), world.rgb(p[0], p[1]), 153 / 255.0);
		check(Shot.maxChannelDiff(shot.rgb(p[0], p[1]), expected) <= COLOUR_SLACK, String.format(Locale.ROOT,
				"60 %%: the picture is drawn at its real opacity: expected #%06X, drawn #%06X", expected,
				shot.rgb(p[0], p[1])));
		check(screen(context).panelModel().opacity() == 60, "60 %: the readout follows");

		context.getInput().setCursorPos(sliderX(60), sliderY());
		context.waitTick();
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
		context.getInput().setCursorPos(FB_W - 10, sliderY());
		context.waitTicks(2);
		int dragged = context.computeOnClient(c -> state().opacity());
		context.getInput().setCursorPos(PANEL.x() - 100, sliderY());
		context.waitTicks(2);
		int draggedLeft = context.computeOnClient(c -> state().opacity());
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
		check(dragged == 100 && draggedLeft == 10, "dragging the thumb applies the value live, clamped: right "
				+ dragged + ", left " + draggedLeft);
		click(context, sliderX(100), sliderY());
		check(context.computeOnClient(c -> state().opacity()) == 100, "back to 100 %");
	}

	/** The Size readout is the mirror's size in physical pixels; reset acts when released over it. */
	private void sizeAndReset(ClientGameTestContext context) {
		IntRect large = new IntRect(24, 24, 936, 527);
		context.runOnClient(c -> state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()), large));
		context.waitTicks(2);
		PanelModel model = screen(context).panelModel();
		check(model.sizeWidth() == 936 && model.sizeHeight() == 527, "Size reads 936 × 527 for a 936 × 527 mirror");
		double resetX = PANEL.x() + 180;
		double resetY = PANEL.y() + 494;
		context.getInput().setCursorPos(resetX, resetY);
		context.waitTick();
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		check(screen(context).panelModel().pressed().equals(PanelTarget.RESET), "reset shows pressed while held");
		context.getInput().setCursorPos(AWAY_X, AWAY_Y);
		context.waitTick();
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
		check(mirrorRect(context).width() == 936, "released away from reset: nothing is reset");
		click(context, resetX, resetY);
		check(DEFAULT_MIRROR.equals(mirrorRect(context)), "Reset position and size: back to (24, 24) 640 × 360: "
				+ mirrorRect(context));
		check(screen(context).panelModel().sizeWidth() == 640, "Size reads 640 × 360 again");
	}

	/** The header drags the panel and keeps it on screen; where it lies over the mirror it is on top and takes clicks. */
	private void dragAndOverlap(ClientGameTestContext context) {
		drag(context, PANEL.x() + 100, PANEL.y() + 29, PANEL.x() - 500, PANEL.y() + 59);
		check(new IntRect(PANEL.x() - 600, PANEL.y() + 30, 360, 575).equals(screen(context).panelRect()),
				"dragging the header moves the panel with the pointer: " + screen(context).panelRect());
		IntRect at = screen(context).panelRect();
		drag(context, at.x() + 100, at.y() + 29, 5000, 5000);
		check(new IntRect(FB_W - 360, FB_H - 575, 360, 575).equals(screen(context).panelRect()),
				"the panel stays on screen: " + screen(context).panelRect());
		at = screen(context).panelRect();
		drag(context, at.x() + 100, at.y() + 29, 400, 129); // panel at (300, 100), over the mirror's right half
		IntRect over = screen(context).panelRect();
		check(new IntRect(300, 100, 360, 575).equals(over), "panel moved over the mirror: " + over);
		Shot shot = shot(context, "settings-10-panel-over-mirror");
		panelMatchesOffscreen(context, shot);
		// Row 2 of the panel lies over the mirror's picture: the panel takes the click.
		click(context, over.x() + 176, over.y() + 129 + 44);
		check(context.computeOnClient(c -> state().selected() != null
				&& state().selected().displayTitle().equals("#general | Builders Guild")),
				"a click where the panel lies over the mirror goes to the panel (row 2 selected)");
	}

	/** The close button and Esc close the screen; it saves on closing; it reopens at the panel's default spot. */
	private void closeAndReopen(ClientGameTestContext context) {
		IntRect at = screen(context).panelRect();
		context.runOnClient(c -> state().setOpacity(55));
		click(context, at.x() + 331, at.y() + 29);
		check(context.computeOnClient(c -> c.gui.screen() == null), "the close button closes the screen");
		check(savedConfig().get("opacity").getAsInt() == 55, "closing saves the settings (opacity 55 in mirror.json)");
		context.setScreen(MirrorSettingsScreen::new);
		context.waitTicks(2);
		check(PANEL.equals(screen(context).panelRect()), "reopened: the panel is back at its default spot");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTick();
		check(context.computeOnClient(c -> c.gui.screen() == null), "Esc closes the screen");
	}

	// ---- Checks on screenshots ----

	/**
	 * The panel's opaque pixels in the screenshot are exactly those of the same {@link PanelModel} painted offscreen:
	 * the texture upload and the 1:1 blit change nothing, and the panel is on top of everything under it.
	 */
	private void panelMatchesOffscreen(ClientGameTestContext context, Shot shot) {
		panelMatchesOffscreen(context, shot, 190_000);
	}

	/** As above; {@code minOpaque}: at least this many opaque pixels must have been compared. */
	private void panelMatchesOffscreen(ClientGameTestContext context, Shot shot, int minOpaque) {
		int[] result = Ui.panelAgainstOffscreen(context, shot);
		check(result[0] > minOpaque && result[1] == 0, shot.name() + ": the panel's " + result[0]
				+ " opaque pixels equal the offscreen paint (" + result[1] + " differ)");
	}

	/** The frame chrome around {@code mirror} over the world, where nothing else is drawn. */
	private void chrome(Shot shot, Shot world, IntRect mirror) {
		chromeOutline(shot, mirror);
		int x = mirror.x() - 3;
		int y = mirror.y() + 100;
		int expected = Shot.mix(0, world.rgb(x, y), (Tokens.COLOR_FRAME_OUTLINE_SHADOW >>> 24) / 255.0);
		check(Shot.maxChannelDiff(shot.rgb(x, y), expected) <= COLOUR_SLACK, String.format(Locale.ROOT,
				"%s: the 1 px outline shadow at x = %d is black 55 %% over the world (#%06X, drawn #%06X)", shot.name(), x,
				expected, shot.rgb(x, y)));
	}

	/** The accent outline just outside {@code mirror} and the white body of each rest handle. */
	private void chromeOutline(Shot shot, IntRect mirror) {
		check(Ui.outlineAround(shot, mirror), shot.name() + ": accent outline exactly " + UiScale.stroke(2,
				UiScale.forFramebuffer(shot.width(), shot.height())) + " px outside the mirror on all four sides");
		// Handle centres sit 1 px outside each corner; the rest body is white there.
		int white = Tokens.COLOR_WHITE & 0xFFFFFF;
		check(shot.rgb(mirror.x() - 1, mirror.y() - 1) == white && shot.rgb(mirror.right(), mirror.y() - 1) == white
				&& shot.rgb(mirror.x() - 1, mirror.bottom()) == white && shot.rgb(mirror.right(), mirror.bottom()) == white,
				shot.name() + ": a white rest handle on each corner");
	}

	// ---- Helpers ----

	private Shot shot(ClientGameTestContext context, String name) {
		Shot shot = Shot.take(context, name);
		Checks.require(shot.width() == FB_W && shot.height() == FB_H,
				name + " is " + shot.width() + " × " + shot.height());
		return shot;
	}

	private void check(boolean condition, String what) {
		checks.check(condition, what);
	}

	/** Selection, opacity, toggle, mirror and panel: what a click on empty space must not change. */
	private static String describe(ClientGameTestContext context) {
		return context.computeOnClient(c -> {
			WindowInfo selected = state().selected();
			MirrorStatus status = state().status();
			return "selected " + (selected == null ? "none" : selected.appName()) + ", opacity " + state().opacity()
					+ ", enabled " + state().isEnabled() + ", status " + status.kind() + ", mirror "
					+ state().mirrorRect(MirrorRenderer.geometry(c.getWindow())) + ", panel "
					+ ((MirrorSettingsScreen) c.gui.screen()).panelRect();
		});
	}
}
