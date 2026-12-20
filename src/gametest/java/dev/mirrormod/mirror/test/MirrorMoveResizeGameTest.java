package dev.mirrormod.mirror.test;

import static dev.mirrormod.mirror.test.Ui.AWAY_X;
import static dev.mirrormod.mirror.test.Ui.AWAY_Y;
import static dev.mirrormod.mirror.test.Ui.DEFAULT_MIRROR;
import static dev.mirrormod.mirror.test.Ui.PANEL;
import static dev.mirrormod.mirror.test.Ui.click;
import static dev.mirrormod.mirror.test.Ui.mirrorRect;
import static dev.mirrormod.mirror.test.Ui.pointer;
import static dev.mirrormod.mirror.test.Ui.press;
import static dev.mirrormod.mirror.test.Ui.release;
import static dev.mirrormod.mirror.test.Ui.rowX;
import static dev.mirrormod.mirror.test.Ui.rowY;
import static dev.mirrormod.mirror.test.Ui.savedConfig;
import static dev.mirrormod.mirror.test.Ui.screen;
import static dev.mirrormod.mirror.test.Ui.sliderX;
import static dev.mirrormod.mirror.test.Ui.sliderY;
import static dev.mirrormod.mirror.test.Ui.state;
import static dev.mirrormod.mirror.test.Ui.texture;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.core.Aspect;
import dev.mirrormod.mirror.core.Corner;
import dev.mirrormod.mirror.core.Guide;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;
import dev.mirrormod.mirror.pattern.PatternLayout.Quadrant;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.ui.panel.BadgePainter;
import dev.mirrormod.mirror.ui.panel.ChromePainter;
import dev.mirrormod.mirror.ui.panel.EmptyStatePainter;
import dev.mirrormod.mirror.ui.panel.PanelModel;
import dev.mirrormod.mirror.ui.panel.PanelTarget;
import dev.mirrormod.mirror.ui.panel.Rect;
import dev.mirrormod.mirror.ui.panel.SnapGuide;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.screen.MirrorSettingsScreen;

/**
 * Moving and resizing the mirror, its paused, closed and off states, and persistence, at 1920 × 1080 through real
 * mouse and keyboard input, with fake windows ({@link FakeWindowSource}).
 *
 * <ul>
 *   <li>Resizing: the bottom-right handle dragged towards x = 960 snaps the mirror to (24, 24) 936 × 527,
 *       screenshotted with the button still held: snap guide, active handle, size badge, the Size value in accent.</li>
 *   <li>Shift turns snapping off at once (also pressed or released mid-drag); moving snaps edges and centre to the
 *       screen's centre lines and the 24 lines; the mirror stays on screen and at least 160 wide.</li>
 *   <li>Cursors over the mirror, its handles, the panel and empty space; the game's "Allow Cursor Changes" option.</li>
 *   <li>The source window changing shape (top-left and width kept, height recomputed, clamped), in settings and in
 *       game; the empty state dropping its body line, then its title, live while the frame is resized.</li>
 *   <li>The states: Paused, Window closed (also in a 320 × 180 frame, and nothing drawn in game), toggle off.</li>
 *   <li>Persistence: opacity, position, size and selection changed through the UI, the screen closed, every field of
 *       {@code config/mirror.json} read back; a restart from that file restores them and re-attaches to the exact app
 *       and title, but not when only the title differs.</li>
 *   <li>In game: the mirror at 60 % at (24, 24) 936 × 527 with the settings closed; F1 hides it.</li>
 * </ul>
 * It runs after {@code MirrorSettingsGameTest}, which leaves the test pattern selected: capture stops while no world
 * is loaded and starts again in this test's world. It ends with the test pattern selected, moved, resized and at 80 %
 * through the UI and saved (and not captured once its world is closed), so the file this client writes when it shuts
 * down is what a real restart of the client starts from. Results go to {@code mirror-move-resize-results.txt} in the
 * game directory.
 */
@SuppressWarnings("UnstableApiUsage")
public class MirrorMoveResizeGameTest implements FabricClientGameTest {
	private static final int FB_W = 1920;
	private static final int FB_H = 1080;
	/** The mirror after the resize drag, and its size badge. */
	private static final IntRect RESIZED = new IntRect(24, 24, 936, 527);
	private static final IntRect BADGE = new IntRect(996, 566, 83, 26);
	/** The bottom-right handle's centre on the default mirror: 1 px outside the corner. */
	private static final double BR_X = 665;
	private static final double BR_Y = 385;
	private static final int COLOUR_SLACK = 2;
	private static final int ACCENT = Tokens.COLOR_ACCENT & 0xFFFFFF;
	private static final int WHITE = Tokens.COLOR_WHITE & 0xFFFFFF;

	private final Checks checks = new Checks("Move/resize");
	/** The screen's diagonal resize cursors, read off it over the handles at the start ({@link #learnCursors}). */
	private CursorType nwse;
	private CursorType nesw;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitForScreen(TitleScreen.class);
		context.getInput().resizeWindow(FB_W, FB_H);
		context.waitTicks(2);
		int[] fb = context.computeOnClient(c -> new int[] {c.getWindow().getWidth(), c.getWindow().getHeight()});
		Checks.require(fb[0] == FB_W && fb[1] == FB_H, "framebuffer 1920 × 1080, got " + fb[0] + " × " + fb[1]);
		context.runOnClient(c -> c.options.vignette().set(false)); // see MirrorPipelineGameTest
		try {
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				world.getConnection().waitForChunksRender();
				context.waitTicks(20);
				checks.note(context.computeOnClient(c -> String.format(Locale.ROOT, "framebuffer %d × %d, GUI scale %d, "
						+ "backend %s", c.getWindow().getWidth(), c.getWindow().getHeight(), c.getWindow().getGuiScale(),
						RenderSystem.getDevice().getDeviceInfo().backendName())));
				// MirrorSettingsGameTest left the test pattern selected; its world closed, which stopped capturing.
				check(context.computeOnClient(c -> state().selected() != null && state().session() != null),
						"in a world again: the selection left at the title screen captures again");
				run(context);
			}
			context.waitTicks(5);
			check(context.computeOnClient(c -> c.level == null && state().session() == null && state().isEnabled()
					&& state().selected() != null && state().selected().title().equals("Test pattern")),
					"back at the title screen: not capturing, the toggle and the selection kept");
			restartAtTheTitleScreen(context);
		} finally {
			checks.write("mirror-move-resize-results.txt");
		}
		checks.throwIfFailed();
	}

	private void run(ClientGameTestContext context) {
		FakeWindowSource windows = new FakeWindowSource(FakeWindowSource.SETTINGS_SAMPLES);
		windows.reportFps(30);
		context.runOnClient(c -> {
			state().deselect();
			Mirror.TestHooks.useSources(List.of(windows));
			state().resetMirrorRect();
			state().setOpacity(100);
			state().setEnabled(true);
		});
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		pointer(context, AWAY_X, AWAY_Y);
		// Nothing selected and no screen: "the world behind the mirror", with the HUD and with F1.
		Shot world = shot(context, "move-resize-00-world");
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(2);
		Shot worldHidden = shot(context, "move-resize-00-world-f1");
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(2);

		openScreen(context);
		click(context, rowX(), rowY(0)); // Chrome: a 1920 × 1080 window showing the test pattern
		context.waitFor(c -> texture().hasPicture() && state().status().fps() == 30);
		learnCursors(context);
		resizing(context, world);
		shiftDuringResize(context);
		move(context, world);
		limits(context);
		otherButtonsAndLostReleases(context);
		cursors(context);
		aspectChange(context, windows, world);
		emptyStateWhileResizing(context, world);
		paused(context);
		windowClosed(context, world);
		toggleOff(context, world);
		persistence(context, world);
		inGame(context, world, worldHidden);
		leaveForTheRealRestart(context);
	}

	// ---- Resizing ----

	/**
	 * From the default mirror, the bottom-right handle dragged towards x = 960. The right edge snaps to the centre
	 * line: (24, 24) 936 × 527 with the vertical guide at 960, the handle active, the badge "936 × 527" at (996, 566)
	 * and the Size value in accent, all while the button is held.
	 */
	private void resizing(ClientGameTestContext context, Shot world) {
		check(DEFAULT_MIRROR.equals(mirrorRect(context)), "resize: starts from the default mirror (24, 24) 640 × 360");
		press(context, BR_X, BR_Y);
		// In a few steps, as a hand would, ending 1 px right of and below the snapped corner (960, 551).
		for (double[] p : new double[][] {{760, 440}, {900, 520}, {961, 552}}) {
			pointer(context, p[0], p[1]);
		}
		MirrorSettingsScreen screen = screen(context);
		check(RESIZED.equals(mirrorRect(context)), "resize: the mirror is (24, 24) 936 × 527: " + mirrorRect(context));
		check(List.of(Guide.vertical(960)).equals(screen.guides()),
				"resize: snapped to the vertical centre line, x = 960: " + screen.guides());
		check(screen.activeCorner().equals(Optional.of(Corner.BR)), "resize: the bottom-right handle is active");
		check(BADGE.equals(screen.badgeRect()), "resize: the size badge at (996, 566) 83 × 26: " + screen.badgeRect());
		PanelModel model = screen.panelModel();
		check(model.sizeAccent() && model.sizeWidth() == 936 && model.sizeHeight() == 527,
				"resize: the Size value reads 936 × 527 in the accent colour");
		check(model.selected() == 0 && model.hover().equals(PanelTarget.NONE)
				&& model.status().detail().equals("1920 × 1080 · 30 fps"),
				"resize: row 1 selected, no hover, Live 1920 × 1080 · 30 fps");
		check(screen.cursor() == nwse, "resize: the diagonal resize cursor while dragging: " + screen.cursor());
		Shot shot = shot(context, "move-resize-02-resizing");
		panelMatchesOffscreen(context, shot);
		guideOverWorld(shot, world, Guide.vertical(960), RESIZED);
		check(Ui.outlineAround(shot, RESIZED), "resize: accent outline 2 px outside (24, 24) 936 × 527");
		handlesMatchOffscreen(context, shot, RESIZED, Corner.BR);
		// The active handle: an accent body with a 2 px white border, inside the 18 px box at (952, 543).
		check(shot.rgb(961, 552) == ACCENT && shot.rgb(954, 552) == WHITE && shot.rgb(967, 552) == WHITE
				&& shot.rgb(961, 544) == WHITE, "resize: active handle at (952, 543): accent body, 2 px white border");
		int[] badge = context.computeOnClient(c -> {
			BadgePainter painter = new BadgePainter(1f, I18n::get);
			try (UiCanvas canvas = painter.paint(painter.label(936, 527))) {
				int[] r = Ui.opaqueAgainst(shot, canvas, BADGE.x(), BADGE.y());
				return new int[] {r[0], r[1], canvas.width(), canvas.height()};
			}
		});
		check(badge[2] == 83 && badge[3] == 26 && badge[0] > 1800 && badge[1] == 0, "resize: the badge's " + badge[0]
				+ " opaque pixels equal the offscreen paint (" + badge[1] + " differ)");

		release(context);
		screen = screen(context);
		check(RESIZED.equals(mirrorRect(context)) && screen.guides().isEmpty() && screen.activeCorner().isEmpty()
				&& screen.badgeRect() == null, "resize released: the size stays, guide, active handle and badge go");
		check(!screen.panelModel().sizeAccent(), "resize released: the Size value back in the text colour");
	}

	/** Shift turns snapping off, read live: pressing or releasing it mid-drag re-evaluates without moving. */
	private void shiftDuringResize(ClientGameTestContext context) {
		resetMirror(context);
		press(context, BR_X, BR_Y);
		context.getInput().holdShift();
		pointer(context, 961, 552);
		IntRect free = mirrorRect(context);
		check(new IntRect(24, 24, 937, 527).equals(free) && screen(context).guides().isEmpty(),
				"Shift held: no snapping, the corner follows the pointer (937 × 527): " + free);
		context.getInput().releaseShift();
		context.waitTicks(2);
		check(RESIZED.equals(mirrorRect(context)) && screen(context).guides().equals(List.of(Guide.vertical(960))),
				"Shift released mid-drag without moving: snapped at once to 936 × 527: " + mirrorRect(context));
		context.getInput().holdShift();
		context.waitTicks(2);
		check(free.equals(mirrorRect(context)) && screen(context).guides().isEmpty(),
				"Shift pressed mid-drag without moving: unsnapped at once: " + mirrorRect(context));
		context.getInput().releaseShift();
		release(context);
	}

	// ---- Moving ----

	/**
	 * Dragging inside the mirror moves it, grabbed at (300, 200): its edges and centre snap to the 24 lines and the
	 * centre lines within 8 (each axis on its own, with a guide each), Shift turns that off, and it stays on screen.
	 */
	private void move(ClientGameTestContext context, Shot world) {
		resetMirror(context);
		press(context, 300, 200);
		check(screen(context).activeCorner().isEmpty() && screen(context).cursor() == CursorTypes.RESIZE_ALL,
				"a press inside the mirror moves it (move cursor, no handle active)");
		// Proposed (637, 27): the centre x 957 snaps to 960, the top edge to the line 24.
		pointer(context, 913, 203);
		IntRect centred = new IntRect(640, 24, 640, 360);
		moveCheck(context, centred, List.of(Guide.vertical(960), Guide.horizontal(24)), "centre to x = 960, top to 24");
		Shot shot = shot(context, "move-resize-03-move-snapped");
		guideOverWorld(shot, world, Guide.vertical(960), centred);
		guideOverWorld(shot, world, Guide.horizontal(24), centred);
		check(Ui.outlineAround(shot, centred), "moved: the outline follows the mirror to (640, 24)");
		panelMatchesOffscreen(context, shot);

		context.getInput().holdShift();
		context.waitTicks(2);
		moveCheck(context, new IntRect(637, 27, 640, 360), List.of(), "Shift: no snapping (637, 27)");
		context.getInput().releaseShift();
		context.waitTicks(2);
		moveCheck(context, centred, List.of(Guide.vertical(960), Guide.horizontal(24)), "Shift released: snapped again");

		pointer(context, 918, 533); // proposed (642, 357): centres 962 and 537
		moveCheck(context, new IntRect(640, 360, 640, 360), List.of(Guide.vertical(960), Guide.horizontal(540)),
				"centre to the screen centre (960, 540)");
		pointer(context, 1534, 869); // proposed (1258, 693): right edge 1898, bottom 1053
		moveCheck(context, new IntRect(1256, 696, 640, 360), List.of(Guide.vertical(1896), Guide.horizontal(1056)),
				"right edge to x = 1896, bottom to y = 1056 (24 in from the edges)");
		pointer(context, 5000, 5000);
		moveCheck(context, new IntRect(1280, 720, 640, 360), List.of(), "dragged far right and down: clamped on screen");
		pointer(context, -5000, -5000);
		moveCheck(context, new IntRect(0, 0, 640, 360), List.of(), "dragged far left and up: clamped at (0, 0)");
		release(context);
		check(screen(context).guides().isEmpty(), "released: no guide");
	}

	private void moveCheck(ClientGameTestContext context, IntRect expected, List<Guide> guides, String what) {
		IntRect rect = mirrorRect(context);
		List<Guide> shown = screen(context).guides();
		check(expected.equals(rect) && guides.equals(shown), "move, " + what + ": " + rect + " " + shown);
	}

	/** Resizing keeps the mirror on screen with the opposite corner fixed, and at least 160 wide. */
	private void limits(ClientGameTestContext context) {
		resetMirror(context);
		press(context, BR_X, BR_Y);
		pointer(context, 100, 100); // past the fixed top-left corner
		check(new IntRect(24, 24, 160, 90).equals(mirrorRect(context)),
				"bottom-right dragged past the fixed corner: the minimum width 160 (160 × 90): " + mirrorRect(context));
		pointer(context, 5000, 5000);
		IntRect big = mirrorRect(context);
		check(big.x() == 24 && big.y() == 24 && big.right() <= FB_W && big.bottom() <= FB_H
				&& (big.right() == FB_W || big.bottom() == FB_H),
				"bottom-right dragged far out: as large as fits from the fixed corner, on screen: " + big);
		release(context);

		resetMirror(context);
		press(context, 23, 23); // the top-left handle
		pointer(context, -500, -500);
		IntRect up = mirrorRect(context);
		check(up.right() == DEFAULT_MIRROR.right() && up.bottom() == DEFAULT_MIRROR.bottom() && up.x() >= 0
				&& up.y() >= 0 && (up.x() == 0 || up.y() == 0), "top-left dragged far out: the bottom-right corner stays "
				+ "at (664, 384), the mirror on screen: " + up);
		release(context);
		resetMirror(context);
	}

	/**
	 * A right click in the middle of a drag: the game sends no drag events after it (it tracks one active button), but
	 * the mirror keeps following the pointer and does not jump when the left button comes up. A press after a drag
	 * whose release never arrived (the game drops button events while an overlay is shown) ends that drag first: the
	 * mirror stays where it is.
	 */
	private void otherButtonsAndLostReleases(ClientGameTestContext context) {
		resetMirror(context);
		press(context, 300, 200);
		pointer(context, 400, 260);
		check(new IntRect(124, 84, 640, 360).equals(mirrorRect(context)), "moved by (100, 60): " + mirrorRect(context));
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		pointer(context, 500, 300);
		check(new IntRect(224, 124, 640, 360).equals(mirrorRect(context)),
				"a right click mid-drag: the mirror still follows the pointer: " + mirrorRect(context));
		release(context);
		check(new IntRect(224, 124, 640, 360).equals(mirrorRect(context)) && screen(context).guides().isEmpty(),
				"released after the right click: no jump, the drag ended: " + mirrorRect(context));

		resetMirror(context);
		// The press reaches the screen; its release never does.
		context.runOnClient(c -> {
			Window window = c.getWindow();
			c.gui.screen().mouseClicked(new MouseButtonEvent(300.0 * window.getGuiScaledWidth() / window.getWidth(),
					200.0 * window.getGuiScaledHeight() / window.getHeight(),
					new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0)), false);
		});
		context.waitTicks(2);
		click(context, PANEL.x() + 180, PANEL.y() + 366); // the panel's body, between the status line and OPACITY
		check(DEFAULT_MIRROR.equals(mirrorRect(context)) && screen(context).guides().isEmpty()
				&& screen(context).activeCorner().isEmpty(),
				"a press after a lost release ends that drag: the mirror stays at (24, 24): " + mirrorRect(context));
	}

	// ---- Cursors ----

	/**
	 * The diagonal resize cursors the screen shows over the top-left and top-right handles of the default mirror:
	 * made from GLFW's standard shapes, or the four-way arrow where the platform has none.
	 */
	private void learnCursors(ClientGameTestContext context) {
		pointer(context, 23, 23);
		nwse = screen(context).cursor();
		pointer(context, 665, 23);
		nesw = screen(context).cursor();
		pointer(context, AWAY_X, AWAY_Y);
		checks.note("cursors: move " + CursorTypes.RESIZE_ALL + ", top-left/bottom-right " + nwse
				+ ", top-right/bottom-left " + nesw + " (the four-way arrow is the fallback where GLFW has no diagonal)");
		check(nwse != CursorType.DEFAULT && nesw != CursorType.DEFAULT, "a resize cursor over the handles");
	}

	/** Move cursor over the body, diagonal resize cursors over the handles, the normal one elsewhere. */
	private void cursors(ClientGameTestContext context) {
		cursorAt(context, 300, 200, CursorTypes.RESIZE_ALL, "the mirror's body");
		cursorAt(context, 23, 23, nwse, "the top-left handle");
		cursorAt(context, BR_X, BR_Y, nwse, "the bottom-right handle");
		cursorAt(context, 665, 23, nesw, "the top-right handle");
		cursorAt(context, 23, 385, nesw, "the bottom-left handle");
		cursorAt(context, 655, 375, nwse, "the bottom-right grab box inside the mirror (handles win)");
		cursorAt(context, AWAY_X, AWAY_Y, CursorType.DEFAULT, "empty space");
		cursorAt(context, PANEL.x() + 100, PANEL.y() + 300, CursorType.DEFAULT, "the panel");

		// The panel on top of the mirror takes the pointer: normal cursor, and a press there grabs nothing.
		Ui.drag(context, PANEL.x() + 100, PANEL.y() + 29, 400, 129); // panel to (300, 100)
		cursorAt(context, 400, 200, CursorType.DEFAULT, "the panel where it lies over the mirror");
		Ui.drag(context, 400, 200, 500, 300);
		check(DEFAULT_MIRROR.equals(mirrorRect(context)), "a drag on the panel over the mirror does not move the mirror");
		closeScreen(context);
		openScreen(context);

		// The game applies the request only while its "Allow Cursor Changes" option is on.
		pointer(context, 300, 200);
		check(appliedCursor(context) == CursorTypes.RESIZE_ALL, "Allow Cursor Changes on: the window shows the move cursor");
		context.runOnClient(c -> c.options.allowCursorChanges().set(false));
		context.waitTicks(2);
		check(screen(context).cursor() == CursorTypes.RESIZE_ALL && appliedCursor(context) == CursorType.DEFAULT,
				"Allow Cursor Changes off: requested, but the window keeps the normal cursor");
		context.runOnClient(c -> c.options.allowCursorChanges().set(true));
		context.waitTicks(2);

		Ui.clickToggle(context);
		cursorAt(context, 300, 200, CursorType.DEFAULT, "the hidden mirror (toggle off)");
		Ui.drag(context, 300, 200, 400, 300);
		check(DEFAULT_MIRROR.equals(mirrorRect(context)), "toggle off: the hidden mirror cannot be dragged");
		Ui.clickToggle(context);
		context.waitFor(c -> texture().hasPicture());
	}

	private void cursorAt(ClientGameTestContext context, double x, double y, CursorType expected, String where) {
		pointer(context, x, y);
		CursorType shown = screen(context).cursor();
		check(shown == expected, "cursor over " + where + ": " + shown);
	}

	/** The cursor the game window has set (the field is private; the game is unobfuscated, so the name is stable). */
	private static CursorType appliedCursor(ClientGameTestContext context) {
		return context.computeOnClient(c -> {
			try {
				Field field = Window.class.getDeclaredField("currentCursor");
				field.setAccessible(true);
				return (CursorType) field.get(c.getWindow());
			} catch (ReflectiveOperationException e) {
				throw new AssertionError("Cannot read Window.currentCursor", e);
			}
		});
	}

	// ---- The source changes shape ----

	/**
	 * The mirrored window changes from 1920 × 1080 to 1280 × 1024 (5:4): the mirror keeps its top-left corner and
	 * width, the height follows (640 × 512), in settings and in game; near the bottom edge it is moved up to stay on
	 * screen. Back at 16:9 it is where it was.
	 */
	private void aspectChange(ClientGameTestContext context, FakeWindowSource windows, Shot world) {
		resetMirror(context);
		windows.resizeWindows(1280, 1024);
		context.waitFor(c -> state().status().sourceWidth() == 1280 && texture().height() == 512);
		IntRect tall = new IntRect(24, 24, 640, 512);
		check(tall.equals(mirrorRect(context)), "source 1280 × 1024: top-left and width kept, height 512: "
				+ mirrorRect(context));
		check(state().sourceAspect().equals(new Aspect(5, 4)), "source aspect 5:4");
		Shot shot = shot(context, "move-resize-08-aspect-change");
		check(Ui.outlineAround(shot, tall) && screen(context).panelModel().sizeHeight() == 512,
				"settings: the frame and the Size readout follow (640 × 512)");
		closeScreen(context);
		Shot inGame = shot(context, "move-resize-09-aspect-change-in-game");
		IntRect drawn = Difference.of(inGame, world).bounds();
		check(tall.equals(drawn), "in game: the mirror is drawn at (24, 24) 640 × 512: " + drawn);

		windows.resizeWindows(0, 0);
		context.waitFor(c -> state().status().sourceWidth() == 1920);
		IntRect low = new IntRect(24, 700, 640, 360);
		context.runOnClient(c -> state().setMirrorRect(MirrorRenderer.geometry(c.getWindow()), low));
		windows.resizeWindows(1280, 1024);
		context.waitFor(c -> state().status().sourceWidth() == 1280);
		check(new IntRect(24, 568, 640, 512).equals(mirrorRect(context)),
				"near the bottom: the taller mirror is moved up to stay on screen (24, 568): " + mirrorRect(context));
		windows.resizeWindows(0, 0);
		context.waitFor(c -> state().status().sourceWidth() == 1920);
		check(low.equals(mirrorRect(context)), "back at 16:9: where it was (24, 700) 640 × 360");
		openScreen(context);
		resetMirror(context);
	}

	// ---- The empty state while resizing ----

	/**
	 * Nothing selected: while the frame is resized smaller, the empty state drops its body line, then its title,
	 * exactly when {@link EmptyStatePainter#linesFor} says, and what is drawn is the offscreen paint.
	 */
	private void emptyStateWhileResizing(ClientGameTestContext context, Shot world) {
		context.runOnClient(c -> state().deselect());
		resetMirror(context);
		List<String> seen = new ArrayList<>();
		List<EmptyStatePainter.Lines> order = new ArrayList<>();
		press(context, BR_X, BR_Y);
		for (int width : new int[] {640, 400, 300, 200, 160}) {
			int height = Aspect.DEFAULT.heightFor(width);
			// The corner to (24 + width, 24 + height - 1): the width leads, so it is exactly this one.
			pointer(context, 24 + width + 1, 24 + height);
			IntRect frame = mirrorRect(context);
			EmptyStatePainter.Lines lines = screen(context).emptyStateLines();
			EmptyStatePainter.Lines expected = context.computeOnClient(c -> new EmptyStatePainter(1f, I18n::get)
					.linesFor(EmptyStatePainter.Kind.NO_SELECTION, width, height));
			seen.add(width + " × " + height + ": " + lines);
			if (!order.contains(lines)) {
				order.add(lines);
			}
			check(frame.equals(new IntRect(24, 24, width, height)) && lines == expected, "empty state at " + width
					+ " × " + height + " while resizing: " + lines + " (expected " + expected + ")");
			if (width <= 300) {
				Shot shot = shot(context, "move-resize-10-empty-state-" + width);
				frameMatchesOffscreen(context, shot, world, frame, EmptyStatePainter.Kind.NO_SELECTION, Corner.BR);
			}
		}
		release(context);
		repaintCost(context);
		checks.note("empty state while resizing: " + String.join("; ", seen));
		check(order.equals(List.of(EmptyStatePainter.Lines.ICON_TITLE_BODY, EmptyStatePainter.Lines.ICON_TITLE,
				EmptyStatePainter.Lines.ICON)), "the body line drops first, then the title: " + order);
		resetMirror(context);
	}

	/**
	 * While a corner is dragged the size changes every frame, and with it the empty-state column and the badge are
	 * painted again on the render thread: what the Java2D paint costs (median and worst of 20, for the report; the
	 * texture upload comes on top).
	 */
	private void repaintCost(ClientGameTestContext context) {
		checks.note("repaint per size change on the render thread: " + context.computeOnClient(c -> {
			EmptyStatePainter empty = new EmptyStatePainter(1f, I18n::get);
			BadgePainter badge = new BadgePainter(1f, I18n::get);
			double[] column = new double[20];
			double[] label = new double[20];
			for (int i = 0; i < column.length; i++) {
				int width = 600 + i;
				long t0 = System.nanoTime();
				try (UiCanvas image = empty.paint(EmptyStatePainter.Kind.NO_SELECTION, width, Aspect.DEFAULT.heightFor(width))
						.image()) {
					long t1 = System.nanoTime();
					try (UiCanvas b = badge.paint(badge.label(width, Aspect.DEFAULT.heightFor(width)))) {
						label[i] = (System.nanoTime() - t1) / 1e6;
					}
					column[i] = (t1 - t0) / 1e6;
				}
			}
			Arrays.sort(column);
			Arrays.sort(label);
			return String.format(Locale.ROOT, "empty-state column %.2f ms (worst %.2f), size badge %.2f ms (worst %.2f)",
					column[10], column[19], label[10], label[19]);
		}));
	}

	// ---- Paused, window closed, toggle off ----

	/** The source minimized or a capture failing keeps the last frame, status Paused; it resumes. */
	private void paused(ClientGameTestContext context) {
		FakeWindowSource two = new FakeWindowSource(FakeWindowSource.DESIGN_SAMPLES.subList(0, 2));
		useSources(context, two);
		click(context, rowX(), rowY(0));
		context.waitFor(c -> texture().hasPicture());
		int chrome = FakeWindowSource.DESIGN_SAMPLES.getFirst().rgb();
		two.setMode(FakeWindowSource.Mode.MINIMIZED);
		context.waitFor(c -> state().status().kind() == MirrorStatus.Kind.PAUSED);
		pointer(context, AWAY_X, AWAY_Y);
		PanelModel model = screen(context).panelModel();
		check(model.status().equals(new PanelModel.Status(PanelModel.StatusKind.PAUSED, "Paused", "window is minimized"))
				&& model.rows().size() == 2 && model.selected() == 0,
				"paused: Chrome selected, status Paused · window is minimized: " + model.status());
		Shot shot = shot(context, "move-resize-04-paused");
		check(shot.rgb(DEFAULT_MIRROR.x() + 320, DEFAULT_MIRROR.y() + 180) == chrome,
				"paused: the last frame stays in the mirror");
		panelMatchesOffscreen(context, shot);
		two.setMode(FakeWindowSource.Mode.FAILED);
		context.waitFor(c -> state().status().pausedReason() == MirrorStatus.PausedReason.CAPTURE_FAILED);
		context.waitTicks(2);
		check(screen(context).panelModel().status().detail().equals("capture failed"), "a failing capture: Paused · capture failed");
		long before = context.computeOnClient(c -> texture().sequence());
		two.setMode(FakeWindowSource.Mode.LIVE);
		context.waitFor(c -> state().status().kind() == MirrorStatus.Kind.LIVE && texture().sequence() > before);
		long after = context.computeOnClient(c -> texture().sequence());
		check(context.computeOnClient(c -> state().status().kind() == MirrorStatus.Kind.LIVE) && after > before,
				"resumes by itself: Live again with new frames (frame " + before + " → " + after + ")");
	}

	/**
	 * The mirrored window closes. Its row leaves the list, the selection clears, status "Window closed", the frame
	 * shows the "Window closed" empty state (screenshotted at 320 × 180 too), and in game nothing is drawn.
	 */
	private void windowClosed(ClientGameTestContext context, Shot world) {
		FakeWindowSource three = new FakeWindowSource(FakeWindowSource.DESIGN_SAMPLES.subList(0, 3));
		useSources(context, three);
		click(context, rowX(), rowY(0));
		context.waitFor(c -> texture().hasPicture());
		three.setMode(FakeWindowSource.Mode.CLOSED);
		context.waitFor(c -> state().frameState() == MirrorState.FrameState.WINDOW_CLOSED);
		pointer(context, AWAY_X, AWAY_Y);
		PanelModel model = screen(context).panelModel();
		check(model.rows().stream().map(PanelModel.Row::title).toList().equals(
				List.of("#general | Builders Guild", "Daily Mix 2")) && model.selected() == -1,
				"closed: the Chrome row left the list, nothing selected: " + model.rows());
		check(model.status().equals(new PanelModel.Status(PanelModel.StatusKind.STOPPED, "Window closed", "")),
				"closed: status Window closed");
		check(context.computeOnClient(c -> state().selected() == null && !texture().hasPicture()),
				"closed: the selection cleared, no picture");
		Shot shot = shot(context, "move-resize-05-window-closed");
		panelMatchesOffscreen(context, shot);
		frameMatchesOffscreen(context, shot, world, DEFAULT_MIRROR, EmptyStatePainter.Kind.WINDOW_CLOSED, null);

		// The same empty state in a 320 × 180 frame: resized there through its handle.
		Ui.drag(context, BR_X, BR_Y, 345, 205);
		IntRect small = new IntRect(24, 24, 320, 180);
		check(small.equals(mirrorRect(context)), "resized to 320 × 180: " + mirrorRect(context));
		pointer(context, AWAY_X, AWAY_Y);
		Shot frame = shot(context, "move-resize-06-frame-window-closed");
		check(screen(context).emptyStateLines() == EmptyStatePainter.Lines.ICON_TITLE_BODY,
				"closed: icon, title and body at 320 × 180");
		frameMatchesOffscreen(context, frame, world, small, EmptyStatePainter.Kind.WINDOW_CLOSED, null);
		check(Ui.outlineAround(frame, small), "closed: the outline around (24, 24) 320 × 180");
		handlesMatchOffscreen(context, frame, small, null);

		closeScreen(context);
		Shot inGame = shot(context, "move-resize-06-window-closed-in-game");
		int drawn = Difference.of(inGame, world).inside(new IntRect(0, 0, 700, 420));
		check(drawn == 0, "closed: the mirror disappears in game (" + drawn + " pixels differ from the world)");
		openScreen(context);
		check(context.computeOnClient(c -> state().frameState() == MirrorState.FrameState.WINDOW_CLOSED),
				"reopened: the frame still shows Window closed");
		resetMirror(context);
	}

	/** The header toggle off: nothing of the mirror is drawn. */
	private void toggleOff(ClientGameTestContext context, Shot world) {
		Ui.clickToggle(context);
		pointer(context, AWAY_X, AWAY_Y);
		check(!screen(context).panelModel().mirrorEnabled(), "toggle off: the toggle drawn off");
		Shot shot = shot(context, "move-resize-07-toggle-off");
		int drawn = Difference.of(shot, world).inside(new IntRect(0, 0, 700, 420));
		check(drawn == 0, "toggle off: nothing of the mirror drawn (" + drawn + " pixels differ from the world)");
		panelMatchesOffscreen(context, shot);
		Ui.clickToggle(context);
	}

	// ---- Persistence ----

	/**
	 * Selection, position, size and opacity changed through the UI; closing saves them; a restart from the file
	 * restores them and re-attaches to the exact app and title, and only to that.
	 */
	private void persistence(ClientGameTestContext context, Shot world) {
		useSources(context, fakeWindows());
		click(context, rowX(), rowY(1)); // Discord, 1280 × 720
		context.waitFor(c -> texture().hasPicture());
		Ui.drag(context, 300, 200, 476, 296); // moved to (200, 120), near no snap line
		Ui.drag(context, 841, 481, 1001, 571); // its bottom-right handle: 800 × 450
		IntRect rect = new IntRect(200, 120, 800, 450);
		check(rect.equals(mirrorRect(context)), "persistence: moved and resized through the UI to " + mirrorRect(context));
		click(context, sliderX(70), sliderY());
		check(context.computeOnClient(c -> state().opacity()) == 70, "persistence: opacity 70 % through the slider");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTick();
		check(screen(context) == null, "persistence: Esc closed the screen");

		JsonObject saved = savedConfig();
		checks.note("config/mirror.json after closing: " + saved);
		JsonObject mirror = saved.getAsJsonObject("mirror");
		check(saved.get("enabled").getAsBoolean() && saved.get("opacity").getAsInt() == 70,
				"saved: enabled true, opacity 70");
		check(mirror != null && near(mirror.get("x").getAsDouble(), 200 / 1920.0)
				&& near(mirror.get("y").getAsDouble(), 120 / 1080.0)
				&& near(mirror.get("width").getAsDouble(), 800 / 1920.0),
				"saved: position and width as fractions of the screen (200 / 1920, 120 / 1080, 800 / 1920)");
		check(saved.get("selectedApp").getAsString().equals("Discord")
				&& saved.get("selectedTitle").getAsString().equals("#general | Builders Guild - Discord"),
				"saved: the selected window's app name and raw title");
		check(saved.get("showTestPattern").getAsBoolean() && saved.get("captureFps").getAsInt() == 30,
				"saved: showTestPattern true (development environment), captureFps 30");

		// A restart: the state is made again from the file, over the same windows.
		context.runOnClient(c -> Mirror.TestHooks.restartFromFile(List.of(fakeWindows())));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS && texture().hasPicture());
		check(context.computeOnClient(c -> state().selected() != null && state().selected().appName().equals("Discord")
				&& state().selected().title().equals("#general | Builders Guild - Discord") && state().session() != null),
				"restart: re-attached to Discord \"#general | Builders Guild\" (exact app and title), capturing");
		check(context.computeOnClient(c -> state().isEnabled() && state().opacity() == 70)
				&& rect.equals(mirrorRect(context)), "restart: enabled, 70 %, at " + mirrorRect(context));
		Shot restored = shot(context, "move-resize-11-restored-in-game");
		IntRect drawn = Difference.of(restored, world).bounds();
		check(rect.equals(drawn), "restart: the HUD draws it at (200, 120) 800 × 450: " + drawn);
		int expected = Shot.mix(FakeWindowSource.DESIGN_SAMPLES.get(1).rgb(), world.rgb(600, 300),
				Math.round(70 * 255 / 100f) / 255.0);
		check(Shot.maxChannelDiff(restored.rgb(600, 300), expected) <= COLOUR_SLACK, String.format(Locale.ROOT,
				"restart: at 70 %% opacity: expected #%06X, drawn #%06X", expected, restored.rgb(600, 300)));

		// The same windows, but Discord's title has changed: not the saved window, so nothing is mirrored.
		List<FakeWindowSource.Sample> renamed = new ArrayList<>(FakeWindowSource.SETTINGS_SAMPLES);
		FakeWindowSource.Sample discord = renamed.get(1);
		renamed.set(1, new FakeWindowSource.Sample(discord.app(), discord.title() + " (2)", discord.width(),
				discord.height(), discord.rgb()));
		context.runOnClient(c -> Mirror.TestHooks.restartFromFile(List.of(new FakeWindowSource(renamed))));
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		context.waitTicks(2);
		check(context.computeOnClient(c -> state().selected() == null && state().session() == null
				&& state().status().kind() == MirrorStatus.Kind.IDLE),
				"restart with only the title different: not re-attached, Not mirroring");
		check(rect.equals(mirrorRect(context)) && context.computeOnClient(c -> state().opacity()) == 70,
				"restart with only the title different: position, size and opacity still restored");
		int nothing = Difference.of(shot(context, "move-resize-11-not-reattached-in-game"), world).count();
		check(nothing == 0, "not re-attached: nothing drawn in game (" + nothing + " pixels differ)");
	}

	/**
	 * As at game start, a restart at the title screen lists no windows (the mod lists only in a world); the window
	 * saved by {@link #leaveForTheRealRestart} is re-attached from the listing taken when the next world shows.
	 */
	private void restartAtTheTitleScreen(ClientGameTestContext context) {
		context.runOnClient(c -> Mirror.TestHooks.restartFromFile());
		context.waitTicks(10);
		check(context.computeOnClient(c -> state().listMode() == MirrorState.ListMode.LOADING && state().selected() == null
				&& savedConfig().get("selectedTitle").getAsString().equals("Test pattern")),
				"restart at the title screen: nothing listed or selected yet, the saved selection kept");
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitFor(c -> state().session() != null);
			check(context.computeOnClient(c -> state().selected().title().equals("Test pattern")
					&& state().selected().appName().equals("Mirror")),
					"in the world: the saved window re-attached from the listing taken there");
		}
	}

	private static FakeWindowSource fakeWindows() {
		FakeWindowSource source = new FakeWindowSource(FakeWindowSource.SETTINGS_SAMPLES);
		source.reportFps(30);
		return source;
	}

	// ---- In game, F1 ----

	/**
	 * The mirror in game, set up through the UI: Chrome (the test pattern) resized to 936 × 527 as above and set to
	 * 60 %, then the screen closed: the HUD draws exactly (24, 24) 936 × 527 at 60 %, no chrome. F1 hides it.
	 */
	private void inGame(ClientGameTestContext context, Shot world, Shot worldHidden) {
		openScreen(context);
		click(context, rowX(), rowY(0));
		context.waitFor(c -> texture().hasPicture());
		click(context, PANEL.x() + 180, PANEL.y() + 494); // Reset position and size
		Ui.drag(context, BR_X, BR_Y, 961, 552);
		click(context, sliderX(60), sliderY());
		check(RESIZED.equals(mirrorRect(context)) && context.computeOnClient(c -> state().opacity()) == 60,
				"in game: 936 × 527 at 60 % through the UI");
		closeScreen(context);
		context.waitFor(c -> texture().width() == 960);
		Shot shot = shot(context, "move-resize-12-in-game");
		IntRect drawn = Difference.of(shot, world).bounds();
		check(RESIZED.equals(drawn), "in game: exactly (24, 24) 936 × 527, no outline or handles: " + drawn);
		int x = RESIZED.x() + RESIZED.width() / 4;
		int y = RESIZED.y() + RESIZED.height() / 6;
		int expected = Shot.mix(Quadrant.TOP_LEFT.rgb(), world.rgb(x, y), 153 / 255.0);
		check(Shot.maxChannelDiff(shot.rgb(x, y), expected) <= COLOUR_SLACK, String.format(Locale.ROOT,
				"in game: 60 %% opacity: expected #%06X, drawn #%06X", expected, shot.rgb(x, y)));

		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(2);
		int hidden = Difference.of(shot(context, "move-resize-13-f1"), worldHidden).count();
		check(hidden == 0, "F1 hides the mirror with the HUD (" + hidden + " pixels differ from the world with F1)");
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(2);
		check(RESIZED.equals(Difference.of(shot(context, "move-resize-13-f1-again"), world).bounds()), "F1 again shows it");
	}

	/**
	 * What a real restart of the client starts from: the real sources (the test pattern first), the test pattern picked
	 * from the list, moved, resized and set to 80 % with the mouse, the screen closed with Esc (which saves). This
	 * client saves the same again when it shuts down.
	 */
	private void leaveForTheRealRestart(ClientGameTestContext context) {
		context.runOnClient(c -> {
			state().deselect();
			Mirror.TestHooks.useDefaultSources();
		});
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		openScreen(context);
		click(context, rowX(), rowY(0)); // "Test pattern", listed first
		context.waitFor(c -> texture().hasPicture());
		click(context, PANEL.x() + 180, PANEL.y() + 494); // Reset position and size
		Ui.drag(context, 300, 200, 576, 346); // to (300, 170)
		Ui.drag(context, 941, 531, 1101, 621); // 800 × 450
		click(context, sliderX(80), sliderY());
		IntRect rect = mirrorRect(context);
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTick();
		JsonObject saved = savedConfig();
		checks.note("left for the real restart: mirror " + rect + ", config " + saved);
		check(new IntRect(300, 170, 800, 450).equals(rect) && saved.get("opacity").getAsInt() == 80
				&& saved.get("selectedApp").getAsString().equals("Mirror")
				&& saved.get("selectedTitle").getAsString().equals("Test pattern"),
				"saved for the real restart: the test pattern at (300, 170) 800 × 450, 80 %");
	}

	// ---- Checks on screenshots ----

	private void panelMatchesOffscreen(ClientGameTestContext context, Shot shot) {
		int[] result = Ui.panelAgainstOffscreen(context, shot);
		check(result[0] > 190_000 && result[1] == 0, shot.name() + ": the panel's " + result[0]
				+ " opaque pixels equal the offscreen paint (" + result[1] + " differ)");
	}

	/**
	 * A snap guide over the world where nothing else covers it: the 1 px accent line exactly, the band
	 * {@code color/frame/guide-edge} (black 35 %) over the world pixel by pixel. What the mirror and its chrome cover
	 * (an active handle reaches 10 px past its corner) and the panel are left out.
	 */
	private void guideOverWorld(Shot shot, Shot world, Guide guide, IntRect mirror) {
		SnapGuide.Guide drawn = guide.orientation() == Guide.Orientation.VERTICAL
				? SnapGuide.vertical(guide.position(), FB_H, 1f) : SnapGuide.horizontal(guide.position(), FB_W, 1f);
		Rect covered = new Rect(mirror.x() - 10, mirror.y() - 10, mirror.width() + 20, mirror.height() + 20);
		Rect panel = new Rect(PANEL.x() - 1, PANEL.y() - 1, PANEL.width() + 2, PANEL.height() + 2);
		double alpha = (SnapGuide.BAND_COLOR >>> 24) / 255.0;
		int checked = 0;
		int wrong = 0;
		int worst = 0;
		Rect band = drawn.band();
		for (int y = band.y(); y < band.bottom(); y++) {
			for (int x = band.x(); x < band.right(); x++) {
				if (covered.contains(x, y) || panel.contains(x, y)) {
					continue;
				}
				int expected = drawn.line().contains(x, y) ? ACCENT : Shot.mix(0, world.rgb(x, y), alpha);
				int diff = Shot.maxChannelDiff(shot.rgb(x, y), expected);
				worst = Math.max(worst, diff);
				checked++;
				if (diff > (drawn.line().contains(x, y) ? 0 : COLOUR_SLACK)) {
					wrong++;
				}
			}
		}
		check(checked > 1000 && wrong == 0, String.format(Locale.ROOT, "%s: %s guide at %d: band %s and line %s over "
				+ "the world, %d pixels checked, %d wrong (largest difference %d)", shot.name(),
				guide.orientation().name().toLowerCase(Locale.ROOT), guide.position(), band, drawn.line(), checked, wrong,
				worst));
	}

	/** The four handles' opaque pixels (bodies) equal the offscreen paint; {@code active} drawn active (or null). */
	private void handlesMatchOffscreen(ClientGameTestContext context, Shot shot, IntRect mirror, Corner active) {
		int[] result = context.computeOnClient(c -> {
			ChromePainter chrome = new ChromePainter(1f);
			Rect frame = new Rect(mirror.x(), mirror.y(), mirror.width(), mirror.height());
			int opaque = 0;
			int differing = 0;
			for (Corner corner : Corner.values()) {
				Rect at = chrome.handleRect(corner, frame, corner == active);
				int[] r = Ui.opaqueAgainst(shot, chrome.handle(corner == active), at.x(), at.y());
				opaque += r[0];
				differing += r[1];
			}
			return new int[] {opaque, differing};
		});
		check(result[0] > 400 && result[1] == 0, shot.name() + ": the handles' " + result[0] + " opaque pixels equal the "
				+ "offscreen paint" + (active == null ? "" : " (" + active + " active)") + " (" + result[1] + " differ)");
	}

	/**
	 * The frame's empty state is the offscreen paint drawn over the world: every pixel of the frame, but the handles,
	 * is the column (premultiplied) over the 82 % fill over the world pixel.
	 */
	private void frameMatchesOffscreen(ClientGameTestContext context, Shot shot, Shot world, IntRect frame,
			EmptyStatePainter.Kind kind, Corner active) {
		int[] result = context.computeOnClient(c -> {
			EmptyStatePainter.Column column = new EmptyStatePainter(1f, I18n::get).paint(kind, frame.width(),
					frame.height());
			ChromePainter chrome = new ChromePainter(1f);
			Rect mirror = new Rect(frame.x(), frame.y(), frame.width(), frame.height());
			List<Rect> handles = new ArrayList<>();
			for (Corner corner : Corner.values()) {
				handles.add(chrome.handleRect(corner, mirror, corner == active));
			}
			int fill = Tokens.COLOR_EMPTY_STATE_FILL;
			double fillAlpha = (fill >>> 24) / 255.0;
			try (UiCanvas image = column.image()) {
				int[] px = image.pixels();
				int wrong = 0;
				int worst = 0;
				int checked = 0;
				for (int y = frame.y(); y < frame.bottom(); y++) {
					for (int x = frame.x(); x < frame.right(); x++) {
						int fx = x;
						int fy = y;
						if (handles.stream().anyMatch(h -> h.contains(fx, fy))) {
							continue;
						}
						int under = Shot.mix(fill & 0xFFFFFF, world.rgb(x, y), fillAlpha);
						int cx = x - frame.x() - column.x();
						int cy = y - frame.y() - column.y();
						if (cx >= 0 && cy >= 0 && cx < image.width() && cy < image.height()) {
							under = Shot.overPremultiplied(px[cy * image.width() + cx], under);
						}
						int diff = Shot.maxChannelDiff(shot.rgb(x, y), under);
						worst = Math.max(worst, diff);
						checked++;
						if (diff > COLOUR_SLACK) {
							wrong++;
						}
					}
				}
				return new int[] {checked, wrong, worst};
			}
		});
		check(result[0] > 10_000 && result[1] == 0, String.format(Locale.ROOT, "%s: the %s empty state in %s is the "
				+ "offscreen paint over the 82 %% fill over the world: %d pixels, %d wrong (largest difference %d)",
				shot.name(), kind, frame, result[0], result[1], result[2]));
	}

	// ---- Helpers ----

	private static void openScreen(ClientGameTestContext context) {
		context.setScreen(MirrorSettingsScreen::new);
		context.waitTicks(2);
		pointer(context, AWAY_X, AWAY_Y);
	}

	private static void closeScreen(ClientGameTestContext context) {
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(2);
	}

	/** "Reset position and size", from code (the button itself is tested in MirrorSettingsGameTest). */
	private static void resetMirror(ClientGameTestContext context) {
		context.runOnClient(c -> state().resetMirrorRect());
		context.waitTicks(2);
	}

	/** New fake windows with nothing selected (so no saved selection is re-attached) and the list filled. */
	private static void useSources(ClientGameTestContext context, FakeWindowSource source) {
		context.runOnClient(c -> {
			state().deselect();
			Mirror.TestHooks.useSources(List.of(source));
		});
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		context.waitTicks(2);
	}

	private static boolean near(double a, double b) {
		return Math.abs(a - b) < 1e-12;
	}

	private Shot shot(ClientGameTestContext context, String name) {
		Shot shot = Shot.take(context, name);
		Checks.require(shot.width() == FB_W && shot.height() == FB_H, name + " is " + shot.width() + " × " + shot.height());
		return shot;
	}

	private void check(boolean condition, String what) {
		checks.check(condition, what);
	}
}
