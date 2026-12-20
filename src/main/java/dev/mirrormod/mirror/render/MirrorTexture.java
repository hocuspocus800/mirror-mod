package dev.mirrormod.mirror.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.core.FrameUploader;

/**
 * The mirror's picture on the GPU: a Blaze3D {@code RGBA8_UNORM} texture with its view, filled from the capture session
 * once per rendered frame when a new frame arrived (one {@code writeToTexture} of the frame's direct buffer: R, G, B, A
 * bytes, rows top to bottom, alpha 255, exactly what the GUI's textured pipeline samples). The rules (one upload per
 * frame, recreate only on a size change, one texture per session, destroy a frame late) are in {@link FrameUploader}.
 *
 * <p>Privacy: the texture is owned here and never registered in the {@code TextureManager}, and it is not a
 * {@code DynamicTexture}, so F3+S (which dumps every registered dumpable texture to a PNG) cannot write mirrored
 * frames to disk. Its debug label names no window.
 *
 * <p>Drawn with a shared clamp-to-edge sampler with LINEAR filtering (owned by the sampler cache, never closed here).
 * Render thread only.
 */
public final class MirrorTexture implements AutoCloseable {
	private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
	private static final String LABEL = "Mirror picture";

	/** One texture and the view the GUI draws it through; closed together. */
	private record Picture(GpuTexture texture, GpuTextureView view) {
	}

	private final Gpu gpu = new Gpu();
	private final FrameUploader<Picture> uploader = new FrameUploader<>(gpu);

	/**
	 * Once per rendered frame, before the frame's GUI is extracted: follows {@code session} (null when nothing is
	 * captured), passes the display size on for the capture thread's downscale, uploads the newest frame if one arrived.
	 */
	public void onFrame(CaptureSession session, int displayWidth, int displayHeight) {
		RenderSystem.assertOnRenderThread();
		uploader.onFrame(session, displayWidth, displayHeight);
	}

	/** True when there is a picture of the current session to draw. */
	public boolean hasPicture() {
		return uploader.texture() != null;
	}

	/** The view to draw; only valid while {@link #hasPicture()} and only for the current frame. */
	public GpuTextureView view() {
		Picture picture = uploader.texture();
		if (picture == null) {
			throw new IllegalStateException("No mirror picture");
		}
		return picture.view();
	}

	/** Clamp to edge, LINEAR for minification and magnification, no mipmaps. */
	public GpuSampler sampler() {
		return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}

	/** Size of the picture as published by the capture thread (after any area downscale); 0 without a picture. */
	public int width() {
		return uploader.width();
	}

	public int height() {
		return uploader.height();
	}

	/** Sequence number of the frame shown, -1 without a picture. */
	public long sequence() {
		return uploader.sequence();
	}

	/** Uploads so far. */
	public long uploads() {
		return gpu.uploads;
	}

	/** Wall-clock time spent in {@code writeToTexture} on the render thread so far, in nanoseconds. */
	public long uploadNanos() {
		return gpu.uploadNanos;
	}

	/** Destroys the GPU objects now. Client shutdown only: nothing may draw the picture afterwards. */
	@Override
	public void close() {
		RenderSystem.assertOnRenderThread();
		uploader.close();
	}

	/** Blaze3D side of {@link FrameUploader}. */
	private static final class Gpu implements FrameUploader.Textures<Picture> {
		long uploadNanos;
		long uploads;

		@Override
		public Picture create(int width, int height) {
			GpuDevice device = RenderSystem.getDevice();
			GpuTexture texture = device.createTexture(LABEL, USAGE, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
			return new Picture(texture, device.createTextureView(texture));
		}

		@Override
		public void upload(Picture picture, Frame frame) {
			long start = System.nanoTime();
			RenderSystem.getDevice().createCommandEncoder()
					.writeToTexture(picture.texture(), frame.rgba(), 0, 0, 0, 0, frame.width(), frame.height());
			uploadNanos += System.nanoTime() - start;
			uploads++;
		}

		@Override
		public void destroy(Picture picture) {
			picture.view().close();
			picture.texture().close();
		}
	}
}
