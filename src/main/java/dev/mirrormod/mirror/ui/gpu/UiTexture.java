package dev.mirrormod.mirror.ui.gpu;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * A GPU texture holding a rasterized piece of the Mirror UI ({@link UiCanvas}), registered in the
 * {@code TextureManager} under a {@code mirror:} id so it can be drawn with the {@code Identifier} blit overloads.
 *
 * <ul>
 * <li>Format {@code RGBA8_UNORM}, premultiplied alpha: draw it with {@code GUI_TEXTURED_PREMULTIPLIED_ALPHA}
 * ({@link UiDraw}).</li>
 * <li>Sampler: clamp to edge, NEAREST, because UI blits are 1:1 in framebuffer pixels.</li>
 * <li>Deliberately an {@link AbstractTexture}, not a {@code DynamicTexture}: {@code DynamicTexture} is
 * {@code Dumpable}, and F3+S would write it to a PNG in the game folder. UI rasters will contain window titles.</li>
 * <li>The GPU texture is recreated only when the size changes; the staging buffer is direct and reused.</li>
 * </ul>
 *
 * Render thread only.
 */
public final class UiTexture extends AbstractTexture {
	private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;

	private final Identifier id;
	private int width;
	private int height;
	private ByteBuffer staging;
	private boolean registered;

	/** Timings of the last {@link #upload(UiCanvas)}, in nanoseconds. */
	private long lastConvertNanos;
	private long lastUploadNanos;

	public UiTexture(Identifier id) {
		this.id = id;
		this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
	}

	public Identifier id() {
		return id;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public boolean hasContents() {
		return texture != null;
	}

	/** Converts the canvas to RGBA bytes and writes it to the GPU texture (recreated if the size changed). */
	public void upload(UiCanvas canvas) {
		RenderSystem.assertOnRenderThread();
		int w = canvas.width();
		int h = canvas.height();
		if (texture == null || w != width || h != height) {
			releaseTextures();
			GpuDevice device = RenderSystem.getDevice();
			texture = device.createTexture(() -> "mirror ui " + id, USAGE, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
			textureView = device.createTextureView(texture);
			width = w;
			height = h;
		}
		int bytes = w * h * 4;
		if (staging == null || staging.capacity() < bytes) {
			staging = ByteBuffer.allocateDirect(bytes);
		}
		staging.clear();
		long t0 = System.nanoTime();
		canvas.writeRgba(staging);
		long t1 = System.nanoTime();
		staging.limit(bytes);
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, staging, 0, 0, 0, 0, w, h);
		long t2 = System.nanoTime();
		lastConvertNanos = t1 - t0;
		lastUploadNanos = t2 - t1;
		if (!registered) {
			Minecraft.getInstance().getTextureManager().register(id, this);
			registered = true;
		}
	}

	public long lastConvertNanos() {
		return lastConvertNanos;
	}

	public long lastUploadNanos() {
		return lastUploadNanos;
	}

	/** Unregisters (which closes the GPU texture). Do not blit {@link #id()} afterwards. */
	public void release() {
		RenderSystem.assertOnRenderThread();
		if (registered) {
			registered = false;
			Minecraft.getInstance().getTextureManager().release(id); // calls close()
		} else {
			close();
		}
		staging = null;
		width = 0;
		height = 0;
	}
}
