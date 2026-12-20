package dev.mirrormod.mirror.capture;

import java.nio.IntBuffer;

/** What one {@link Grabber#grab()} found. */
public sealed interface GrabResult {
	/** The source is minimized: status {@link SessionStatus.Kind#PAUSED_MINIMIZED}, keep the last frame. */
	GrabResult MINIMIZED = new Minimized();
	/** The source went away: status {@link SessionStatus.Kind#CLOSED}, the session ends. */
	GrabResult CLOSED = new Closed();

	/**
	 * A captured picture, valid until the next {@link Grabber#grab()} or {@link Grabber#close()}.
	 *
	 * @param pixels BGRA-in-memory pixels read as {@code 0xAARRGGBB} ints, row-major from index 0 (any alpha)
	 * @param stride ints per row
	 * @param rows   number of rows in {@code pixels}
	 * @param crop   the part to publish, inside {@code stride x rows}
	 */
	record Picture(IntBuffer pixels, int stride, int rows, PixelRect crop) implements GrabResult {
		public Picture {
			if (crop.isEmpty() || !crop.fitsIn(stride, rows) || (long) stride * rows > pixels.capacity()) {
				throw new IllegalArgumentException("Crop " + crop + " does not fit a " + stride + " x " + rows
						+ " picture of " + pixels.capacity() + " pixels");
			}
		}
	}

	/** See {@link #MINIMIZED}. */
	record Minimized() implements GrabResult {
	}

	/** See {@link #CLOSED}. */
	record Closed() implements GrabResult {
	}

	/**
	 * A capture call failed: status {@link SessionStatus.Kind#PAUSED_FAILED}, keep the last frame, retry.
	 *
	 * @param kind a short constant description such as {@code "PrintWindow returned 0"}; logged once per kind
	 */
	record Failed(String kind) implements GrabResult {
	}
}
