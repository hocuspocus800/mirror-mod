package dev.mirrormod.mirror.render;

import java.util.function.Supplier;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.mirrormod.mirror.MirrorClient;
import dev.mirrormod.mirror.core.MirrorGeometry;
import dev.mirrormod.mirror.core.MirrorState;

/**
 * The mirror on the HUD with the settings closed: the picture at its saved place and opacity, no outline, no handles.
 *
 * <p>{@link #register} attaches it right before vanilla chat, so it inherits chat's condition (drawn only while the HUD
 * is not hidden with F1, and not under the level loading screen) and chat, which starts a new stratum, is drawn on
 * top of it. Drawn only while the toggle is on, a window is selected and a picture of its session exists (so the mirror
 * disappears when the window closes); skipped while a {@link DrawsMirror} screen is open, because that screen draws
 * the mirror itself. Uploads do not happen here but once per frame before the GUI is extracted, so they continue under
 * screens and with the HUD hidden.
 */
public final class MirrorHudElement implements HudElement {
	public static final Identifier ID = Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "mirror");

	private final Supplier<MirrorState> state;
	private final MirrorTexture texture;

	private MirrorHudElement(Supplier<MirrorState> state, MirrorTexture texture) {
		this.state = state;
		this.texture = texture;
	}

	/** Attaches the element before {@link VanillaHudElements#CHAT}; {@code state} is read every frame. */
	public static void register(Supplier<MirrorState> state, MirrorTexture texture) {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, ID, new MirrorHudElement(state, texture));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		MirrorState mirror = state.get();
		if (minecraft.gui.screen() instanceof DrawsMirror || !mirror.isEnabled() || mirror.selected() == null
				|| !texture.hasPicture()) {
			return;
		}
		MirrorGeometry geometry = MirrorRenderer.geometry(minecraft.getWindow());
		if (geometry != null) {
			MirrorRenderer.draw(graphics, texture, mirror.mirrorRect(geometry), mirror.opacity());
		}
	}
}
