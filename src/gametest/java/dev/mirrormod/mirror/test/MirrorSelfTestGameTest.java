package dev.mirrormod.mirror.test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.core.MirrorStatus;
import dev.mirrormod.mirror.selftest.CaptureCheck;
import dev.mirrormod.mirror.selftest.SelfTest;
import dev.mirrormod.mirror.selftest.SelfTestRunner;
import dev.mirrormod.mirror.selftest.TestWindowProcess;

/**
 * The self-test, as far as the Mac can go: {@code /mirror selftest} typed into chat in a world while the test pattern
 * is mirrored; then the chat lines (PASS for steps 1 and 2, SKIP "not Windows" for 3 to 5, one final line),
 * {@value SelfTest#REPORT_FILE} in the game folder with its five sections and no window titles, the mirror still live,
 * and a screenshot of the chat. Also starts the test window process once from the class path the mod resolves at run
 * time ({@link CaptureCheck#testWindowClasspath()}: class directories in a development run, the mod jar in a
 * production run) on this Java runtime and waits for its READY line, which the Mac's self-test never does. Results in
 * {@code mirror-selftest-gametest.txt} in the game folder.
 */
@SuppressWarnings("UnstableApiUsage")
public class MirrorSelfTestGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror/gametest");
	/** The self-test takes about a second on the Mac (no capture); allow far more. */
	private static final int SELF_TEST_TIMEOUT_TICKS = 30 * 20;

	private final List<String> report = new ArrayList<>();
	private final List<String> failures = new ArrayList<>();

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitForScreen(TitleScreen.class);
		context.getInput().resizeWindow(1920, 1080);
		context.waitTicks(2);
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			selfTest(context);
			testWindowFromTheModsClasspath();
			context.setScreen(() -> null);
		} finally {
			writeReport();
		}
		if (!failures.isEmpty()) {
			throw new AssertionError("Self-test checks failed: " + String.join("; ", failures));
		}
	}

	private void selfTest(ClientGameTestContext context) {
		// A live mirror, as a user would have one; earlier tests may have left any state behind.
		context.runOnClient(c -> Mirror.TestHooks.useDefaultSources());
		context.waitFor(c -> state().listMode() == MirrorState.ListMode.ROWS);
		context.runOnClient(c -> state().setEnabled(true));
		check(context.computeOnClient(c -> Mirror.TestHooks.select("Test pattern")), "Test pattern selected");
		context.waitFor(c -> state().status().kind() == MirrorStatus.Kind.LIVE);
		List<String> titles = context.computeOnClient(c -> state().windows().stream()
				.flatMap(w -> List.of(w.title(), w.displayTitle()).stream()).distinct().toList());

		Path reportFile = FabricLoader.getInstance().getGameDir().resolve(SelfTest.REPORT_FILE);
		try {
			Files.deleteIfExists(reportFile);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		context.runOnClient(c -> c.gui.hud.getChat().clearMessages(false));

		// Typed into chat as a user would: the command runs inside ChatScreen's Enter handler.
		context.setScreen(() -> new ChatScreen("", false));
		context.getInput().typeChars("/mirror selftest");
		context.getInput().pressKey(GLFW.GLFW_KEY_ENTER);
		long start = System.nanoTime();
		int ticks = context.waitFor(c -> !SelfTestRunner.isRunning() && SelfTestRunner.lastResult() != null,
				SELF_TEST_TIMEOUT_TICKS);
		context.waitTicks(5); // the last chat lines are added on the render thread
		report.add(String.format("self-test finished after %d ticks (%.1f s)", ticks, (System.nanoTime() - start) / 1e9));

		List<String> chat = context.computeOnClient(c -> chatLines(c.gui.hud.getChat()));
		report.add("chat:");
		chat.forEach(line -> report.add("  " + line));
		check(chat.size() == 7, "7 chat lines (start, five steps, result), got " + chat.size());
		check(chat.getFirst().startsWith("Mirror self-test: running"), "first line says it is running");
		check(chat.get(1).startsWith("PASS 1 Environment: "), "step 1 PASS");
		check(chat.get(2).startsWith("PASS 2 UI drawing: Geist fonts loaded, a line rasterized"), "step 2 PASS");
		for (int step = 3; step <= 5; step++) {
			String name = SelfTest.STEP_NAMES.get(step - 1);
			check(chat.get(step).startsWith("SKIP " + step + " " + name + ": not Windows ("), "step " + step + " SKIP, not Windows");
		}
		check(chat.get(6).equals("Mirror self-test: PASS: 2 PASS, 0 FAIL, 3 SKIP. Report: " + SelfTest.REPORT_FILE),
				"result line");
		check(chat.stream().noneMatch(line -> line.contains("paused")), "nothing to pause when the capture is skipped");

		check(Files.isRegularFile(reportFile), SelfTest.REPORT_FILE + " written to the game folder");
		try {
			List<String> lines = Files.readAllLines(reportFile);
			report.add(SelfTest.REPORT_FILE + ": " + lines.size() + " lines");
			check(lines.getFirst().equals("Mirror self-test report"), "report title");
			check(lines.contains("Result: PASS: 2 PASS, 0 FAIL, 3 SKIP"), "report result line");
			List<String> headings = List.of("[1/5] Environment: PASS", "[2/5] UI drawing: PASS", "[3/5] Window list: SKIP",
					"[4/5] Capture: SKIP", "[5/5] Cleanup: SKIP");
			int last = -1;
			for (String heading : headings) {
				int at = lines.indexOf(heading);
				check(at > last, "section \"" + heading + "\" in order");
				last = at;
			}
			String text = String.join("\n", lines);
			// The backend the game runs on ("OpenGL" by default, "Vulkan" when options.txt prefers it).
			String backend = context.computeOnClient(c -> RenderSystem.getDevice().getDeviceInfo().backendName());
			for (String expected : List.of("Versions: Mirror ", "Java: ", "Graphics: " + backend,
					"Framebuffer: 1920 × 1080", "Mirror UI scale: 1.0", "Display scaling: ", "Native layer: unavailable",
					"Fonts: Geist", "Upload: UiTexture ")) {
				check(text.contains(expected), "report mentions \"" + expected + "\"");
			}
			for (String title : titles) {
				check(!text.contains(title), "no window title in the report (\"" + title + "\")");
			}
			check(!text.contains(System.getProperty("user.home")), "the home directory is shown as ~");
		} catch (IOException e) {
			failures.add("cannot read " + reportFile + ": " + e);
		}

		MirrorStatus status = context.computeOnClient(c -> state().status());
		check(status.kind() == MirrorStatus.Kind.LIVE, "the mirror is still live after the self-test (" + status.kind() + ")");

		// The chat screen shows every line regardless of fading.
		context.setScreen(() -> new ChatScreen("", false));
		context.waitTicks(2);
		Path shot = context.takeScreenshot(TestScreenshotOptions.of("selftest-chat").disableCounterPrefix());
		report.add("screenshot: " + shot.toAbsolutePath());
		context.setScreen(() -> null);
	}

	/** The test window from the class path the mod resolves at run time, on this runtime's Java: READY within 10 s. */
	private void testWindowFromTheModsClasspath() {
		String classpath = CaptureCheck.testWindowClasspath();
		Path java = CaptureCheck.currentJava();
		boolean jar = classpath.endsWith(".jar") && !classpath.contains(File.pathSeparator);
		report.add("test window class path (" + (jar ? "the mod jar" : "class directories") + "): " + classpath);
		report.add("test window Java: " + java);
		try (TestWindowProcess window = TestWindowProcess.start(java, classpath, List.of(), Map.of(), "gametest", 10,
				40, 40, 320, 180)) {
			boolean ready = window.awaitReady(Duration.ofSeconds(10));
			report.add("test window: " + (ready ? "READY" : "no READY") + "; output: " + window.recentOutput());
			check(ready, "the test window started from " + classpath + " and reported READY");
			check(window.end(Duration.ofSeconds(3)), "the test window exits when its input closes");
		} catch (IOException | InterruptedException e) {
			failures.add("starting the test window failed: " + e);
		}
	}

	/** Chat messages, oldest first, as plain text. {@code allMessages} has no accessor; the names are Mojang's own. */
	private static List<String> chatLines(ChatComponent chat) {
		try {
			Field field = ChatComponent.class.getDeclaredField("allMessages");
			field.setAccessible(true);
			@SuppressWarnings("unchecked")
			List<GuiMessage> messages = (List<GuiMessage>) field.get(chat);
			return messages.reversed().stream().map(m -> m.content().getString()).toList();
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("cannot read the chat", e);
		}
	}

	private static MirrorState state() {
		return Mirror.get().state();
	}

	private void check(boolean condition, String what) {
		report.add((condition ? "PASS " : "FAIL ") + what);
		if (!condition) {
			failures.add(what);
			LOGGER.error("Self-test game test check failed: {}", what);
		}
	}

	private void writeReport() {
		Path file = FabricLoader.getInstance().getGameDir().resolve("mirror-selftest-gametest.txt");
		try {
			Files.write(file, report);
			LOGGER.info("Self-test game test results written to {}", file.toAbsolutePath());
		} catch (IOException e) {
			throw new AssertionError("Cannot write " + file, e);
		}
	}
}
