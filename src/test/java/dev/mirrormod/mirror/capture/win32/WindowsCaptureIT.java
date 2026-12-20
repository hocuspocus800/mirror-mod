package dev.mirrormod.mirror.capture.win32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.CaptureStats;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.InstrumentedSession;
import dev.mirrormod.mirror.capture.PlatformDiagnostics;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.pattern.PatternCheck;
import dev.mirrormod.mirror.pattern.TestPattern;
import dev.mirrormod.mirror.selftest.CaptureCheck;
import dev.mirrormod.mirror.selftest.GameFacts;
import dev.mirrormod.mirror.selftest.SelfTest;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * The capture backend on real Windows (the Windows CI job, {@code ./gradlew windowsTest}): the window list, the
 * self-test's capture check against the test window drawn with Direct3D requested and with GDI, a Chromium (Edge)
 * window, the self-test's Minecraft-free steps with the test window started from the built mod jar
 * ({@code -Dmirror.jar}), and the exclusion of our own process's windows. Writes a summary (app names, sizes, timings; no
 * titles but the test window's) to {@code build/reports/windows-capture/summary.txt} and the self-test report to
 * {@code mirror-selftest.txt} next to it.
 */
@Tag("windows")
@EnabledOnOs(OS.WINDOWS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WindowsCaptureIT {
	private static final List<String> SUMMARY = new ArrayList<>();
	private static final String EDGE_TITLE = "Mirror Edge check";
	private static final int EDGE_COUNTER = 4321;
	private static CaptureSource source;

	@BeforeAll
	static void loadTheBackend() {
		source = CaptureSources.platform();
		SUMMARY.add("OS: " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " ("
				+ System.getProperty("os.arch") + ")");
		SUMMARY.add("Java: " + System.getProperty("java.runtime.name") + " " + System.getProperty("java.runtime.version"));
		SUMMARY.add("Capture source: " + source.id() + " (" + source.describe() + ")");
		assertTrue(source.isAvailable(), source.describe());
		assertTrue(source instanceof PlatformDiagnostics);
	}

	@Test
	@Order(1)
	void listsWindowsWithAppNamesAndSizes() {
		long start = System.nanoTime();
		List<WindowInfo> windows = source.listWindows();
		double millis = (System.nanoTime() - start) / 1e6;
		PlatformDiagnostics diagnostics = (PlatformDiagnostics) source;
		SUMMARY.add("");
		SUMMARY.add(String.format(Locale.ROOT, "Window list (%.1f ms):", millis));
		List<String> lines = CaptureCheck.describeWindows(windows);
		SUMMARY.add(lines.getFirst());
		for (int i = 0; i < windows.size(); i++) {
			SUMMARY.add(lines.get(i + 1) + ", " + diagnostics.dpiForWindow(windows.get(i)) + " DPI");
		}
		long ownPid = ProcessHandle.current().pid();
		assertTrue(windows.stream().noneMatch(w -> w.processId() == ownPid), "our own windows are never listed");
		assertTrue(windows.stream().allMatch(w -> !w.title().isEmpty() && !w.appName().isEmpty()));
	}

	/**
	 * {@code LockSupport.parkNanos}, which paces the capture loop, waits in whole timer ticks on Windows (15.6 ms
	 * unless the process raised the resolution). A Windows capture session raises it to 1 ms while it runs. Measured
	 * directly: a 5 ms park before, during and after a session. Only a machine whose default resolution is coarse shows
	 * the difference; the assertion is that parks are fine-grained while capturing.
	 */
	@Test
	@Order(2)
	void aCaptureSessionRaisesTheTimerResolution() {
		List<WindowInfo> windows = source.listWindows();
		Assumptions.assumeFalse(windows.isEmpty(), "no window to capture");
		double before = medianParkMillis();
		double during;
		try (CaptureSession session = source.open(windows.getFirst(), CaptureSettings.defaults())) {
			long deadline = System.nanoTime() + 5_000_000_000L;
			while (((InstrumentedSession) session).stats().frames() == 0 && System.nanoTime() < deadline) {
				LockSupport.parkNanos(10_000_000L);
			}
			during = medianParkMillis();
		}
		double after = medianParkMillis();
		SUMMARY.add("");
		SUMMARY.add(String.format(Locale.ROOT, "Timer resolution: a 5 ms LockSupport.parkNanos takes %.2f ms (median) before a"
				+ " capture session, %.2f ms while one runs, %.2f ms after it closed%s", before, during, after,
				before < 8 ? " (this machine's timer is fine-grained without the session too, so it cannot show the"
						+ " 15.6 ms default the session raises)" : ""));
		assertTrue(during < 8, "parks are close to 5 ms while capturing: " + during + " ms");
	}

	/** The median wall time of 21 parks of 5 ms, in milliseconds. */
	private static double medianParkMillis() {
		long[] samples = new long[21];
		for (int i = 0; i < samples.length; i++) {
			long start = System.nanoTime();
			LockSupport.parkNanos(5_000_000L);
			samples[i] = System.nanoTime() - start;
		}
		Arrays.sort(samples);
		return samples[samples.length / 2] / 1e6;
	}

	/** Last: it initialises AWT in this process, whose GDI objects would blur the capture checks' GDI counts. */
	@Test
	@Order(9)
	void ownProcessWindowsAreExcluded() throws Exception {
		String token = Long.toHexString(System.nanoTime());
		java.awt.Frame frame = new java.awt.Frame("Mirror own-process window " + token);
		try {
			frame.setFocusableWindowState(false);
			frame.setAutoRequestFocus(false);
			frame.setSize(320, 200);
			frame.setLocation(700, 60);
			frame.setVisible(true);
			long deadline = System.nanoTime() + 5_000_000_000L;
			while (!frame.isShowing() && System.nanoTime() < deadline) {
				Thread.sleep(20);
			}
			assertTrue(frame.isShowing(), "own test frame on screen");
			Thread.sleep(300);
			List<WindowInfo> windows = source.listWindows();
			boolean listed = windows.stream().anyMatch(w -> w.title().contains(token));
			SUMMARY.add("");
			SUMMARY.add("Own-process window excluded from the list: " + (listed ? "NO" : "yes") + " (" + windows.size()
					+ " other windows listed)");
			assertFalse(listed, "a visible, titled window of our own process must not be listed");
		} finally {
			frame.dispose();
		}
	}

	@Test
	@Order(3)
	void captureCheckPassesWithDirect3dDrawingRequested() {
		// Java2D's default on Windows; requested explicitly. Java2D falls back to GDI where Direct3D 9 is unusable (the
		// test window's INFO line names the pipeline it got).
		runCaptureCheck("test window with -Dsun.java2d.d3d=true", List.of("-Dsun.java2d.d3d=true"));
	}

	@Test
	@Order(4)
	void captureCheckPassesWithGdiDrawing() {
		runCaptureCheck("test window with -Dsun.java2d.d3d=false (GDI)", List.of("-Dsun.java2d.d3d=false"));
	}

	/**
	 * A Chromium window (Microsoft Edge, preinstalled on the runner, as an {@code --app} window) showing the test pattern
	 * as an image: Chromium draws through DirectComposition, the case {@code PW_RENDERFULLCONTENT} exists for. Also
	 * shows the real app name read from msedge.exe's version resource. Skipped when Edge is missing or does not start.
	 */
	@Test
	@Order(6)
	void capturesAChromiumWindow() throws Exception {
		Path edge = edgeExecutable();
		Path page = writePatternPage();
		Process browser = startEdge(edge, page.resolveSibling("profile-app"), "--window-position=60,60",
				"--window-size=900,620", "--app=" + page.toUri());
		try {
			WindowInfo window = awaitEdgeWindow("Chromium window");
			Thread.sleep(1500); // let the page and image finish drawing
			int frames = 0;
			int right = 0;
			Map<String, Integer> problems = new LinkedHashMap<>();
			CaptureStats stats;
			double fps;
			try (CaptureSession session = source.open(window, CaptureSettings.defaults())) {
				long end = System.nanoTime() + 2_000_000_000L;
				while (System.nanoTime() < end) {
					Frame frame = session.takeNewest();
					if (frame == null) {
						LockSupport.parkNanos(2_000_000L); // not Thread.sleep, which raises the timer resolution
						continue;
					}
					try {
						frames++;
						String problem = edgeFrameProblem(frame);
						if (problem == null) {
							right++;
						} else {
							problems.merge(problem, 1, Integer::sum);
						}
					} finally {
						session.release(frame);
					}
				}
				stats = ((InstrumentedSession) session).stats();
				fps = session.status().fps();
			}
			boolean passed = frames >= 5 && right >= Math.ceil(frames * 0.9);
			SUMMARY.add("");
			SUMMARY.add("Chromium window (Microsoft Edge --app page showing the pattern as an image): " + (passed ? "PASS" : "FAIL"));
			SUMMARY.add("  listed as app \"" + window.appName() + "\", " + window.width() + " x " + window.height() + ", "
					+ ((PlatformDiagnostics) source).dpiForWindow(window) + " DPI");
			SUMMARY.add(String.format(Locale.ROOT, "  %d frames in 2 s, pattern right in %d, status %.1f fps; capture avg %.2f ms,"
							+ " worst %.2f ms (grab %.2f + convert %.2f ms)", frames, right, fps, stats.averageMillis(),
					stats.worstMillis(), stats.averageGrabMillis(), stats.averageConvertMillis()));
			if (!problems.isEmpty()) {
				SUMMARY.add("  problems: " + problems);
			}
			assertTrue(passed, frames + " frames, " + right + " right, problems " + problems);
		} finally {
			stop(browser);
		}
	}

	/**
	 * A normal Edge window's title as Edge writes it (ending in "Microsoft Edge" with a zero-width space) and as the
	 * list row shows it (suffix dropped, {@code DisplayTitles}). Our own page, so printing its title is fine.
	 */
	@Test
	@Order(7)
	void edgeWindowTitlesLoseTheAppNameSuffix() throws Exception {
		Path edge = edgeExecutable();
		Path page = writePatternPage();
		Process browser = startEdge(edge, page.resolveSibling("profile-window"), "--window-position=80,80",
				"--window-size=900,620", "--new-window", page.toUri().toString());
		try {
			WindowInfo window = awaitEdgeWindow("Edge window title");
			SUMMARY.add("");
			SUMMARY.add("Edge window title: \"" + window.title().replace("\u200B", "<U+200B>") + "\" shown as \""
					+ window.displayTitle() + "\" (app \"" + window.appName() + "\")");
			assertTrue(window.displayTitle().startsWith(EDGE_TITLE), window.displayTitle());
			assertFalse(window.displayTitle().replace("\u200B", "").endsWith(window.appName()),
					"the app name suffix is dropped: " + window.displayTitle());
		} finally {
			stop(browser);
		}
	}

	/**
	 * The jar as Fabric's Knot class loader sees it: a class loader over the jar file's {@code file:} URL (Knot builds
	 * them with {@code path.toUri().toURL()}) finds the test window class at a {@code jar:} URL whose class path root
	 * is the jar.
	 */
	@Test
	@Order(5)
	void theTestWindowsClasspathRootIsTheModJar() throws Exception {
		Path jar = modJar();
		String resource = "dev/mirrormod/mirror/selftest/TestWindowMain.class";
		try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
			URL url = loader.getResource(resource);
			SUMMARY.add("");
			SUMMARY.add("Test window class in the mod jar: " + url);
			assertEquals("jar", url.getProtocol());
			assertEquals(Optional.of(jar), CaptureCheck.classpathRoot(url, resource));
		}
	}

	/**
	 * The self-test's five steps without the game (no game facts, no texture upload, no mirror to pause), with the test
	 * window started from the mod jar on this runtime's Java. The report goes to the job log.
	 */
	@Test
	@Order(8)
	void selfTestStepsPassOutsideTheGame() throws IOException {
		SelfTest.Options options = new SelfTest.Options(true, CaptureCheck.Options.defaults()
				.withClasspath(modJar().toString()));
		SelfTest.Result result = SelfTest.run(new NoGame(), source, options);
		Path dir = reportDir();
		Files.createDirectories(dir);
		SelfTest.writeReport(dir, result);
		SUMMARY.add("");
		SUMMARY.add("Self-test outside the game (test window from the mod jar): " + result.verdict());
		result.report().forEach(line -> SUMMARY.add("  " + line));
		for (SelfTest.Step step : result.steps()) {
			assertEquals(CaptureCheck.Outcome.PASS, step.outcome(), step.line());
		}
	}

	/** The self-test host of the CI job: no game, steps printed to the log. */
	private static final class NoGame implements SelfTest.Host {
		@Override
		public Optional<GameFacts> gameFacts() {
			return Optional.empty();
		}

		@Override
		public Optional<String> upload(UiCanvas canvas) {
			return Optional.empty();
		}

		@Override
		public boolean pauseMirror() {
			return false;
		}

		@Override
		public void resumeMirror() {
		}

		@Override
		public void stepFinished(SelfTest.Step step) {
			System.out.println("Self-test: " + step.line());
		}
	}

	/** The built mod jar ({@code -Dmirror.jar}, set by the windowsTest task). */
	private static Path modJar() {
		String jar = System.getProperty("mirror.jar");
		assertTrue(jar != null && Files.isRegularFile(Path.of(jar)), "the windowsTest task passes the mod jar: " + jar);
		return Path.of(jar);
	}

	private static Path reportDir() {
		return Path.of(System.getProperty("mirror.reportDir", "build/reports/windows-capture"));
	}

	/** msedge.exe, or the test is skipped. */
	private static Path edgeExecutable() {
		Path edge = Stream.of(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"))
				.filter(Objects::nonNull)
				.map(dir -> Path.of(dir, "Microsoft", "Edge", "Application", "msedge.exe"))
				.filter(Files::isRegularFile)
				.findFirst()
				.orElse(null);
		Assumptions.assumeTrue(edge != null, "Microsoft Edge is not installed");
		return edge;
	}

	/** A page titled {@link #EDGE_TITLE} showing the pattern (counter {@link #EDGE_COUNTER}) at 800 x 450, 1:1. */
	private static Path writePatternPage() throws IOException {
		Path dir = Files.createTempDirectory("mirror-edge-check");
		TestPattern pattern = new TestPattern(800, 450);
		pattern.render(EDGE_COUNTER);
		ImageIO.write(pattern.image(), "png", dir.resolve("pattern.png").toFile());
		Path page = dir.resolve("pattern.html");
		Files.writeString(page, "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
				+ "<meta name=\"theme-color\" content=\"#808080\"><title>" + EDGE_TITLE + "</title>"
				+ "<style>html,body{margin:0;background:#202020;overflow:hidden}img{display:block}</style></head>"
				+ "<body><img src=\"pattern.png\" width=\"800\" height=\"450\"></body></html>");
		return page;
	}

	private static Process startEdge(Path edge, Path profile, String... args) throws IOException {
		List<String> command = new ArrayList<>(List.of(edge.toString(), "--user-data-dir=" + profile, "--no-first-run",
				"--no-default-browser-check", "--disable-sync"));
		command.addAll(List.of(args));
		return new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
	}

	/** Polls the window list for up to 30 s for the page's window; skips the test if it never appears. */
	private static WindowInfo awaitEdgeWindow(String what) throws InterruptedException {
		List<WindowInfo> listed = List.of();
		long deadline = System.nanoTime() + 30_000_000_000L;
		while (System.nanoTime() < deadline) {
			Thread.sleep(300);
			listed = source.listWindows();
			for (WindowInfo w : listed) {
				if (w.title().contains(EDGE_TITLE)) {
					return w;
				}
			}
		}
		SUMMARY.add("");
		SUMMARY.add(what + ": SKIPPED, Edge's window did not appear; listed apps: "
				+ listed.stream().map(WindowInfo::appName).toList());
		Assumptions.abort("Edge's window did not appear");
		return null;
	}

	private static void stop(Process browser) throws InterruptedException {
		browser.descendants().forEach(ProcessHandle::destroyForcibly);
		browser.destroyForcibly();
		browser.waitFor(5, TimeUnit.SECONDS);
	}

	/** Null if the frame shows the pattern right with the expected counter, else what is wrong. */
	private static String edgeFrameProblem(Frame frame) {
		Optional<PatternCheck.Region> region = PatternCheck.locateRgba(frame.rgba(), frame.width(), frame.height());
		if (region.isEmpty()) {
			return "pattern not found (black or blank frame?)";
		}
		PatternCheck.Result result = PatternCheck.verifyRgba(frame.rgba(), frame.width(), frame.height(), region.get());
		for (PatternCheck.Check check : PatternCheck.Check.values()) {
			if (!result.passed(check)) {
				return check + ": " + result.outcome(check).reason();
			}
		}
		return result.counter().orElse(-1) == EDGE_COUNTER ? null : "counter " + result.counter();
	}

	private static void runCaptureCheck(String label, List<String> jvmArgs) {
		CaptureCheck.Options options = CaptureCheck.Options.defaults().withJvmArgs(jvmArgs).withMinimizeCheck(true);
		CaptureCheck.Result result = CaptureCheck.run(source, options);
		CaptureCheck.Measurements m = result.measurements();
		SUMMARY.add("");
		SUMMARY.add("Capture check, " + label + ": " + (result.passed() ? "PASS" : "FAIL"));
		for (CaptureCheck.Step step : result.steps()) {
			SUMMARY.add("  " + step.line());
		}
		CaptureStats stats = m.stats();
		SUMMARY.add(String.format(Locale.ROOT, "  numbers: window %d x %d, DPI %d, %d frames, %.1f fps received, status %.1f fps",
				m.sourceWidth(), m.sourceHeight(), m.dpi(), m.frames(), m.receivedFps(), m.statusFps()));
		if (stats != null) {
			SUMMARY.add(String.format(Locale.ROOT, "  capture per frame: avg %.2f ms, worst %.2f ms, first %.2f ms,"
							+ " grab avg %.2f ms, convert avg %.2f ms, capacity %.0f fps, failures %d;"
							+ " frame interval p50 %.2f ms, p95 %.2f ms",
					stats.averageMillis(), stats.worstMillis(), stats.firstFrameMillis(), stats.averageGrabMillis(),
					stats.averageConvertMillis(), stats.capacityFps(), stats.failures(), stats.intervalP50Millis(),
					stats.intervalP95Millis()));
		}
		SUMMARY.add("  GDI objects: before " + m.gdiBefore() + ", during " + m.gdiDuring() + ", after " + m.gdiAfter());
		SUMMARY.add("  test window: " + String.join("; ", m.testWindowInfo()));
		assertTrue(result.passed(), String.join("\n", result.report()));
	}

	@AfterAll
	static void writeSummary() throws IOException {
		Path dir = reportDir();
		Files.createDirectories(dir);
		Files.write(dir.resolve("summary.txt"), SUMMARY, StandardCharsets.UTF_8);
		System.out.println("==== Windows capture summary ====");
		SUMMARY.forEach(System.out::println);
	}
}
