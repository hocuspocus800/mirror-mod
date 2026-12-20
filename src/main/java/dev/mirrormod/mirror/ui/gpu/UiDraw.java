package dev.mirrormod.mirror.ui.gpu;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Draws {@link UiTexture}s and plain rectangles in framebuffer pixels, ignoring Minecraft's GUI Scale.
 *
 * <p>The GUI projection is {@code ortho(framebufferWidth / guiScale, framebufferHeight / guiScale)}, so scaling the
 * pose by {@code 1 / guiScale} makes integer blit and fill coordinates exact framebuffer pixels. With a 1:1 size
 * and the texture's NEAREST sampler, every texel lands on exactly one pixel at any GUI Scale.
 */
public final class UiDraw {
	private UiDraw() {
	}

	/**
	 * Records a 1:1 blit of the whole texture with its top-left corner at framebuffer pixel ({@code fbX}, {@code fbY}).
	 * {@code opacity} in [0, 1] multiplies the premultiplied texture (all four channels, as premultiplied alpha
	 * needs).
	 */
	public static void blit(GuiGraphicsExtractor graphics, UiTexture texture, int fbX, int fbY, float opacity) {
		if (!texture.hasContents()) {
			return;
		}
		Window window = Minecraft.getInstance().getWindow();
		int a = Math.round(Math.clamp(opacity, 0f, 1f) * 255f);
		int tint = (a << 24) | (a << 16) | (a << 8) | a;
		int w = texture.width();
		int h = texture.height();
		graphics.pose().pushMatrix();
		graphics.pose().scale(1f / window.getGuiScale());
		graphics.blit(RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA, texture.id(), fbX, fbY, 0f, 0f, w, h, w, h, tint);
		graphics.pose().popMatrix();
	}

	/**
	 * Records a rectangle of framebuffer pixels, top-left at ({@code fbX}, {@code fbY}), filled with a straight-alpha
	 * ARGB colour (the GUI pipeline blends it over what is below). Nothing for an empty rectangle.
	 */
	public static void fill(GuiGraphicsExtractor graphics, int fbX, int fbY, int width, int height, int argb) {
		if (width <= 0 || height <= 0) {
			return;
		}
		Window window = Minecraft.getInstance().getWindow();
		graphics.pose().pushMatrix();
		graphics.pose().scale(1f / window.getGuiScale());
		graphics.fill(fbX, fbY, fbX + width, fbY + height, argb);
		graphics.pose().popMatrix();
	}
}
