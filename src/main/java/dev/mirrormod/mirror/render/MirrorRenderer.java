package dev.mirrormod.mirror.render;

import org.joml.Matrix3x2f;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.util.ARGB;

import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorConfig;
import dev.mirrormod.mirror.core.MirrorGeometry;
import dev.mirrormod.mirror.ui.UiScale;

/**
 * Draws the mirror's picture into a rectangle of framebuffer pixels, at an opacity, ignoring Minecraft's GUI Scale.
 *
 * <p>One {@link BlitRenderState} on {@code GUI_TEXTURED} with the picture's view and its LINEAR clamp sampler, the
 * whole texture stretched over the rectangle. The pose is scaled by {@code 1 / guiScale}, so the integer rectangle
 * lands on whole framebuffer pixels (the GUI projection is {@code framebuffer / guiScale} wide). The picture is opaque
 * (alpha 255), so the vertex colour {@code white(opacity)} gives straight alpha over whatever is drawn below:
 * {@code out = picture * a + below * (1 - a)}.
 */
public final class MirrorRenderer {
	private MirrorRenderer() {
	}

	/**
	 * The mirror geometry of the window's framebuffer at the Mirror UI scale ({@link UiScale#forFramebuffer}), or null
	 * while the framebuffer has no size. That does not happen in practice: a minimized game window keeps its last
	 * framebuffer size (only its window size drops to 0 × 0), so the mirror keeps its size meanwhile.
	 */
	public static MirrorGeometry geometry(Window window) {
		int width = window.getWidth();
		int height = window.getHeight();
		if (width <= 0 || height <= 0) {
			return null;
		}
		return new MirrorGeometry(width, height, UiScale.forFramebuffer(width, height));
	}

	/** Records the picture of {@code texture} at {@code rect} with {@code opacityPercent} (10 to 100). No-op without a picture. */
	public static void draw(GuiGraphicsExtractor graphics, MirrorTexture texture, IntRect rect, int opacityPercent) {
		if (!texture.hasPicture()) {
			return;
		}
		int guiScale = Minecraft.getInstance().getWindow().getGuiScale();
		graphics.pose().pushMatrix();
		graphics.pose().scale(1f / guiScale);
		graphics.guiRenderState.addGuiElement(new BlitRenderState(RenderPipelines.GUI_TEXTURED,
				TextureSetup.singleTexture(texture.view(), texture.sampler()), new Matrix3x2f(graphics.pose()),
				rect.x(), rect.y(), rect.right(), rect.bottom(), 0f, 1f, 0f, 1f,
				ARGB.white(alpha(opacityPercent)), graphics.scissorStack.peek()));
		graphics.pose().popMatrix();
	}

	/** The vertex alpha for an opacity in percent: {@code round(p * 255 / 100)}, so 100 % is exactly opaque. */
	private static int alpha(int opacityPercent) {
		int p = Math.clamp(opacityPercent, MirrorConfig.MIN_OPACITY, MirrorConfig.MAX_OPACITY);
		return Math.round(p * 255 / 100f);
	}
}
