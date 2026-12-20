package dev.mirrormod.mirror;

import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.render.MirrorHudElement;
import dev.mirrormod.mirror.selftest.SelfTestRunner;
import dev.mirrormod.mirror.ui.screen.MirrorSettingsScreen;

/**
 * The entrypoint: starts {@link Mirror} and wires it to the game.
 * <ul>
 *   <li>{@code /mirror} opens the settings screen ({@link MirrorSettingsScreen}) on the next client tick;
 *       {@code /mirror selftest} runs the self-test ({@link SelfTestRunner}).</li>
 *   <li>Once per rendered frame, {@link LevelExtractionEvents#END_EXTRACTION} (after the level's render state is
 *       extracted, before the GUI's) runs {@link Mirror#onFrame}: state tick and picture upload. It fires for every
 *       frame that renders the level, also under screens and with the HUD hidden, and only then: outside a level there
 *       is no HUD or settings screen to show the mirror. Fabric has no per-frame event that is not tied to the level.</li>
 *   <li>While no world is loaded, each client tick stops capturing ({@link Mirror#onNoWorld}); the next frame in a
 *       world starts it again.</li>
 *   <li>The HUD element draws the mirror below chat ({@link MirrorHudElement}).</li>
 *   <li>{@code CLIENT_STOPPING} saves the settings and releases everything.</li>
 * </ul>
 */
public class MirrorClient implements ClientModInitializer {
	public static final String MOD_ID = "mirror";
	public static final Logger LOGGER = LoggerFactory.getLogger("Mirror");

	/** A screen to open at the end of the next client tick (render thread). */
	private static Supplier<Screen> pendingScreen;

	@Override
	public void onInitializeClient() {
		FabricLoader loader = FabricLoader.getInstance();
		Mirror mirror = Mirror.start(loader.getConfigDir(), loader.isDevelopmentEnvironment());

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				ClientCommands.literal("mirror").executes(context -> {
					// The command runs inside ChatScreen's Enter handler, which calls setScreen(null) right after;
					// a screen opened here would be closed at once. Open it on the next client tick instead.
					openNextTick(MirrorSettingsScreen::new);
					return 1;
				}).then(ClientCommands.literal("selftest")
						.executes(context -> SelfTestRunner.start(context.getSource().getClient())))));
		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			openPendingScreen(minecraft);
			if (minecraft.level == null) {
				mirror.onNoWorld();
			}
		});
		LevelExtractionEvents.END_EXTRACTION.register(context -> mirror.onFrame(Minecraft.getInstance().getWindow()));
		MirrorHudElement.register(mirror::state, mirror.texture());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> mirror.stop());
		LOGGER.info("Mirror initialized");
	}

	/**
	 * Opens a screen at the end of the next client tick, if a world is still loaded then (a kick or a lost connection
	 * in between drops it, so it never covers the disconnect screen). Call on the render thread.
	 */
	public static void openNextTick(Supplier<Screen> screen) {
		pendingScreen = screen;
	}

	private static void openPendingScreen(Minecraft minecraft) {
		Supplier<Screen> screen = pendingScreen;
		if (screen != null) {
			pendingScreen = null;
			if (minecraft.level != null) {
				minecraft.gui.setScreen(screen.get());
			}
		}
	}
}
