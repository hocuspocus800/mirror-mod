package dev.mirrormod.mirror.selftest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.DeviceInfo;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;

import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.selftest.CaptureCheck.Outcome;
import dev.mirrormod.mirror.ui.gpu.UiTexture;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * {@code /mirror selftest} in the game: runs {@link SelfTest} on a daemon thread of its own (it takes 5 to 20 seconds
 * and must never block the render thread or the window-listing worker), hops to the render thread only for what needs
 * it (the game's facts, the texture upload, pausing and restoring the user's mirror, chat lines), each hop with a
 * timeout, prints one line per step in chat and writes {@value SelfTest#REPORT_FILE} to the game folder. Catches
 * everything: a self-test problem never reaches the game.
 *
 * <p>The user's mirror is paused for the capture steps with {@link MirrorState#holdCapture}: nothing is captured, and
 * the toggle, the selection and what is saved stay as they are (so the toggle shown, and saved, is never off because
 * of the self-test). The hold is always released after the capture steps, also when the pause timed out: the
 * render thread runs the two hops in the order they were submitted.
 */
public final class SelfTestRunner implements SelfTest.Host {
	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror");
	private static final long RENDER_THREAD_TIMEOUT_SECONDS = 10;
	private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("mirror", "selftest_text");
	private static final AtomicBoolean RUNNING = new AtomicBoolean();

	private static volatile SelfTest.Result lastResult;
	/** The state whose capture the running self-test holds. Render thread only. */
	private static MirrorState heldState;

	private final Minecraft minecraft;

	private SelfTestRunner(Minecraft minecraft) {
		this.minecraft = minecraft;
	}

	/** Starts the self-test unless one is running. Render thread (the command handler). Returns the command result. */
	public static int start(Minecraft minecraft) {
		if (!RUNNING.compareAndSet(false, true)) {
			chat(minecraft, prefix().append(Component.literal("the self-test is already running").withStyle(ChatFormatting.GRAY)));
			return 0;
		}
		chat(minecraft, prefix().append(Component.literal("running, this takes up to 20 seconds…").withStyle(ChatFormatting.GRAY)));
		Thread thread = new Thread(() -> {
			try {
				new SelfTestRunner(minecraft).runAndReport();
			} catch (Throwable t) {
				LOGGER.warn("Mirror: the self-test failed", t);
				chat(minecraft, prefix().append(Component.literal("the self-test failed: " + t).withStyle(ChatFormatting.RED)));
			} finally {
				RUNNING.set(false);
			}
		}, "Mirror self-test");
		thread.setDaemon(true);
		thread.start();
		return 1;
	}

	/** Whether a self-test is running. */
	public static boolean isRunning() {
		return RUNNING.get();
	}

	/** The result of the last finished self-test, or null. For the client game tests. */
	public static SelfTest.Result lastResult() {
		return lastResult;
	}

	private void runAndReport() {
		SelfTest.Result result = SelfTest.run(this, CaptureSources.platform(), SelfTest.Options.defaults());
		lastResult = result;
		LOGGER.info("Mirror: self-test {}", result.verdict());
		MutableComponent done = prefix().append(Component.literal(result.verdict())
				.withStyle(result.passed() ? ChatFormatting.GREEN : ChatFormatting.RED));
		try {
			Path file = SelfTest.writeReport(FabricLoader.getInstance().getGameDir(), result);
			// The log is often sent along with the report: the home directory (the user name) as ~ here too.
			LOGGER.info("Mirror: self-test report written to {}",
					SelfTest.withoutHome(file.toAbsolutePath().toString(), System.getProperty("user.home")));
			done.append(Component.literal(". Report: ").withStyle(ChatFormatting.GRAY))
					.append(Component.literal(SelfTest.REPORT_FILE).withStyle(style -> style.withUnderlined(true)
							.withClickEvent(new ClickEvent.OpenFile(file.toAbsolutePath()))));
		} catch (Exception e) {
			LOGGER.warn("Mirror: could not write the self-test report", e);
			done.append(Component.literal(". The report could not be written: " + e).withStyle(ChatFormatting.RED));
		}
		chat(minecraft, done);
	}

	// ---- SelfTest.Host ----

	@Override
	public Optional<GameFacts> gameFacts() throws Exception {
		return Optional.of(onRenderThread(() -> {
			Window window = minecraft.getWindow();
			DeviceInfo device = RenderSystem.getDevice().getDeviceInfo();
			float[] scaleX = new float[1];
			float[] scaleY = new float[1];
			GLFW.glfwGetWindowContentScale(window.handle(), scaleX, scaleY);
			long nativeWindow = System.getProperty("os.name", "").startsWith("Windows")
					? GLFWNativeWin32.glfwGetWin32Window(window.handle()) : 0;
			String renderer = device.name() + " (" + device.vendorName() + "), driver " + device.driverInfo() + ", "
					+ device.type().toString().toLowerCase(Locale.ROOT);
			return new GameFacts(versions(), device.backendName(), renderer, window.getWidth(), window.getHeight(),
					window.getGuiScale(), scaleX[0], scaleY[0], nativeWindow);
		}));
	}

	@Override
	public Optional<String> upload(UiCanvas canvas) throws Exception {
		return Optional.of(onRenderThread(() -> {
			UiTexture texture = new UiTexture(TEXTURE_ID);
			try {
				texture.upload(canvas);
				if (!texture.hasContents() || texture.width() != canvas.width() || texture.height() != canvas.height()) {
					throw new IllegalStateException("the texture is " + texture.width() + " × " + texture.height());
				}
				return String.format(Locale.ROOT, "UiTexture %d × %d on the render thread (%s), RGBA convert %.2f ms,"
								+ " GPU upload %.2f ms", texture.width(), texture.height(),
						RenderSystem.getDevice().getDeviceInfo().backendName(), texture.lastConvertNanos() / 1e6,
						texture.lastUploadNanos() / 1e6);
			} finally {
				texture.release();
			}
		}));
	}

	@Override
	public boolean pauseMirror() throws Exception {
		return onRenderThread(() -> {
			Mirror mirror = Mirror.get();
			if (mirror == null) {
				return false;
			}
			MirrorState state = mirror.state();
			boolean capturing = state.session() != null;
			state.holdCapture(true);
			heldState = state;
			if (capturing) {
				chat(minecraft, prefix().append(Component.literal("your mirror is paused during the capture test")
						.withStyle(ChatFormatting.GRAY)));
			}
			return capturing;
		});
	}

	@Override
	public void resumeMirror() throws Exception {
		onRenderThread(() -> {
			releaseHeld();
			return null;
		});
	}

	@Override
	public void stepFinished(SelfTest.Step step) {
		LOGGER.info("Mirror: self-test {}", step.line());
		ChatFormatting colour = switch (step.outcome()) {
			case PASS -> ChatFormatting.GREEN;
			case FAIL -> ChatFormatting.RED;
			case SKIP -> ChatFormatting.GRAY;
		};
		MutableComponent line = Component.literal(step.outcome().name()).withStyle(colour, ChatFormatting.BOLD)
				.append(Component.literal(" " + step.number() + " " + step.name()).withStyle(ChatFormatting.WHITE));
		if (!step.summary().isEmpty()) {
			line.append(Component.literal(": " + step.summary()).withStyle(step.outcome() == Outcome.FAIL
					? ChatFormatting.RED : ChatFormatting.GRAY));
		}
		chat(minecraft, line);
	}

	// ---- Helpers ----

	/** Lets the state the self-test held capture again (a state replaced or shut down meanwhile starts nothing). */
	private static void releaseHeld() {
		MirrorState state = heldState;
		heldState = null;
		if (state != null) {
			state.holdCapture(false);
		}
	}

	/** Runs {@code task} on the render thread and waits for it, at most {@value #RENDER_THREAD_TIMEOUT_SECONDS} s. */
	private <T> T onRenderThread(Supplier<T> task) throws Exception {
		return minecraft.submit(task).get(RENDER_THREAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
	}

	private static String versions() {
		FabricLoader loader = FabricLoader.getInstance();
		List<String> parts = new ArrayList<>();
		for (String[] mod : new String[][] {
				{"mirror", "Mirror"}, {"minecraft", "Minecraft"}, {"fabricloader", "Fabric Loader"}, {"fabric-api", "Fabric API"}}) {
			parts.add(mod[1] + " " + loader.getModContainer(mod[0])
					.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("not loaded"));
		}
		return String.join(", ", parts) + (loader.isDevelopmentEnvironment() ? " (development environment)" : "");
	}

	private static MutableComponent prefix() {
		return Component.literal("Mirror self-test: ").withStyle(ChatFormatting.AQUA);
	}

	/** Adds a line to chat on the render thread (from any thread). */
	private static void chat(Minecraft minecraft, Component line) {
		minecraft.execute(() -> minecraft.gui.hud.getChat().addClientSystemMessage(line));
	}
}
