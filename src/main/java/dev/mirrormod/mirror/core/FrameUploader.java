package dev.mirrormod.mirror.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.Frame;

/**
 * The consumer end of the frame flow: once per rendered frame it tells the session how big the mirror is drawn, takes
 * the newest frame, writes it into the mirror's texture and gives the frame straight back. The texture is opaque here
 * ({@code T}); {@link Textures} creates, fills and destroys it, so these rules are tested without a GPU:
 * <ul>
 *   <li>At most one upload per {@link #onFrame} call, and only when a new frame arrived.</li>
 *   <li>The frame is released right after its upload, also when the upload throws, so the consumer never holds a
 *       frame between calls and the capture thread always finds a free one.</li>
 *   <li>The texture is created on the first frame and recreated only when the published frame size changes (the
 *       capture thread's area downscale follows the display size, so that happens when the mirror is resized).</li>
 *   <li>A texture belongs to one session. When the session changes or goes away (another window picked, toggle off,
 *       window closed, shutdown) the texture is retired, so the mirror never shows a frame of a previous window.</li>
 *   <li>Retired textures are destroyed at the start of a later {@link #onFrame} call, never during the call that
 *       retired them: render state recorded during a frame still refers to the texture of that frame until the frame
 *       is drawn. Call {@code onFrame} before anything records a draw of {@link #texture()} for the frame.</li>
 * </ul>
 * Not thread-safe: the render thread only.
 *
 * @param <T> the texture handle
 */
public final class FrameUploader<T> {
	/** The GPU side: makes, fills and frees textures of RGBA8 pixels. */
	public interface Textures<T> {
		/** A new texture of {@code width x height} RGBA8 pixels, contents undefined. */
		T create(int width, int height);

		/** Writes the whole {@code frame} (exactly the texture's size) into {@code texture}. */
		void upload(T texture, Frame frame);

		/** Frees {@code texture}; it is not used again. */
		void destroy(T texture);
	}

	private final Textures<T> textures;
	/** Textures retired before the current call; destroyed at the start of the next one. */
	private final List<T> retired = new ArrayList<>();

	private CaptureSession session;
	private T texture;
	private int width;
	private int height;
	private long sequence = -1;

	public FrameUploader(Textures<T> textures) {
		this.textures = Objects.requireNonNull(textures, "textures");
	}

	/**
	 * One rendered frame: frees textures retired earlier, follows a change of session, passes the display size on and
	 * uploads the newest frame if one arrived.
	 *
	 * @param session       the running capture session, or null when nothing is being captured
	 * @param displayWidth  the size the mirror is drawn at, in framebuffer pixels (for the capture thread's downscale)
	 * @param displayHeight see {@code displayWidth}
	 */
	public void onFrame(CaptureSession session, int displayWidth, int displayHeight) {
		destroyRetired();
		if (session != this.session) {
			retireTexture();
			this.session = session;
		}
		if (session == null) {
			return;
		}
		session.setDisplaySize(displayWidth, displayHeight);
		Frame frame = session.takeNewest();
		if (frame == null) {
			return;
		}
		try {
			if (texture == null || frame.width() != width || frame.height() != height) {
				retireTexture();
				texture = textures.create(frame.width(), frame.height());
				width = frame.width();
				height = frame.height();
			}
			textures.upload(texture, frame);
			sequence = frame.sequence();
		} finally {
			session.release(frame);
		}
	}

	/** The texture holding the current session's newest uploaded frame, or null when there is none. */
	public T texture() {
		return texture;
	}

	/** Width of {@link #texture()} (the published frame size, after any downscale); 0 without a texture. */
	public int width() {
		return texture == null ? 0 : width;
	}

	public int height() {
		return texture == null ? 0 : height;
	}

	/** {@link Frame#sequence()} of the frame in {@link #texture()}, or -1 without a texture. */
	public long sequence() {
		return texture == null ? -1 : sequence;
	}

	/** Destroys every texture now and forgets the session. For client shutdown, when no frame will be drawn again. */
	public void close() {
		retireTexture();
		destroyRetired();
		session = null;
	}

	private void retireTexture() {
		if (texture != null) {
			retired.add(texture);
			texture = null;
		}
		sequence = -1;
	}

	private void destroyRetired() {
		while (!retired.isEmpty()) {
			textures.destroy(retired.removeLast()); // removed first: a texture whose destroy throws is not retried
		}
	}
}
