package dev.mirrormod.mirror.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.resources.language.I18n;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.render.MirrorTexture;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.panel.PanelLayout;
import dev.mirrormod.mirror.ui.panel.PanelPainter;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.screen.MirrorSettingsScreen;

/**
 * What the settings-screen game tests share: real mouse input in framebuffer pixels (in a client game test the
 * window's screen coordinates are framebuffer pixels), where the panel's controls are at its default spot in a
 * 1920 × 1080 window, the mod's state, the saved config file, and the panel check against the offscreen paint. Call
 * from the test thread.
 */
final class Ui {
	/** The panel's default spot at 1920 × 1080: 24 from the right, centred vertically. */
	static final IntRect PANEL = new IntRect(1536, 252, 360, 575);
	/** The default mirror at 1920 × 1080: 24 from the top and left, a third of the width, 16:9. */
	static final IntRect DEFAULT_MIRROR = new IntRect(24, 24, 640, 360);
	/** Where the pointer rests when nothing should be hovered. */
	static final double AWAY_X = 1200;
	static final double AWAY_Y = 900;

	private Ui() {
	}

	// ---- Input ----

	/** Moves the pointer and lets two frames see it. */
	static void pointer(ClientGameTestContext context, double x, double y) {
		context.getInput().setCursorPos(x, y);
		context.waitTicks(2);
	}

	/** A left click at a framebuffer point. */
	static void click(ClientGameTestContext context, double x, double y) {
		context.getInput().setCursorPos(x, y);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
	}

	/** Moves to ({@code x}, {@code y}) and holds the left button there. */
	static void press(ClientGameTestContext context, double x, double y) {
		context.getInput().setCursorPos(x, y);
		context.waitTick();
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
	}

	/** Lets go of the left button where the pointer is. */
	static void release(ClientGameTestContext context) {
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
	}

	/** Press at the first point, move to the second, let go there. */
	static void drag(ClientGameTestContext context, double x0, double y0, double x1, double y1) {
		press(context, x0, y0);
		pointer(context, x1, y1);
		release(context);
	}

	/** Centre x of the list rows of the panel at its default spot. */
	static double rowX() {
		return PANEL.x() + 22 + 309 / 2.0;
	}

	/** Centre y of the visible row {@code i} (0..4) of the panel at its default spot. */
	static double rowY(int i) {
		return PANEL.y() + 107 + 44 * i + 22;
	}

	/** Where the slider thumb's centre is for {@code value} (10..100), panel at its default spot. */
	static double sliderX(int value) {
		return PANEL.x() + 17 + 8 + (value - 10) / 90.0 * (326 - 16);
	}

	static double sliderY() {
		return PANEL.y() + 406 + 10;
	}

	/** The header toggle of the panel at its default spot. */
	static void clickToggle(ClientGameTestContext context) {
		click(context, PANEL.x() + 285, PANEL.y() + 29);
	}

	// ---- State ----

	/** The open settings screen, or null. */
	static MirrorSettingsScreen screen(ClientGameTestContext context) {
		return context.computeOnClient(c -> c.gui.screen() instanceof MirrorSettingsScreen s ? s : null);
	}

	static MirrorState state() {
		return Mirror.get().state();
	}

	static MirrorTexture texture() {
		return Mirror.get().texture();
	}

	/** The mirror rectangle on the current framebuffer. */
	static IntRect mirrorRect(ClientGameTestContext context) {
		return context.computeOnClient(c -> state().mirrorRect(MirrorRenderer.geometry(c.getWindow())));
	}

	/** {@code config/mirror.json} as saved. */
	static JsonObject savedConfig() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("mirror.json");
		try {
			return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		} catch (IOException e) {
			throw new AssertionError("Cannot read " + file, e);
		}
	}

	// ---- Screenshots ----

	/**
	 * The opaque pixels of a premultiplied {@code canvas} whose top-left corner is drawn at ({@code x0}, {@code y0}),
	 * against the screenshot: returns {@code {opaque pixels compared, how many differ}}.
	 */
	static int[] opaqueAgainst(Shot shot, UiCanvas canvas, int x0, int y0) {
		int[] px = canvas.pixels();
		int opaque = 0;
		int differing = 0;
		for (int y = 0; y < canvas.height(); y++) {
			for (int x = 0; x < canvas.width(); x++) {
				int p = px[y * canvas.width() + x];
				int sx = x0 + x;
				int sy = y0 + y;
				if (p >>> 24 == 255 && sx >= 0 && sy >= 0 && sx < shot.width() && sy < shot.height()) {
					opaque++;
					if (shot.rgb(sx, sy) != (p & 0xFFFFFF)) {
						differing++;
					}
				}
			}
		}
		return new int[] {opaque, differing};
	}

	/**
	 * The accent outline exactly {@code 2·s} pixels wide just outside {@code mirror} on all four sides, probed 100 px
	 * in from the top-left corner, with no accent right outside it or on the mirror's own edge.
	 */
	static boolean outlineAround(Shot shot, IntRect mirror) {
		int accent = Tokens.COLOR_ACCENT & 0xFFFFFF;
		int width = UiScale.stroke(2, UiScale.forFramebuffer(shot.width(), shot.height()));
		int x = mirror.x() + 100;
		int y = mirror.y() + 100;
		boolean outline = true;
		for (int d = 1; d <= width; d++) {
			outline &= shot.rgb(mirror.x() - d, y) == accent && shot.rgb(mirror.right() - 1 + d, y) == accent;
			outline &= shot.rgb(x, mirror.y() - d) == accent && shot.rgb(x, mirror.bottom() - 1 + d) == accent;
		}
		return outline && shot.rgb(mirror.x() - width - 1, y) != accent && shot.rgb(mirror.x(), y) != accent;
	}

	/**
	 * The open screen's panel painted offscreen from the model it showed last frame, against the screenshot: returns
	 * {@code {opaque pixels compared, how many differ}}. The texture upload and the 1:1 blit must change nothing.
	 */
	static int[] panelAgainstOffscreen(ClientGameTestContext context, Shot shot) {
		return context.computeOnClient(c -> {
			MirrorSettingsScreen screen = (MirrorSettingsScreen) c.gui.screen();
			PanelLayout layout = new PanelLayout(UiScale.forFramebuffer(shot.width(), shot.height()));
			PanelPainter painter = new PanelPainter(layout, I18n::get);
			try (UiCanvas canvas = painter.newCanvas()) {
				painter.paint(canvas, screen.panelModel());
				return opaqueAgainst(shot, canvas, screen.panelRect().x() - layout.textureOffsetX(),
						screen.panelRect().y() - layout.textureOffsetY());
			}
		});
	}
}
