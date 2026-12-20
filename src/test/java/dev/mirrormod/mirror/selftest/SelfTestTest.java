package dev.mirrormod.mirror.selftest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.PlatformDiagnostics;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.selftest.CaptureCheck.Outcome;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

class SelfTestTest {
	private static final GameFacts FACTS = new GameFacts("Mirror 0.1.0, Minecraft 26.2", "OpenGL",
			"Apple M1 Pro (Apple), driver 4.1 Metal, integrated", 1920, 1080, 4, 2f, 2f, 0);

	/** A host that records what the self-test asked of it. */
	private static final class FakeHost implements SelfTest.Host {
		final List<SelfTest.Step> finished = new ArrayList<>();
		final List<String> calls = new ArrayList<>();
		boolean failFacts;
		boolean failUpload;
		boolean failPause;
		boolean failResume;
		boolean mirrorLive;

		@Override
		public Optional<GameFacts> gameFacts() {
			calls.add("facts");
			if (failFacts) {
				throw new IllegalStateException("render thread did not answer");
			}
			return Optional.of(FACTS);
		}

		@Override
		public Optional<String> upload(UiCanvas canvas) {
			calls.add("upload " + canvas.width() + "x" + canvas.height());
			if (failUpload) {
				throw new IllegalStateException("no GPU");
			}
			return Optional.of("uploaded");
		}

		@Override
		public boolean pauseMirror() {
			calls.add("pause");
			if (failPause) {
				throw new IllegalStateException("the render thread did not answer in 10 s");
			}
			return mirrorLive;
		}

		@Override
		public void resumeMirror() {
			calls.add("resume");
			if (failResume) {
				throw new IllegalStateException("the render thread did not answer in 10 s");
			}
		}

		@Override
		public void stepFinished(SelfTest.Step step) {
			finished.add(step);
		}
	}

	/** An available "Windows" source whose test window never starts (the Java path does not exist). */
	private static final class FakeWindowsSource implements CaptureSource, PlatformDiagnostics {
		@Override
		public String id() {
			return "win32";
		}

		@Override
		public boolean isAvailable() {
			return true;
		}

		@Override
		public String describe() {
			return "JNA 5.17.0, user32/gdi32 bound";
		}

		@Override
		public List<WindowInfo> listWindows() {
			return List.of(
					new WindowInfo("win32", 1, 2, "Secret bank tab - Google Chrome", "Secret bank tab", "Google Chrome", 1920, 1032),
					new WindowInfo("win32", 3, 4, "diary.txt - Notepad", "diary.txt", "Notepad", 800, 600));
		}

		@Override
		public CaptureSession open(WindowInfo window, CaptureSettings settings) {
			throw new AssertionError("never opened: the test window does not start");
		}

		@Override
		public int gdiObjectCount() {
			return 120;
		}

		@Override
		public int dpiForWindow(WindowInfo window) {
			return 144;
		}

		@Override
		public int dpiForWindowHandle(long hwnd) {
			return hwnd == 0 ? -1 : 144;
		}

		@Override
		public int systemDpi() {
			return 144;
		}

		@Override
		public String osVersion() {
			return "Windows 11 24H2 (10.0.26100.2605, Client)";
		}
	}

	private static SelfTest.Options notWindows() {
		return new SelfTest.Options(false, CaptureCheck.Options.defaults());
	}

	private static SelfTest.Options windowsWithBrokenJava(Path dir) {
		return new SelfTest.Options(true, new CaptureCheck.Options(dir.resolve("no-such-java"), "x.jar", List.of(), Map.of(),
				Duration.ofSeconds(1), false));
	}

	private static List<Outcome> outcomes(SelfTest.Result result) {
		return result.steps().stream().map(SelfTest.Step::outcome).toList();
	}

	@Test
	void onTheMacTheCaptureStepsAreSkippedAndTheRestRuns() {
		FakeHost host = new FakeHost();
		SelfTest.Result result = SelfTest.run(host, CaptureSources.unavailable("not Windows (Mac OS X 27.2)"), notWindows());

		assertEquals(List.of(Outcome.PASS, Outcome.PASS, Outcome.SKIP, Outcome.SKIP, Outcome.SKIP), outcomes(result));
		assertEquals(result.steps(), host.finished, "every step reported once, in order");
		assertTrue(result.passed());
		assertEquals("PASS: 2 PASS, 0 FAIL, 3 SKIP", result.verdict());
		for (SelfTest.Step step : result.steps().subList(2, 5)) {
			assertEquals("not Windows (Mac OS X 27.2)", step.summary());
		}
		assertEquals(2, host.calls.size(), host.calls.toString());
		assertEquals("facts", host.calls.get(0));
		assertTrue(host.calls.get(1).startsWith("upload "), "the raster went to the game for upload");
		assertFalse(host.calls.contains("pause"), "nothing to pause when the capture steps are skipped");

		List<String> report = result.report();
		assertEquals("Mirror self-test report", report.getFirst());
		assertTrue(report.contains("Result: PASS: 2 PASS, 0 FAIL, 3 SKIP"));
		for (String heading : List.of("[1/5] Environment: PASS", "[2/5] UI drawing: PASS", "[3/5] Window list: SKIP",
				"[4/5] Capture: SKIP", "[5/5] Cleanup: SKIP")) {
			assertTrue(report.contains(heading), heading);
		}
		assertTrue(report.contains("  Versions: Mirror 0.1.0, Minecraft 26.2"));
		assertTrue(report.contains("  Mirror UI scale: 1.0"));
		assertTrue(report.contains("  Upload: uploaded"));
		assertTrue(result.steps().get(0).line().startsWith("PASS 1 Environment: "));
	}

	@Test
	void aHostFailureFailsOnlyItsStep() {
		FakeHost host = new FakeHost();
		host.failFacts = true;
		host.failUpload = true;
		SelfTest.Result result = SelfTest.run(host, CaptureSources.unavailable("not Windows (Linux 6)"), notWindows());
		assertEquals(List.of(Outcome.FAIL, Outcome.FAIL, Outcome.SKIP, Outcome.SKIP, Outcome.SKIP), outcomes(result));
		assertTrue(result.steps().get(0).summary().contains("render thread did not answer"));
		assertTrue(result.steps().get(0).details().stream().anyMatch(l -> l.startsWith("Java: ")),
				"the runtime facts are reported anyway");
		assertTrue(result.steps().get(1).summary().contains("upload failed"));
		assertFalse(result.passed());
	}

	@Test
	void onWindowsANativeLayerThatDidNotLoadFails() {
		FakeHost host = new FakeHost();
		SelfTest.Result result = SelfTest.run(host,
				CaptureSources.unavailable("native layer failed to load: UnsatisfiedLinkError"),
				new SelfTest.Options(true, CaptureCheck.Options.defaults()));
		assertEquals(List.of(Outcome.FAIL, Outcome.PASS, Outcome.FAIL, Outcome.FAIL, Outcome.SKIP), outcomes(result));
		assertTrue(result.steps().get(0).summary().contains("UnsatisfiedLinkError"));
		assertFalse(host.calls.contains("pause"));
	}

	@Test
	void onWindowsTheMirrorIsPausedAroundTheCaptureAndTheReportHasNoTitles(@TempDir Path dir) throws Exception {
		FakeHost host = new FakeHost();
		host.mirrorLive = true;
		SelfTest.Result result = SelfTest.run(host, new FakeWindowsSource(), windowsWithBrokenJava(dir));

		assertEquals(List.of(Outcome.PASS, Outcome.PASS, Outcome.PASS, Outcome.FAIL, Outcome.SKIP), outcomes(result));
		assertEquals(List.of("facts", "pause", "resume"), host.calls.stream().filter(c -> !c.startsWith("upload")).toList());
		SelfTest.Step list = result.steps().get(2);
		assertEquals("2 windows passed the filter (Google Chrome, Notepad)", list.summary());
		assertTrue(list.details().contains("  Google Chrome, 1920 × 1032"));
		SelfTest.Step capture = result.steps().get(3);
		assertTrue(capture.summary().startsWith(CaptureCheck.STEP_START + ": "), capture.summary());
		assertTrue(capture.details().getFirst().startsWith("Your mirror was paused"));

		Path file = SelfTest.writeReport(dir, result);
		String text = Files.readString(file);
		assertTrue(text.contains("Windows version: Windows 11 24H2 (10.0.26100.2605, Client)"), text);
		assertTrue(text.contains("System DPI: 144 DPI (150 %)"), text);
		for (String secret : List.of("Secret", "bank", "diary")) {
			assertFalse(text.contains(secret), "no window titles in the report: " + secret);
		}
	}

	@Test
	void theMirrorIsLetGoAfterTheCaptureEvenWhenNothingWasRunning(@TempDir Path dir) {
		FakeHost host = new FakeHost();
		SelfTest.Result result = SelfTest.run(host, new FakeWindowsSource(), windowsWithBrokenJava(dir));
		assertEquals(List.of("facts", "pause", "resume"), host.calls.stream().filter(c -> !c.startsWith("upload")).toList());
		assertFalse(result.steps().get(3).details().getFirst().startsWith("Your mirror was paused"));
	}

	@Test
	void aPauseThatTimedOutIsStillLetGo(@TempDir Path dir) {
		// The pause may still run later on the render thread; the release queued after it undoes it.
		FakeHost host = new FakeHost();
		host.failPause = true;
		SelfTest.Result result = SelfTest.run(host, new FakeWindowsSource(), windowsWithBrokenJava(dir));
		assertEquals(List.of("facts", "pause", "resume"), host.calls.stream().filter(c -> !c.startsWith("upload")).toList());
		assertTrue(result.steps().get(3).details().getFirst().startsWith("Could not pause your mirror"));
	}

	@Test
	void aFailedReleaseFailsTheCleanupOnlyWhenTheMirrorWasPaused(@TempDir Path dir) {
		FakeHost idle = new FakeHost();
		idle.failResume = true;
		SelfTest.Result notPaused = SelfTest.run(idle, new FakeWindowsSource(), windowsWithBrokenJava(dir));
		assertFalse(notPaused.steps().get(4).summary().contains("could not start your mirror again"));

		FakeHost live = new FakeHost();
		live.mirrorLive = true;
		live.failResume = true;
		SelfTest.Result paused = SelfTest.run(live, new FakeWindowsSource(), windowsWithBrokenJava(dir));
		assertEquals(Outcome.FAIL, paused.steps().get(4).outcome());
		assertTrue(paused.steps().get(4).summary().startsWith("could not start your mirror again"));
	}

	@Test
	void theHomeDirectoryIsShownAsTilde() {
		assertEquals("java.home: ~/Library/Java/jdk-25", SelfTest.withoutHome("java.home: /Users/ann/Library/Java/jdk-25", "/Users/ann"));
		assertEquals("C:\\x", SelfTest.withoutHome("C:\\x", null));
		assertEquals("/a/b", SelfTest.withoutHome("/a/b", "/"), "a root home is left alone");
	}

	@Test
	void readsTheTestWindowsJava2dScale() {
		assertEquals(1.5, SelfTest.awtScale(List.of("pattern 960 x 540 scale 1.50 pipeline Win32GraphicsConfig")));
		assertEquals(1.0, SelfTest.awtScale(List.of("other", "pattern 640 x 360 scale 1.00 pipeline D3DGraphicsConfig")));
		assertTrue(Double.isNaN(SelfTest.awtScale(List.of())));
	}

	@Test
	void subStepsCombineFailFirstThenPass() {
		CaptureCheck.Step pass = new CaptureCheck.Step("a", Outcome.PASS, "");
		CaptureCheck.Step fail = new CaptureCheck.Step("b", Outcome.FAIL, "");
		CaptureCheck.Step skip = new CaptureCheck.Step("c", Outcome.SKIP, "");
		assertEquals(Outcome.FAIL, SelfTest.combine(List.of(pass, fail, skip)));
		assertEquals(Outcome.PASS, SelfTest.combine(List.of(skip, pass)));
		assertEquals(Outcome.SKIP, SelfTest.combine(List.of(skip)));
	}
}
