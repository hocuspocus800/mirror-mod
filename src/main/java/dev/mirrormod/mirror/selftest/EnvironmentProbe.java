package dev.mirrormod.mirror.selftest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.PlatformDiagnostics;
import dev.mirrormod.mirror.ui.UiScale;

/**
 * Self-test step 1, Environment: the OS and its build, the Java runtime, the graphics backend and renderer, the
 * framebuffer, the Mirror UI scale picked for it, the display scaling of the game's monitor and how the native layer
 * loaded. Minecraft-free: the game's own facts come in as {@link GameFacts} (absent outside the game, as in the
 * Windows CI job).
 */
public final class EnvironmentProbe {
	/** 100 % display scaling. */
	public static final int DEFAULT_DPI = 96;

	private EnvironmentProbe() {
	}

	/**
	 * @param lines      the report lines
	 * @param summary    one line for chat
	 * @param problem    why the step fails, or {@code null} when it passes
	 * @param displayDpi the DPI of the game's window (or, outside the game, the system DPI); -1 if unknown
	 */
	public record Facts(List<String> lines, String summary, String problem, int displayDpi) {
		public Facts {
			lines = List.copyOf(lines);
		}
	}

	/**
	 * @param game     the game's facts, {@code null} outside the game
	 * @param platform {@link dev.mirrormod.mirror.capture.CaptureSources#platform()}
	 * @param windows  whether this is Windows (where the native layer has to load)
	 */
	public static Facts collect(GameFacts game, CaptureSource platform, boolean windows) {
		List<String> lines = new ArrayList<>();
		List<String> summary = new ArrayList<>();
		PlatformDiagnostics diagnostics = platform instanceof PlatformDiagnostics d ? d : null;

		lines.add("Versions: " + (game == null ? "outside the game" : game.versions()));
		String os = System.getProperty("os.name") + " " + System.getProperty("os.version") + " ("
				+ System.getProperty("os.arch") + ")";
		lines.add("OS: " + os);
		String osVersion = diagnostics == null ? null : diagnostics.osVersion();
		if (osVersion != null) {
			lines.add("Windows version: " + osVersion);
		}
		summary.add(osVersion != null ? osVersion : System.getProperty("os.name") + " " + System.getProperty("os.version"));

		lines.add("Java: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + "), "
				+ System.getProperty("java.runtime.name") + " " + System.getProperty("java.runtime.version") + ", VM "
				+ System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version"));
		lines.add("java.home: " + System.getProperty("java.home"));
		lines.add("Java for the test window: " + CaptureCheck.currentJava());
		summary.add("Java " + System.getProperty("java.version"));

		int displayDpi = -1;
		if (game != null) {
			lines.add("Graphics: " + game.backend() + ", " + game.renderer());
			lines.add("Framebuffer: " + game.framebufferWidth() + " × " + game.framebufferHeight() + ", Minecraft GUI scale "
					+ game.guiScale());
			String uiScale = game.framebufferWidth() > 0 && game.framebufferHeight() > 0
					? UiScale.format(UiScale.forFramebuffer(game.framebufferWidth(), game.framebufferHeight()))
					: "none (no framebuffer)";
			lines.add("Mirror UI scale: " + uiScale);
			int windowDpi = diagnostics != null && game.nativeWindow() != 0
					? diagnostics.dpiForWindowHandle(game.nativeWindow()) : -1;
			displayDpi = windowDpi;
			lines.add("Display scaling: " + (windowDpi > 0 ? "game window " + dpi(windowDpi) + ", " : "")
					+ String.format(Locale.ROOT, "GLFW content scale %.2f × %.2f (%d %%)", game.contentScaleX(),
					game.contentScaleY(), Math.round(game.contentScaleX() * 100)));
			summary.add(game.backend());
			summary.add(game.framebufferWidth() + " × " + game.framebufferHeight());
			summary.add("UI scale " + uiScale);
			summary.add("display " + (windowDpi > 0 ? percent(windowDpi) : Math.round(game.contentScaleX() * 100)) + " %");
		} else {
			lines.add("Graphics, framebuffer, UI scale: outside the game");
		}
		int systemDpi = diagnostics == null ? -1 : diagnostics.systemDpi();
		if (systemDpi > 0) {
			lines.add("System DPI: " + dpi(systemDpi));
			if (displayDpi <= 0) {
				displayDpi = systemDpi;
			}
		}

		lines.add("Native layer: " + platform.id() + ", " + platform.describe());
		String problem = null;
		if (platform.isAvailable()) {
			summary.add("capture layer loaded");
		} else if (windows) {
			problem = "the capture layer did not load: " + platform.describe();
			summary.add("capture layer NOT loaded (" + platform.describe() + ")");
		} else {
			summary.add("no capture here");
		}
		return new Facts(lines, String.join(", ", summary), problem, displayDpi);
	}

	/** {@code "144 DPI (150 %)"}. */
	static String dpi(int dpi) {
		return dpi + " DPI (" + percent(dpi) + " %)";
	}

	static long percent(int dpi) {
		return Math.round(dpi * 100.0 / DEFAULT_DPI);
	}
}
