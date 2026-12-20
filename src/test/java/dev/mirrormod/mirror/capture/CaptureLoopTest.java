package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.SessionStatus.Kind;

/** Drives {@link CaptureLoop} with fake grabbers. Timing assertions use wide margins so slow CI machines pass. */
class CaptureLoopTest {
	private static final WindowInfo WINDOW = new WindowInfo("fake", 42, 7, "Fake", "Fake", "Tests", 64, 32);

	/** A grabber whose behaviour per call comes from a supplier; records the threads it runs on. */
	private static final class FakeGrabber implements Grabber {
		final AtomicInteger grabs = new AtomicInteger();
		final Set<Thread> threads = ConcurrentHashMap.newKeySet();
		final CountDownLatch closed = new CountDownLatch(1);
		final AtomicReference<Thread> closedOn = new AtomicReference<>();
		volatile Supplier<GrabResult> next;

		FakeGrabber(Supplier<GrabResult> next) {
			this.next = next;
		}

		@Override
		public GrabResult grab() {
			grabs.incrementAndGet();
			threads.add(Thread.currentThread());
			return next.get();
		}

		@Override
		public void close() {
			closedOn.set(Thread.currentThread());
			closed.countDown();
		}
	}

	private static GrabResult picture(int width, int height) {
		int[] px = new int[width * height];
		Arrays.fill(px, 0x00102030);
		return new GrabResult.Picture(IntBuffer.wrap(px), width, height, new PixelRect(0, 0, width, height));
	}

	private static boolean waitUntil(BooleanSupplier condition, long millis) throws InterruptedException {
		long deadline = System.nanoTime() + millis * 1_000_000L;
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				return false;
			}
			Thread.sleep(2);
		}
		return true;
	}

	private static Frame takeFrame(CaptureSession session, long millis) throws InterruptedException {
		long deadline = System.nanoTime() + millis * 1_000_000L;
		while (System.nanoTime() < deadline) {
			Frame frame = session.takeNewest();
			if (frame != null) {
				return frame;
			}
			Thread.sleep(2);
		}
		return null;
	}

	@Test
	void startsThenGoesLiveWithFrames() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(64, 32));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			assertTrue(loop.window() == WINDOW);
			Frame frame = takeFrame(loop, 2000);
			assertNotNull(frame);
			assertEquals(64, frame.width());
			assertEquals(32, frame.height());
			assertEquals(0xFF, frame.rgba().get(3) & 0xFF, "alpha forced to 255");
			assertEquals(0x10, frame.rgba().get(0) & 0xFF, "red first (BGRA bytes 30 20 10 00)");
			long first = frame.sequence();
			loop.release(frame);
			Frame later = takeFrame(loop, 2000);
			assertNotNull(later);
			assertTrue(later.sequence() > first);
			loop.release(later);
			SessionStatus status = loop.status();
			assertEquals(Kind.LIVE, status.kind());
			assertEquals(64, status.sourceWidth());
			assertEquals(32, status.sourceHeight());
		}
		assertEquals(1, grabber.threads.size(), "one capture thread");
		Thread captureThread = grabber.threads.iterator().next();
		assertTrue(captureThread.isDaemon());
		assertTrue(grabber.closed.await(2, TimeUnit.SECONDS));
		assertEquals(captureThread, grabber.closedOn.get(), "resources released on the capture thread");
	}

	@Test
	void statusIsStartingBeforeTheFirstFrame() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		FakeGrabber grabber = new FakeGrabber(() -> {
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return picture(8, 8);
		});
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, CaptureSettings.defaults(), grabber)) {
			SessionStatus status = loop.status();
			assertEquals(Kind.STARTING, status.kind());
			assertTrue(Double.isNaN(status.fps()));
			release.countDown();
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
		}
	}

	@Test
	void measuresARateNearMaxFpsWithoutSpinning() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(16, 16));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(20), grabber)) {
			assertTrue(waitUntil(() -> !Double.isNaN(loop.status().fps()), 3000), "rate measured within 3 s");
			double fps = loop.status().fps();
			assertTrue(fps > 10 && fps <= 21, "fps " + fps);
			Thread.sleep(500);
			// About 1.5 s at 20 fps is about 30 grabs; a spinning loop would make thousands.
			int grabs = grabber.grabs.get();
			assertTrue(grabs < 60, grabs + " grabs");
			CaptureStats stats = loop.stats();
			assertTrue(stats.frames() >= 10, "frames " + stats.frames());
			assertFalse(Double.isNaN(stats.firstFrameMillis()));
			assertTrue(stats.averageMillis() >= 0 && stats.worstMillis() >= stats.averageMillis());
			assertEquals(0, stats.failures());
		}
	}

	@Test
	void displaySizeDrivesTheDownscale() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(300, 100));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			loop.setDisplaySize(100, 33);
			assertTrue(waitUntil(() -> {
				Frame f = loop.takeNewest();
				if (f == null) {
					return false;
				}
				boolean shrunk = f.width() == 100 && f.height() == 34 && f.sourceWidth() == 300;
				loop.release(f);
				return shrunk;
			}, 2000), "k = 3 gives 100 x 34");
			loop.setDisplaySize(0, 0);
			assertTrue(waitUntil(() -> {
				Frame f = loop.takeNewest();
				if (f == null) {
					return false;
				}
				boolean full = f.width() == 300;
				loop.release(f);
				return full;
			}, 2000), "unknown display size: source size");
			assertEquals(300, loop.status().sourceWidth(), "status reports the source size");
		}
	}

	@Test
	void minimizedPausesKeepsTheSizeAndResumes() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(40, 20));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
			grabber.next = () -> GrabResult.MINIMIZED;
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.PAUSED_MINIMIZED, 2000));
			SessionStatus paused = loop.status();
			assertEquals(40, paused.sourceWidth());
			assertEquals(20, paused.sourceHeight());
			assertTrue(Double.isNaN(paused.fps()));
			// While paused it polls slowly (at most every 100 ms), not at the frame rate.
			int before = grabber.grabs.get();
			Thread.sleep(500);
			int polls = grabber.grabs.get() - before;
			assertTrue(polls >= 2 && polls <= 8, polls + " polls in 500 ms");
			grabber.next = () -> picture(40, 20);
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
		}
	}

	@Test
	void failuresPauseAndRetry() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		FakeGrabber grabber = new FakeGrabber(() -> switch (calls.incrementAndGet() % 4) {
			case 1 -> new GrabResult.Failed("PrintWindow returned 0");
			case 2 -> throw new IllegalStateException("boom");
			case 3 -> throw new UnsatisfiedLinkError("native boom");
			default -> picture(8, 8);
		});
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			assertTrue(waitUntil(() -> loop.stats().failures() >= 6 && loop.stats().frames() >= 2, 5000),
					"keeps retrying after failures, errors included");
			grabber.next = () -> new GrabResult.Failed("PrintWindow returned 0");
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.PAUSED_FAILED, 2000));
			grabber.next = () -> picture(8, 8);
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
		}
		assertTrue(grabber.closed.await(2, TimeUnit.SECONDS));
	}

	@Test
	void closedSourceEndsTheSession() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(8, 8));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
			grabber.next = () -> GrabResult.CLOSED;
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.CLOSED, 2000));
			assertTrue(grabber.closed.await(2, TimeUnit.SECONDS), "thread ends and releases resources by itself");
			int grabs = grabber.grabs.get();
			Thread.sleep(200);
			assertEquals(grabs, grabber.grabs.get(), "no grabs after CLOSED");
			assertEquals(Kind.CLOSED, loop.status().kind());
		}
	}

	@Test
	void closeIsIdempotentQuickAndKeepsTheStatus() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(8, 8));
		CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(1), grabber); // parks ~1 s between grabs
		assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
		long start = System.nanoTime();
		loop.close();
		long millis = (System.nanoTime() - start) / 1_000_000;
		assertTrue(millis < 500, "close wakes the parked thread, took " + millis + " ms");
		assertEquals(0, grabber.closed.getCount(), "resources released before close returns");
		loop.close();
		assertEquals(Kind.LIVE, loop.status().kind(), "close() is not 'window closed'");
	}

	@Test
	void closeReturnsWithinAboutASecondWhenTheGrabberHangs() throws Exception {
		CountDownLatch hang = new CountDownLatch(1);
		CountDownLatch entered = new CountDownLatch(1);
		FakeGrabber grabber = new FakeGrabber(() -> {
			entered.countDown();
			try {
				hang.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return picture(8, 8);
		});
		CaptureLoop loop = CaptureLoop.start(WINDOW, CaptureSettings.defaults(), grabber);
		assertTrue(entered.await(2, TimeUnit.SECONDS));
		long start = System.nanoTime();
		loop.close();
		long millis = (System.nanoTime() - start) / 1_000_000;
		assertTrue(millis >= 900 && millis < 2000, "waited " + millis + " ms");
		hang.countDown();
		assertTrue(grabber.closed.await(2, TimeUnit.SECONDS), "resources released once the call returns");
	}

	@Test
	void consumerHoldingAFrameNeverSeesItChange() throws Exception {
		AtomicInteger value = new AtomicInteger();
		FakeGrabber grabber = new FakeGrabber(() -> {
			int[] px = new int[4 * 4];
			Arrays.fill(px, value.incrementAndGet() & 0xFF);
			return new GrabResult.Picture(IntBuffer.wrap(px), 4, 4, new PixelRect(0, 0, 4, 4));
		});
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(240), grabber)) {
			Frame held = takeFrame(loop, 2000);
			assertNotNull(held);
			byte first = held.rgba().get(0);
			Thread.sleep(200); // dozens of frames published meanwhile
			for (int i = 0; i < 16; i++) {
				assertEquals(first, held.rgba().get(i * 4), "pixel " + i);
			}
			loop.release(held);
		}
	}

	@Test
	void closeWithoutWaitingReturnsAtOnceEvenWhenTheGrabberHangs() throws Exception {
		CountDownLatch hang = new CountDownLatch(1);
		CountDownLatch entered = new CountDownLatch(1);
		FakeGrabber grabber = new FakeGrabber(() -> {
			entered.countDown();
			try {
				hang.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return picture(8, 8);
		});
		CaptureLoop loop = CaptureLoop.start(WINDOW, CaptureSettings.defaults(), grabber);
		assertTrue(entered.await(2, TimeUnit.SECONDS));
		long start = System.nanoTime();
		loop.closeWithoutWaiting();
		long millis = (System.nanoTime() - start) / 1_000_000;
		assertTrue(millis < 50, "returned after " + millis + " ms");
		assertEquals(1, grabber.closed.getCount(), "still inside the capture call");
		int grabs = grabber.grabs.get();
		hang.countDown();
		assertTrue(grabber.closed.await(2, TimeUnit.SECONDS), "releases its resources by itself once the call returns");
		assertEquals(grabs, grabber.grabs.get(), "no capture after closing");
		assertTrue(grabber.closedOn.get().getName().startsWith("Mirror capture"), "released on the capture thread");
		loop.close(); // idempotent, and nothing left to wait for
	}

	@Test
	void aStuckCaptureCallShowsAsPausedFailedUntilFramesFlowAgain() throws Exception {
		AtomicReference<CountDownLatch> hang = new AtomicReference<>();
		FakeGrabber grabber = new FakeGrabber(() -> {
			CountDownLatch latch = hang.get();
			if (latch != null) {
				try {
					latch.await();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			return picture(40, 20);
		});
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(60), grabber)) {
			assertEquals(CaptureLoop.STALL_FLOOR_NANOS, loop.stallNanos(), "1 s floor at 60 fps");
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000));
			CountDownLatch latch = new CountDownLatch(1);
			hang.set(latch); // the window stops answering PrintWindow
			Thread.sleep(500);
			assertEquals(Kind.LIVE, loop.status().kind(), "half a second is not a stall yet");
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.PAUSED_FAILED, 2000));
			SessionStatus stalled = loop.status();
			assertEquals(40, stalled.sourceWidth());
			assertTrue(Double.isNaN(stalled.fps()));
			hang.set(null);
			latch.countDown();
			assertTrue(waitUntil(() -> loop.status().kind() == Kind.LIVE, 2000), "live again with the next frame");
		}
	}

	@Test
	void aSlowFrameRateStretchesTheStallTime() {
		FakeGrabber grabber = new FakeGrabber(() -> picture(8, 8));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(5), grabber)) {
			assertEquals(2_000_000_000L, loop.stallNanos(), "ten 200 ms intervals");
		}
	}

	@Test
	void statsReportEvenFrameIntervals() throws Exception {
		FakeGrabber grabber = new FakeGrabber(() -> picture(8, 8));
		try (CaptureLoop loop = CaptureLoop.start(WINDOW, new CaptureSettings(50), grabber)) {
			assertTrue(waitUntil(() -> loop.stats().frames() >= 20, 3000));
			CaptureStats stats = loop.stats();
			// 20 ms slots; parking may overshoot a little, never undershoot by much.
			assertTrue(stats.intervalP50Millis() >= 15 && stats.intervalP50Millis() <= 30, stats.toString());
			assertTrue(stats.intervalP95Millis() >= stats.intervalP50Millis(), stats.toString());
		}
	}
}
