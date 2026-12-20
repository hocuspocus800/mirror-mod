package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.FrameExchange;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;

class FrameUploaderTest {
	/** A texture handle that records what happened to it. */
	private static final class Tex {
		final int id;
		final int width;
		final int height;
		final List<Long> uploaded = new ArrayList<>();
		boolean destroyed;

		Tex(int id, int width, int height) {
			this.id = id;
			this.width = width;
			this.height = height;
		}
	}

	/** Fake GPU: counts creations, checks sizes, can be told to fail. */
	private static final class FakeTextures implements FrameUploader.Textures<Tex> {
		final List<Tex> created = new ArrayList<>();
		boolean failUpload;

		@Override
		public Tex create(int width, int height) {
			Tex t = new Tex(created.size(), width, height);
			created.add(t);
			return t;
		}

		@Override
		public void upload(Tex texture, Frame frame) {
			assertTrue(!texture.destroyed, "upload into a destroyed texture");
			assertEquals(texture.width, frame.width());
			assertEquals(texture.height, frame.height());
			if (failUpload) {
				throw new IllegalStateException("upload failed");
			}
			texture.uploaded.add(frame.sequence());
		}

		@Override
		public void destroy(Tex texture) {
			assertTrue(!texture.destroyed, "destroyed twice");
			texture.destroyed = true;
		}
	}

	/** A session fed by the test through a real {@link FrameExchange}, which rejects double or missing releases. */
	private static final class FedSession implements CaptureSession {
		final FrameExchange exchange = new FrameExchange();
		int held;
		int displayWidth = -1;
		int displayHeight = -1;
		private long sequence;

		void publish(int width, int height) {
			Frame frame = exchange.acquire();
			assertNotNull(frame, "no free frame: the consumer kept frames");
			frame.prepare(width, height, width * 3, height * 3);
			frame.stamp(++sequence, System.nanoTime());
			exchange.publish(frame);
		}

		@Override
		public WindowInfo window() {
			return new WindowInfo("test-pattern", 0, 0, "Test pattern", "Test pattern", "Mirror", 1920, 1080);
		}

		@Override
		public Frame takeNewest() {
			Frame frame = exchange.takeNewest();
			if (frame != null) {
				held++;
			}
			return frame;
		}

		@Override
		public void release(Frame frame) {
			exchange.release(frame);
			held--;
		}

		@Override
		public SessionStatus status() {
			return SessionStatus.starting();
		}

		@Override
		public void setDisplaySize(int width, int height) {
			displayWidth = width;
			displayHeight = height;
		}

		@Override
		public void close() {
		}
	}

	private final FakeTextures gpu = new FakeTextures();
	private final FrameUploader<Tex> uploader = new FrameUploader<>(gpu);
	private final FedSession session = new FedSession();

	@Test
	void withoutASessionThereIsNoTexture() {
		uploader.onFrame(null, 640, 360);
		assertNull(uploader.texture());
		assertEquals(0, uploader.width());
		assertEquals(-1, uploader.sequence());
		assertTrue(gpu.created.isEmpty());
	}

	@Test
	void uploadsOnlyWhenANewFrameArrived() {
		uploader.onFrame(session, 640, 360);
		assertNull(uploader.texture(), "no frame yet");

		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		Tex tex = uploader.texture();
		assertNotNull(tex);
		assertEquals(List.of(1L), tex.uploaded);
		assertEquals(640, uploader.width());
		assertEquals(360, uploader.height());
		assertEquals(1, uploader.sequence());

		uploader.onFrame(session, 640, 360);
		uploader.onFrame(session, 640, 360);
		assertEquals(List.of(1L), tex.uploaded, "no new frame, no upload");
	}

	@Test
	void onlyTheNewestOfSeveralFramesIsUploaded() {
		session.publish(640, 360);
		session.publish(640, 360);
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		assertEquals(List.of(3L), uploader.texture().uploaded);
	}

	@Test
	void theFrameIsReleasedRightAfterTheUpload() {
		for (int i = 0; i < 10; i++) {
			session.publish(640, 360);
			uploader.onFrame(session, 640, 360);
			assertEquals(0, session.held);
		}
		// With nothing held, the producer can fill the whole pool without running out.
		for (int i = 0; i < FrameExchange.POOL_SIZE * 2; i++) {
			session.publish(640, 360);
		}
	}

	@Test
	void theFrameIsReleasedWhenTheUploadFails() {
		session.publish(640, 360);
		gpu.failUpload = true;
		assertThrows(IllegalStateException.class, () -> uploader.onFrame(session, 640, 360));
		assertEquals(0, session.held);
	}

	@Test
	void theDisplaySizeIsPassedOnEveryFrame() {
		uploader.onFrame(session, 640, 360);
		assertEquals(640, session.displayWidth);
		assertEquals(360, session.displayHeight);
		uploader.onFrame(session, 936, 527);
		assertEquals(936, session.displayWidth);
		assertEquals(527, session.displayHeight);
	}

	@Test
	void theTextureIsRecreatedOnlyWhenTheFrameSizeChanges() {
		for (int i = 0; i < 5; i++) {
			session.publish(640, 360);
			uploader.onFrame(session, 640, 360);
		}
		assertEquals(1, gpu.created.size());
		Tex small = uploader.texture();

		session.publish(960, 540);
		uploader.onFrame(session, 960, 540);
		assertEquals(2, gpu.created.size());
		Tex big = uploader.texture();
		assertEquals(960, big.width);
		assertEquals(List.of(6L), big.uploaded);
		assertTrue(!small.destroyed, "the old texture may still be drawn this frame");

		uploader.onFrame(session, 960, 540);
		assertTrue(small.destroyed, "destroyed at the start of the next frame");
		assertTrue(!big.destroyed);
	}

	@Test
	void aNewSessionRetiresTheOldPicture() {
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		Tex first = uploader.texture();

		FedSession other = new FedSession();
		uploader.onFrame(other, 640, 360);
		assertNull(uploader.texture(), "never show a frame of the previous window");
		assertEquals(-1, uploader.sequence());
		assertTrue(!first.destroyed);

		other.publish(640, 360);
		uploader.onFrame(other, 640, 360);
		assertTrue(first.destroyed);
		assertEquals(2, gpu.created.size());
		assertEquals(List.of(1L), uploader.texture().uploaded);
	}

	@Test
	void noSessionRetiresThePictureAndFreesItOneFrameLater() {
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		Tex tex = uploader.texture();

		uploader.onFrame(null, 640, 360); // toggle off or window closed
		assertNull(uploader.texture());
		assertTrue(!tex.destroyed);
		uploader.onFrame(null, 640, 360);
		assertTrue(tex.destroyed);
	}

	@Test
	void theSameSessionKeepsItsTexture() {
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		Tex tex = uploader.texture();
		uploader.onFrame(session, 640, 360);
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		assertSame(tex, uploader.texture());
		assertEquals(List.of(1L, 2L), tex.uploaded);
	}

	@Test
	void closeDestroysEverythingAtOnce() {
		session.publish(640, 360);
		uploader.onFrame(session, 640, 360);
		session.publish(960, 540);
		uploader.onFrame(session, 960, 540); // the 640 x 360 texture is waiting to be destroyed
		uploader.close();
		assertTrue(gpu.created.stream().allMatch(t -> t.destroyed));
		assertNull(uploader.texture());

		uploader.onFrame(null, 640, 360);
		assertEquals(2, gpu.created.size(), "nothing is destroyed twice or created again");
	}
}
