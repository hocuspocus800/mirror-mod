package dev.mirrormod.mirror.selftest;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureStats;
import dev.mirrormod.mirror.capture.Frame;
import dev.mirrormod.mirror.capture.InstrumentedSession;
import dev.mirrormod.mirror.capture.PlatformDiagnostics;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.pattern.PatternCheck;

/**
 * The capture part of the self-test (its steps 4 and 5, Capture and Cleanup), shared by the in-game
 * {@code /mirror selftest} and the Windows CI job. Minecraft-free.
 *
 * <p>Steps: start the test window ({@link TestWindowMain}, a separate process) → find it through
 * {@link CaptureSource#listWindows()} by its title token → open a session → capture for a few seconds and verify every
 * frame with {@link PatternCheck} (quadrant colours, orientation, alpha, a counter that keeps changing) → optionally
 * minimize and restore it → end the test window and expect the session to report the window closed → close the
 * session and check the process's GDI object count is back to where it started (Windows only).
 *
 * <p>The report holds app names, sizes and timings: no window titles except the test window's, no pixels.
 */
public final class CaptureCheck {
	/** How long the test window lives at most; the check ends it much sooner. */
	private static final int WINDOW_SECONDS = 60;
	private static final int WINDOW_X = 40;
	private static final int WINDOW_Y = 40;
	private static final int WINDOW_WIDTH = 640;
	private static final int WINDOW_HEIGHT = 360;
	private static final Duration START_TIMEOUT = Duration.ofSeconds(10);
	private static final Duration FIND_TIMEOUT = Duration.ofSeconds(10);
	private static final Duration STATE_TIMEOUT = Duration.ofSeconds(3);
	private static final Duration GDI_TIMEOUT = Duration.ofSeconds(2);
	/** Share of frames whose quadrants, orientation and alpha must pass. */
	private static final double PATTERN_PASS_SHARE = 0.9;
	/** Largest share of consecutive decoded counters that may go backwards (torn or misread frames). */
	private static final double MAX_BACKWARD_SHARE = 0.1;
	/** Share of frames whose counter must decode. */
	private static final double COUNTER_DECODE_SHARE = 0.5;
	private static final int MIN_FRAMES = 5;
	private static final int MIN_DISTINCT_COUNTERS = 3;
	/** A counter step of this many frames or more (mod 65536) between two captures counts as going backwards. */
	private static final int MAX_COUNTER_STEP = 1000;

	public enum Outcome {
		PASS,
		FAIL,
		SKIP
	}

	/** One sub-step's verdict, e.g. {@code PASS "Find test window" "found as app ..."}. */
	public record Step(String name, Outcome outcome, String detail) {
		/** {@code "PASS Find test window: found as ..."}. */
		public String line() {
			return outcome + " " + name + (detail.isEmpty() ? "" : ": " + detail);
		}
	}

	/**
	 * @param java          the Java executable for the test window (usually {@link #currentJava()})
	 * @param classpath     the class path for the test window (usually {@link #testWindowClasspath()})
	 * @param jvmArgs       extra JVM options for the test window, e.g. {@code -Dsun.java2d.d3d=false}
	 * @param environment   extra environment variables for the test window, e.g. {@code __COMPAT_LAYER=DPIUNAWARE}
	 * @param captureTime   how long to capture and verify frames
	 * @param checkMinimize also minimize and restore the test window and expect PAUSED_MINIMIZED then LIVE. Restoring a
	 *                      window can bring it to the front, so the in-game self-test may leave this off.
	 */
	public record Options(Path java, String classpath, List<String> jvmArgs, Map<String, String> environment,
			Duration captureTime, boolean checkMinimize) {
		public Options {
			jvmArgs = List.copyOf(jvmArgs);
			environment = Map.copyOf(environment);
		}

		/** This runtime's Java, this jar's class path, no extra options, 3 s of capture, no minimize check. */
		public static Options defaults() {
			return new Options(currentJava(), testWindowClasspath(), List.of(), Map.of(), Duration.ofSeconds(3), false);
		}

		public Options withJvmArgs(List<String> args) {
			return new Options(java, classpath, args, environment, captureTime, checkMinimize);
		}

		public Options withEnvironment(Map<String, String> variables) {
			return new Options(java, classpath, jvmArgs, variables, captureTime, checkMinimize);
		}

		public Options withClasspath(String path) {
			return new Options(java, path, jvmArgs, environment, captureTime, checkMinimize);
		}

		public Options withMinimizeCheck(boolean check) {
			return new Options(java, classpath, jvmArgs, environment, captureTime, check);
		}
	}

	/**
	 * What was measured. Sizes, the DPI and GDI counts are -1 when unknown; rates are NaN.
	 *
	 * @param frames            frames received during the capture time
	 * @param patternFrames     frames whose quadrants, orientation and alpha passed
	 * @param counterFrames     frames whose counter decoded
	 * @param distinctCounters  distinct counter values seen
	 * @param listedWidth       the test window's size in the window list (on screen, physical pixels)
	 * @param listedHeight      see {@code listedWidth}
	 * @param sourceWidth       the window's captured size, from the frames (the listed size, unless the window draws
	 *                          at a DPI other than its monitor's)
	 * @param sourceHeight      see {@code sourceWidth}
	 * @param patternWidth      the size of the pattern found in the last frame (the test window's client area), -1 if none
	 * @param patternHeight     see {@code patternWidth}
	 * @param receivedFps       frames received per second of capture time
	 * @param statusFps         the session's own rate measurement at the end of the capture time
	 * @param stats             the session's capture-time statistics, {@code null} if it does not report them
	 * @param dpi               the test window's DPI, -1 if unknown
	 * @param gdiBefore         GDI objects of this process before the session opened, -1 if unknown
	 * @param gdiDuring         ... while it was capturing
	 * @param gdiAfter          ... after it closed
	 * @param testWindowInfo    the test window's own {@code INFO} lines (pattern size, drawing pipeline)
	 */
	public record Measurements(
			int frames,
			int patternFrames,
			int counterFrames,
			int distinctCounters,
			int listedWidth,
			int listedHeight,
			int sourceWidth,
			int sourceHeight,
			int patternWidth,
			int patternHeight,
			double receivedFps,
			double statusFps,
			CaptureStats stats,
			int dpi,
			int gdiBefore,
			int gdiDuring,
			int gdiAfter,
			List<String> testWindowInfo) {
	}

	/**
	 * @param steps        every sub-step in order (skipped ones included)
	 * @param measurements the numbers behind them
	 * @param report       human-readable lines for the report file: the source, each step, the numbers
	 */
	public record Result(List<Step> steps, Measurements measurements, List<String> report) {
		/** True when no step failed and at least one passed. */
		public boolean passed() {
			return steps.stream().noneMatch(s -> s.outcome() == Outcome.FAIL)
					&& steps.stream().anyMatch(s -> s.outcome() == Outcome.PASS);
		}
	}

	public static final String STEP_START = "Start test window";
	public static final String STEP_FIND = "Find test window";
	public static final String STEP_CAPTURE = "Capture frames";
	public static final String STEP_PATTERN = "Quadrants, orientation, alpha";
	public static final String STEP_COUNTER = "Counter changes";
	public static final String STEP_MINIMIZE = "Paused while minimized";
	public static final String STEP_CLOSED = "Closed when the window goes";
	public static final String STEP_CLEANUP = "Cleanup";

	private final CaptureSource source;
	private final Options options;
	private final PlatformDiagnostics diagnostics;
	private final List<Step> steps = new ArrayList<>();
	private final List<String> pendingSteps;

	// Measurements, filled in as the steps run.
	private int frames;
	private int patternFrames;
	private int counterFrames;
	private final Set<Integer> counters = new HashSet<>();
	private int lastCounter = -1;
	private int counterPairs;
	private int repeatedCounters;
	private int backwardCounters;
	private final Map<String, Integer> problems = new LinkedHashMap<>();
	private int listedWidth = -1;
	private int listedHeight = -1;
	private int sourceWidth = -1;
	private int sourceHeight = -1;
	private int frameWidth = -1;
	private int frameHeight = -1;
	private int patternWidth = -1;
	private int patternHeight = -1;
	private double receivedFps = Double.NaN;
	private double statusFps = Double.NaN;
	private CaptureStats stats;
	private int dpi = -1;
	private int gdiBefore = -1;
	private int gdiDuring = -1;
	private int gdiAfter = -1;
	private List<String> testWindowInfo = List.of();

	private CaptureCheck(CaptureSource source, Options options) {
		this.source = source;
		this.options = options;
		this.diagnostics = source instanceof PlatformDiagnostics d ? d : null;
		List<String> names = new ArrayList<>(List.of(STEP_START, STEP_FIND, STEP_CAPTURE, STEP_PATTERN, STEP_COUNTER));
		if (options.checkMinimize()) {
			names.add(STEP_MINIMIZE);
		}
		names.add(STEP_CLOSED);
		names.add(STEP_CLEANUP);
		this.pendingSteps = names;
	}

	/** Runs the whole check. Never throws; the result says what passed. Takes about 5 to 10 seconds. */
	public static Result run(CaptureSource source, Options options) {
		CaptureCheck check = new CaptureCheck(source, options);
		check.runSteps();
		return check.result();
	}

	/**
	 * Report lines for the window list (self-test step 3): the count, then app name and size of each window. No titles.
	 */
	public static List<String> describeWindows(List<WindowInfo> windows) {
		List<String> lines = new ArrayList<>();
		lines.add(windows.size() + (windows.size() == 1 ? " window" : " windows") + " passed the filter");
		for (WindowInfo w : windows) {
			lines.add("  " + w.appName() + ", " + size(w.width(), w.height()));
		}
		return lines;
	}

	/**
	 * The Java executable this process runs on: its own command ({@link ProcessHandle.Info#command()}, the
	 * {@code javaw.exe} a launcher starts the game with) when that is a Java launcher, else the {@code java} of
	 * {@code java.home} ({@code java.exe}, else {@code javaw.exe} on Windows).
	 */
	public static Path currentJava() {
		Optional<Path> command = ProcessHandle.current().info().command().map(Path::of)
				.filter(p -> p.getFileName() != null && isJavaLauncher(p.getFileName().toString()) && Files.isRegularFile(p));
		if (command.isPresent()) {
			return command.get();
		}
		Path bin = Path.of(System.getProperty("java.home"), "bin");
		for (String name : new String[] {"java.exe", "javaw.exe", "java"}) {
			Path candidate = bin.resolve(name);
			if (Files.isRegularFile(candidate)) {
				return candidate;
			}
		}
		return bin.resolve("java");
	}

	/** {@code java}, {@code java.exe} or {@code javaw.exe}, in any case. */
	static boolean isJavaLauncher(String fileName) {
		String name = fileName.toLowerCase(Locale.ROOT);
		return name.equals("java") || name.equals("java.exe") || name.equals("javaw.exe");
	}

	/**
	 * A class path for the test window: wherever this class (and with it {@link TestWindowMain} and the
	 * {@code pattern} package) and the bundled font were loaded from. One entry for the mod jar; two in a development
	 * run (classes and resources directories). Falls back to {@code java.class.path}.
	 */
	public static String testWindowClasspath() {
		Set<String> roots = new LinkedHashSet<>();
		for (String resource : new String[] {
				TestWindowMain.class.getName().replace('.', '/') + ".class", "assets/mirror/fonts/Geist-Regular.ttf"}) {
			URL url = CaptureCheck.class.getClassLoader().getResource(resource);
			classpathRoot(url, resource).ifPresent(root -> roots.add(root.toString()));
		}
		return roots.isEmpty() ? System.getProperty("java.class.path") : String.join(File.pathSeparator, roots);
	}

	/**
	 * The class path entry a resource was found in: the jar file for {@code jar:file:...!/resource} URLs, the directory
	 * above {@code resourcePath} for {@code file:} URLs; empty for anything else.
	 */
	public static Optional<Path> classpathRoot(URL url, String resourcePath) {
		if (url == null) {
			return Optional.empty();
		}
		try {
			if ("jar".equals(url.getProtocol())) {
				String spec = url.getPath();
				int bang = spec.indexOf("!/");
				URI jar = new URI(bang >= 0 ? spec.substring(0, bang) : spec);
				return "file".equals(jar.getScheme()) ? Optional.of(Path.of(jar)) : Optional.empty();
			}
			if ("file".equals(url.getProtocol())) {
				Path path = Path.of(url.toURI());
				for (int i = resourcePath.split("/").length; i > 0 && path != null; i--) {
					path = path.getParent();
				}
				return Optional.ofNullable(path);
			}
		} catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException e) {
			// Not a local file: no entry.
		}
		return Optional.empty();
	}

	private void runSteps() {
		if (!source.isAvailable()) {
			skipRest("capture not available: " + source.describe());
			return;
		}
		String token = newToken();
		TestWindowProcess window = null;
		CaptureSession session = null;
		try {
			window = TestWindowProcess.start(options.java(), options.classpath(), options.jvmArgs(), options.environment(),
					token, WINDOW_SECONDS, WINDOW_X, WINDOW_Y, WINDOW_WIDTH, WINDOW_HEIGHT);
			if (!window.awaitReady(START_TIMEOUT)) {
				fail(STEP_START, "no READY within " + START_TIMEOUT.toSeconds() + " s; output: " + window.recentOutput());
				skipRest("test window did not start");
				return;
			}
			testWindowInfo = window.infoLines();
			pass(STEP_START, "\"" + window.title() + "\"" + (testWindowInfo.isEmpty() ? "" : ", " + String.join("; ", testWindowInfo)));

			WindowInfo found = find(window.title());
			if (found == null) {
				skipRest("test window not found");
				return;
			}
			gdiBefore = gdiCount();
			session = source.open(found, CaptureSettings.defaults());
			if (capture(session)) {
				checkPattern();
				checkCounter();
				if (options.checkMinimize()) {
					checkMinimize(session, window);
				}
			} else {
				skip(STEP_PATTERN, "no frames");
				skip(STEP_COUNTER, "no frames");
				if (options.checkMinimize()) {
					skip(STEP_MINIMIZE, "no frames");
				}
			}
			// Even after a failure above: the closed state and the cleanup are worth knowing on their own.
			checkClosed(session, window);
			session.close();
			cleanup(window);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			failCurrent("interrupted");
		} catch (Throwable t) {
			// Errors too (a direct-buffer OutOfMemoryError, a JNA failure): this check never throws.
			failCurrent(t.toString());
		} finally {
			if (session != null) {
				session.close();
			}
			if (window != null) {
				window.close();
			}
		}
	}

	private WindowInfo find(String title) throws InterruptedException {
		long deadline = System.nanoTime() + FIND_TIMEOUT.toNanos();
		while (true) {
			List<WindowInfo> windows = source.listWindows();
			int listed = windows.size();
			for (WindowInfo w : windows) {
				if (title.equals(w.title())) {
					dpi = diagnostics == null ? -1 : diagnostics.dpiForWindow(w);
					listedWidth = w.width();
					listedHeight = w.height();
					pass(STEP_FIND, "found as app \"" + w.appName() + "\", " + size(w.width(), w.height())
							+ (dpi > 0 ? ", " + dpi + " DPI (" + Math.round(dpi * 100.0 / 96) + " %)" : "")
							+ ", among " + listed + " listed windows");
					return w;
				}
			}
			if (System.nanoTime() > deadline) {
				fail(STEP_FIND, "not in the window list after " + FIND_TIMEOUT.toSeconds() + " s (" + listed + " windows listed)");
				return null;
			}
			Thread.sleep(200);
		}
	}

	/** Captures for the configured time, verifying every frame. False (step failed) if no frame arrived. */
	private boolean capture(CaptureSession session) throws InterruptedException {
		// Wait for the first frame (the session starts its thread and allocates its buffers first).
		if (!waitFor(session, s -> s.kind() == SessionStatus.Kind.LIVE, START_TIMEOUT)) {
			fail(STEP_CAPTURE, "no frame within " + START_TIMEOUT.toSeconds() + " s; status " + session.status().kind());
			return false;
		}
		drain(session);
		long start = System.nanoTime();
		long end = start + options.captureTime().toNanos();
		while (System.nanoTime() < end) {
			Frame frame = session.takeNewest();
			if (frame == null) {
				// Not Thread.sleep: on Windows a short sleep raises the process's timer resolution while it lasts, which
				// would make the capture thread's pacing look better than in the game, where nothing sleeps.
				LockSupport.parkNanos(2_000_000L);
				continue;
			}
			try {
				analyse(frame);
			} finally {
				session.release(frame);
			}
		}
		double seconds = (System.nanoTime() - start) / 1e9;
		gdiDuring = gdiCount();
		SessionStatus status = session.status();
		statusFps = status.fps();
		receivedFps = frames / seconds;
		if (session instanceof InstrumentedSession instrumented) {
			stats = instrumented.stats();
		}
		if (frames < MIN_FRAMES) {
			fail(STEP_CAPTURE, frames + " frames in " + format(seconds) + " s (status " + status.kind() + ")");
			return frames > 0;
		}
		pass(STEP_CAPTURE, frames + " frames in " + format(seconds) + " s (" + format(receivedFps) + " fps received), window "
				+ size(sourceWidth, sourceHeight) + (frameWidth != sourceWidth ? ", published " + size(frameWidth, frameHeight) : "")
				+ timing());
		return true;
	}

	private String timing() {
		if (stats == null || Double.isNaN(stats.averageMillis())) {
			return "";
		}
		return String.format(Locale.ROOT, "; capture %.1f ms avg, %.1f ms worst per frame (grab %.1f + convert %.1f ms;"
						+ " first frame %.1f ms), enough for %.0f fps; frame interval p50 %.1f ms, p95 %.1f ms",
				stats.averageMillis(), stats.worstMillis(), stats.averageGrabMillis(), stats.averageConvertMillis(),
				stats.firstFrameMillis(), stats.capacityFps(), stats.intervalP50Millis(), stats.intervalP95Millis());
	}

	private void analyse(Frame frame) {
		frames++;
		sourceWidth = frame.sourceWidth();
		sourceHeight = frame.sourceHeight();
		frameWidth = frame.width();
		frameHeight = frame.height();
		Optional<PatternCheck.Region> region = PatternCheck.locateRgba(frame.rgba(), frame.width(), frame.height());
		if (region.isEmpty()) {
			problems.merge("pattern not found in the frame", 1, Integer::sum);
			return;
		}
		patternWidth = region.get().width();
		patternHeight = region.get().height();
		PatternCheck.Result result = PatternCheck.verifyRgba(frame.rgba(), frame.width(), frame.height(), region.get());
		boolean ok = true;
		for (PatternCheck.Check c : new PatternCheck.Check[] {
				PatternCheck.Check.QUADRANTS, PatternCheck.Check.ORIENTATION, PatternCheck.Check.ALPHA}) {
			if (!result.passed(c)) {
				ok = false;
				problems.merge(c.name().toLowerCase(Locale.ROOT) + ": " + result.outcome(c).reason(), 1, Integer::sum);
			}
		}
		if (ok) {
			patternFrames++;
		}
		OptionalInt counter = result.counter();
		if (counter.isPresent()) {
			counterFrames++;
			int value = counter.getAsInt();
			if (lastCounter >= 0) {
				counterPairs++;
				int step = (value - lastCounter) & 0xFFFF;
				if (step == 0) {
					repeatedCounters++; // captured again before the window drew its next frame: fine
				} else if (step >= MAX_COUNTER_STEP) {
					backwardCounters++; // went back (or jumped implausibly far)
				}
			}
			counters.add(value);
			lastCounter = value;
		}
	}

	private void checkPattern() {
		if (patternFrames >= Math.ceil(frames * PATTERN_PASS_SHARE)) {
			pass(STEP_PATTERN, patternFrames + " of " + frames + " frames right" + mostCommonProblem());
		} else {
			fail(STEP_PATTERN, "only " + patternFrames + " of " + frames + " frames right" + mostCommonProblem());
		}
	}

	private void checkCounter() {
		String detail = counterFrames + " of " + frames + " frames decoded, " + counters.size() + " distinct values, "
				+ repeatedCounters + " repeated, " + backwardCounters + " backwards";
		boolean ok = counterFrames >= Math.ceil(frames * COUNTER_DECODE_SHARE)
				&& counters.size() >= MIN_DISTINCT_COUNTERS
				&& backwardCounters <= Math.floor(counterPairs * MAX_BACKWARD_SHARE);
		if (ok) {
			pass(STEP_COUNTER, detail);
		} else {
			fail(STEP_COUNTER, detail + mostCommonProblem());
		}
	}

	private String mostCommonProblem() {
		return problems.entrySet().stream()
				.max(Map.Entry.comparingByValue())
				.map(e -> "; most common problem (" + e.getValue() + " frames): " + e.getKey())
				.orElse("");
	}

	private void checkMinimize(CaptureSession session, TestWindowProcess window) throws IOException, InterruptedException {
		window.send(TestWindowMain.MINIMIZE);
		if (!waitFor(session, s -> s.kind() == SessionStatus.Kind.PAUSED_MINIMIZED, STATE_TIMEOUT)) {
			fail(STEP_MINIMIZE, "status stayed " + session.status().kind() + " after minimizing");
			window.send(TestWindowMain.RESTORE);
			return;
		}
		drain(session);
		window.send(TestWindowMain.RESTORE);
		long deadline = System.nanoTime() + STATE_TIMEOUT.toNanos();
		while (System.nanoTime() < deadline) {
			Frame frame = session.takeNewest();
			if (frame != null) {
				session.release(frame);
				if (session.status().kind() == SessionStatus.Kind.LIVE) {
					pass(STEP_MINIMIZE, "PAUSED_MINIMIZED while minimized, LIVE with new frames after restore");
					return;
				}
			}
			Thread.sleep(10);
		}
		fail(STEP_MINIMIZE, "no new frame after restoring (status " + session.status().kind() + ")");
	}

	private void checkClosed(CaptureSession session, TestWindowProcess window) throws InterruptedException {
		boolean exited = window.end(STATE_TIMEOUT);
		if (!exited) {
			fail(STEP_CLOSED, "the test window did not exit when told to");
			return;
		}
		if (waitFor(session, s -> s.kind() == SessionStatus.Kind.CLOSED, STATE_TIMEOUT)) {
			pass(STEP_CLOSED, "status CLOSED after the test window exited");
		} else {
			fail(STEP_CLOSED, "status stayed " + session.status().kind() + " after the test window exited");
		}
	}

	private void cleanup(TestWindowProcess window) throws InterruptedException {
		List<String> notes = new ArrayList<>();
		boolean ok = true;
		notes.add("session closed");
		if (window.isAlive()) {
			ok = false;
			notes.add("test window still running (killed)");
		} else {
			notes.add("test window ended");
		}
		if (diagnostics != null && gdiBefore >= 0) {
			long deadline = System.nanoTime() + GDI_TIMEOUT.toNanos();
			do {
				gdiAfter = gdiCount();
				if (gdiAfter >= 0 && gdiAfter <= gdiBefore) {
					break;
				}
				Thread.sleep(100);
			} while (System.nanoTime() < deadline);
			boolean released = gdiAfter >= 0 && gdiAfter <= gdiBefore;
			ok &= released;
			notes.add("GDI objects " + gdiBefore + " before, " + gdiDuring + " while capturing, " + gdiAfter + " after"
					+ (released ? "" : " (not released)"));
		} else {
			notes.add("GDI object count not available");
		}
		if (ok) {
			pass(STEP_CLEANUP, String.join(", ", notes));
		} else {
			fail(STEP_CLEANUP, String.join(", ", notes));
		}
	}

	private static boolean waitFor(CaptureSession session, Predicate<SessionStatus> condition, Duration timeout)
			throws InterruptedException {
		long deadline = System.nanoTime() + timeout.toNanos();
		while (!condition.test(session.status())) {
			if (System.nanoTime() > deadline) {
				return false;
			}
			Thread.sleep(10);
		}
		return true;
	}

	private static void drain(CaptureSession session) {
		Frame frame = session.takeNewest();
		if (frame != null) {
			session.release(frame);
		}
	}

	private int gdiCount() {
		return diagnostics == null ? -1 : diagnostics.gdiObjectCount();
	}

	private void pass(String name, String detail) {
		record(name, Outcome.PASS, detail);
	}

	private void fail(String name, String detail) {
		record(name, Outcome.FAIL, detail);
	}

	private void skip(String name, String reason) {
		record(name, Outcome.SKIP, reason);
	}

	private void record(String name, Outcome outcome, String detail) {
		pendingSteps.remove(name);
		steps.add(new Step(name, outcome, detail));
	}

	/** Fails the first step that has not run yet and skips the rest. */
	private void failCurrent(String detail) {
		if (!pendingSteps.isEmpty()) {
			fail(pendingSteps.getFirst(), detail);
		}
		skipRest("an earlier step failed");
	}

	private void skipRest(String reason) {
		for (String name : List.copyOf(pendingSteps)) {
			skip(name, reason);
		}
	}

	private Result result() {
		Measurements m = new Measurements(frames, patternFrames, counterFrames, counters.size(), listedWidth, listedHeight,
				sourceWidth, sourceHeight, patternWidth, patternHeight,
				receivedFps, statusFps, stats, dpi, gdiBefore, gdiDuring, gdiAfter, testWindowInfo);
		List<String> report = new ArrayList<>();
		report.add("Capture source: " + source.id() + " (" + source.describe() + ")");
		for (Step s : steps) {
			report.add(s.line());
		}
		return new Result(List.copyOf(steps), m, List.copyOf(report));
	}

	private static String newToken() {
		byte[] bytes = new byte[4];
		new SecureRandom().nextBytes(bytes);
		StringBuilder token = new StringBuilder();
		for (byte b : bytes) {
			token.append(String.format(Locale.ROOT, "%02x", b));
		}
		return token.toString();
	}

	private static String size(int width, int height) {
		return width + " × " + height;
	}

	private static String format(double value) {
		return String.format(Locale.ROOT, "%.1f", value);
	}
}
