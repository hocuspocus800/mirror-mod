package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import dev.mirrormod.mirror.pattern.PatternCheck;

class CaptureSourcesTest {
	private static Frame takeFrame(CaptureSession session) throws InterruptedException {
		long deadline = System.nanoTime() + 5_000_000_000L;
		while (System.nanoTime() < deadline) {
			Frame frame = session.takeNewest();
			if (frame != null) {
				return frame;
			}
			Thread.sleep(5);
		}
		return null;
	}

	@Test
	void nonWindowsGivesTheUnavailableSourceWithoutTryingToLoad() {
		AtomicBoolean loaded = new AtomicBoolean();
		CaptureSource source = CaptureSources.select("Mac OS X", () -> {
			loaded.set(true);
			return null;
		});
		assertFalse(loaded.get());
		assertEquals("unavailable", source.id());
		assertFalse(source.isAvailable());
		assertTrue(source.describe().startsWith("not Windows (Mac OS X"), source.describe());
		assertEquals(List.of(), source.listWindows());
		assertFalse(CaptureSources.select(null, () -> null).isAvailable());
	}

	@Test
	void aNativeFailureOnWindowsGivesTheUnavailableSourceWithTheReason() {
		CaptureSource linkError = CaptureSources.select("Windows 11", () -> {
			throw new UnsatisfiedLinkError("Unable to load library 'dwmapi'");
		});
		assertFalse(linkError.isAvailable());
		assertEquals("native layer failed to load: UnsatisfiedLinkError (Unable to load library 'dwmapi')", linkError.describe());
		CaptureSource runtime = CaptureSources.select("Windows 10", () -> {
			throw new IllegalStateException();
		});
		assertEquals("native layer failed to load: IllegalStateException", runtime.describe());
	}

	@Test
	void windowsUsesTheLoadedSource() {
		CaptureSource fake = CaptureSources.testPattern();
		assertSame(fake, CaptureSources.select("Windows 11", () -> fake));
	}

	@Test
	@DisabledOnOs(OS.WINDOWS)
	void platformIsUnavailableHereAndCached() {
		CaptureSource platform = CaptureSources.platform();
		assertFalse(platform.isAvailable());
		assertTrue(platform.describe().startsWith("not Windows"), platform.describe());
		assertSame(platform, CaptureSources.platform());
	}

	@Test
	void unavailableSourcesOpenSessionsThatAreClosedAtOnce() {
		CaptureSource source = CaptureSources.unavailable("no capture here");
		assertEquals("no capture here", source.describe());
		WindowInfo window = new WindowInfo("unavailable", 1, 1, "t", "t", "a", 1, 1);
		CaptureSession session = source.open(window, CaptureSettings.defaults());
		assertSame(window, session.window());
		assertEquals(SessionStatus.Kind.CLOSED, session.status().kind());
		assertNull(session.takeNewest());
		session.setDisplaySize(10, 10);
		session.close();
		session.close();
	}

	@Test
	void testPatternListsOneWindow() {
		CaptureSource source = CaptureSources.testPattern();
		assertEquals("test-pattern", source.id());
		assertTrue(source.isAvailable());
		List<WindowInfo> windows = source.listWindows();
		assertEquals(List.of(new WindowInfo("test-pattern", 0, 0, "Test pattern", "Test pattern", "Mirror", 1920, 1080)), windows);
	}

	@Test
	void testPatternSessionDeliversCheckableFramesAtUpTo30Fps() throws Exception {
		CaptureSource source = CaptureSources.testPattern();
		try (CaptureSession session = source.open(source.listWindows().getFirst(), new CaptureSettings(120))) {
			assertTrue(session instanceof InstrumentedSession);
			Frame first = takeFrame(session);
			assertNotNull(first);
			assertEquals(1920, first.width());
			assertEquals(1080, first.height());
			PatternCheck.Result a = PatternCheck.verifyRgba(first.rgba(), 1920, 1080);
			assertTrue(a.allPassed(), a.describe());
			session.release(first);
			Thread.sleep(100);
			Frame second = takeFrame(session);
			PatternCheck.Result b = PatternCheck.verifyRgba(second.rgba(), 1920, 1080);
			assertTrue(b.allPassed(), b.describe());
			session.release(second);
			OptionalInt c1 = a.counter();
			OptionalInt c2 = b.counter();
			assertTrue(c2.getAsInt() > c1.getAsInt(), "counter changes: " + c1 + " then " + c2);

			long deadline = System.nanoTime() + 4_000_000_000L;
			while (Double.isNaN(session.status().fps()) && System.nanoTime() < deadline) {
				Thread.sleep(20);
			}
			double fps = session.status().fps();
			assertTrue(fps > 10 && fps <= 31, "capped at 30 fps although 120 were asked: " + fps);
			SessionStatus status = session.status();
			assertEquals(SessionStatus.Kind.LIVE, status.kind());
			assertEquals(1920, status.sourceWidth());
			assertEquals(1080, status.sourceHeight());
		}
	}

	@Test
	void testPatternSessionShrinksForASmallMirror() throws Exception {
		CaptureSource source = CaptureSources.testPattern();
		try (CaptureSession session = source.open(source.listWindows().getFirst(), CaptureSettings.defaults())) {
			session.setDisplaySize(640, 360);
			long deadline = System.nanoTime() + 5_000_000_000L;
			Frame frame = null;
			while (System.nanoTime() < deadline) {
				frame = takeFrame(session);
				if (frame.width() == 640) {
					break;
				}
				session.release(frame);
				frame = null;
			}
			assertNotNull(frame, "a 640 x 360 frame after the display size was set");
			assertEquals(360, frame.height());
			assertEquals(1920, frame.sourceWidth());
			PatternCheck.Result result = PatternCheck.verifyRgba(frame.rgba(), 640, 360);
			assertTrue(result.allPassed(), result.describe());
			session.release(frame);
		}
	}

	@Test
	void testPatternRejectsOtherWindows() {
		CaptureSource source = CaptureSources.testPattern();
		WindowInfo other = new WindowInfo("win32", 5, 5, "x", "x", "y", 10, 10);
		assertThrows(IllegalArgumentException.class, () -> source.open(other, CaptureSettings.defaults()));
	}
}
