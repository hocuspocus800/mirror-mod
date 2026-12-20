package dev.mirrormod.mirror.selftest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureStats;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.selftest.CaptureCheck.Outcome;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * {@code /mirror selftest} without Minecraft: five steps, each PASS, FAIL or SKIP, and a report for
 * {@value #REPORT_FILE}. The game's part (facts only the game knows, the texture upload, pausing the user's mirror,
 * chat) comes in through a {@link Host}; {@link SelfTestRunner} is the in-game host, the Windows CI job runs the same
 * steps with a host that has no game.
 *
 * <ol>
 *   <li>Environment ({@link EnvironmentProbe}).</li>
 *   <li>UI drawing ({@link UiDrawCheck}, then {@link Host#upload}).</li>
 *   <li>Window list: how many windows the platform source lists, app name and size of each, no titles.</li>
 *   <li>Capture ({@link CaptureCheck} without its minimize check): the test window started on this Java runtime from
 *       this jar, found through the mod's own list, captured and verified. On a scaled display the same again with the
 *       test window forced DPI-unaware ({@value #COMPAT_LAYER}={@value #DPI_UNAWARE}), whose picture must fill the
 *       frame.</li>
 *   <li>Cleanup: the session reports the window closed when the test window exits, every GDI object is released.</li>
 * </ol>
 * Steps 3 to 5 report SKIP when this is not Windows. The user's own mirror is paused (its session closed and none
 * opened) during steps 4 and 5 so it does not disturb the GDI count, and let go after them in every case.
 *
 * <p>Never throws. Runs on the caller's thread for 5 to 20 seconds: never call it on the render thread.
 */
public final class SelfTest {
	public static final String REPORT_FILE = "mirror-selftest.txt";
	public static final List<String> STEP_NAMES = List.of("Environment", "UI drawing", "Window list", "Capture", "Cleanup");
	static final String COMPAT_LAYER = "__COMPAT_LAYER";
	static final String DPI_UNAWARE = "DPIUNAWARE";
	static final String UNAWARE = "DPI-unaware window";
	/** Share of the frame the pattern must cover when the test window is DPI-unaware (it fills its client area). */
	private static final double UNAWARE_FILL = 0.9;
	private static final Pattern AWT_SCALE = Pattern.compile("scale (\\d+(?:\\.\\d+)?)");

	/**
	 * One step's verdict.
	 *
	 * @param summary one line for chat
	 * @param details the report lines
	 */
	public record Step(int number, String name, Outcome outcome, String summary, List<String> details) {
		public Step {
			details = List.copyOf(details);
		}

		/** {@code "PASS 1 Environment: ..."}, the chat line. */
		public String line() {
			return outcome + " " + number + " " + name + (summary.isEmpty() ? "" : ": " + summary);
		}

		/** {@code "[1/5] Environment: PASS"}, the report's section heading. */
		public String heading() {
			return "[" + number + "/" + STEP_NAMES.size() + "] " + name + ": " + outcome;
		}
	}

	/** What the self-test needs from the game. Any method may throw; the step it belongs to then fails. */
	public interface Host {
		/** Facts only the game knows, read on the render thread; empty outside the game. */
		Optional<GameFacts> gameFacts() throws Exception;

		/** Uploads the canvas into a texture on the render thread as the settings screen does; a report line, or empty outside the game. */
		Optional<String> upload(UiCanvas canvas) throws Exception;

		/**
		 * Pauses the user's mirror for the capture steps: closes its session if one is running and opens none until
		 * {@link #resumeMirror()}; true if a session was running.
		 */
		boolean pauseMirror() throws Exception;

		/**
		 * Lets the mirror capture again. Called after the capture steps every time, also when {@link #pauseMirror()}
		 * returned false or threw (a pause that timed out may still happen later, and must not stay on).
		 */
		void resumeMirror() throws Exception;

		/** A step finished: the game prints {@link Step#line()} in chat. Called in step order. */
		void stepFinished(Step step);
	}

	/**
	 * @param windows whether this is Windows (steps 3 to 5 are skipped elsewhere)
	 * @param capture the capture check's options (its minimize check stays off in game)
	 */
	public record Options(boolean windows, CaptureCheck.Options capture) {
		public static Options defaults() {
			return new Options(System.getProperty("os.name", "").startsWith("Windows"), CaptureCheck.Options.defaults());
		}
	}

	/**
	 * @param steps  the five steps in order
	 * @param report the lines of {@value #REPORT_FILE}
	 */
	public record Result(List<Step> steps, List<String> report) {
		public Result {
			steps = List.copyOf(steps);
			report = List.copyOf(report);
		}

		/** No step failed. */
		public boolean passed() {
			return steps.stream().noneMatch(s -> s.outcome() == Outcome.FAIL);
		}

		public long count(Outcome outcome) {
			return steps.stream().filter(s -> s.outcome() == outcome).count();
		}

		/** {@code "PASS: 2 PASS, 0 FAIL, 3 SKIP"}. */
		public String verdict() {
			return (passed() ? "PASS" : "FAIL") + ": " + count(Outcome.PASS) + " PASS, " + count(Outcome.FAIL) + " FAIL, "
					+ count(Outcome.SKIP) + " SKIP";
		}
	}

	private final Host host;
	private final CaptureSource platform;
	private final Options options;
	private final List<Step> steps = new ArrayList<>();
	private float uiScale = 1f;
	private int displayDpi = -1;

	private SelfTest(Host host, CaptureSource platform, Options options) {
		this.host = host;
		this.platform = platform;
		this.options = options;
	}

	/** Runs the five steps; see the class comment. Never throws. */
	public static Result run(Host host, CaptureSource platform, Options options) {
		SelfTest test = new SelfTest(host, platform, options);
		long start = System.nanoTime();
		test.add(1, test::environment);
		test.add(2, test::uiDrawing);
		test.add(3, test::windowList);
		test.captureAndCleanup();
		return new Result(test.steps, test.report((System.nanoTime() - start) / 1e9));
	}

	/** Writes the report to {@code dir/}{@value #REPORT_FILE} (UTF-8) and returns the file. */
	public static Path writeReport(Path dir, Result result) throws IOException {
		Path file = dir.resolve(REPORT_FILE);
		Files.write(file, result.report(), StandardCharsets.UTF_8);
		return file;
	}

	/**
	 * {@code text} with the user's home directory shown as {@code ~}: the report is meant to be sent back, and paths
	 * such as {@code java.home} or the mods folder often contain the user name.
	 */
	static String withoutHome(String text, String home) {
		if (home == null || home.length() < 3) {
			return text;
		}
		return text.replace(home, "~");
	}

	// ---- Steps ----

	private interface StepBody {
		Step run() throws Exception;
	}

	private void add(int number, StepBody body) {
		Step step;
		try {
			step = body.run();
		} catch (Throwable t) {
			step = new Step(number, STEP_NAMES.get(number - 1), Outcome.FAIL, "failed: " + t, List.of("Failed: " + t));
		}
		add(step);
	}

	private void add(Step step) {
		String home = System.getProperty("user.home");
		List<String> details = step.details().stream().map(line -> withoutHome(line, home)).toList();
		Step clean = new Step(step.number(), step.name(), step.outcome(), withoutHome(step.summary(), home), details);
		steps.add(clean);
		try {
			host.stepFinished(clean);
		} catch (Throwable t) {
			// Chat is a convenience; the report still has everything.
		}
	}

	private Step environment() {
		GameFacts game = null;
		String gameProblem = null;
		try {
			game = host.gameFacts().orElse(null);
		} catch (Throwable t) {
			gameProblem = "the game did not report its facts: " + t;
		}
		EnvironmentProbe.Facts facts = EnvironmentProbe.collect(game, platform, options.windows());
		displayDpi = facts.displayDpi();
		if (game != null && game.framebufferWidth() > 0 && game.framebufferHeight() > 0) {
			uiScale = UiScale.forFramebuffer(game.framebufferWidth(), game.framebufferHeight());
		}
		List<String> lines = new ArrayList<>(facts.lines());
		String problem = facts.problem();
		if (gameProblem != null) {
			lines.add(gameProblem);
			problem = problem == null ? gameProblem : problem + "; " + gameProblem;
		}
		return new Step(1, STEP_NAMES.get(0), problem == null ? Outcome.PASS : Outcome.FAIL,
				problem == null ? facts.summary() : problem, lines);
	}

	private Step uiDrawing() {
		UiDrawCheck.Result raster = UiDrawCheck.run(uiScale);
		List<String> lines = new ArrayList<>(raster.lines());
		String problem = raster.problem();
		String summary = raster.summary();
		if (raster.canvas() != null) {
			try (UiCanvas canvas = raster.canvas()) {
				Optional<String> upload = host.upload(canvas);
				lines.add("Upload: " + upload.orElse("not done (outside the game)"));
				if (upload.isPresent() && problem == null) {
					summary += ", uploaded";
				}
			} catch (Throwable t) {
				lines.add("Upload: failed: " + t);
				problem = (problem == null ? "" : problem + "; ") + "upload failed: " + t;
				summary = problem;
			}
		}
		return new Step(2, STEP_NAMES.get(1), problem == null ? Outcome.PASS : Outcome.FAIL, summary, lines);
	}

	private Step windowList() {
		String name = STEP_NAMES.get(2);
		if (!options.windows()) {
			return skipped(3, platform.describe());
		}
		if (!platform.isAvailable()) {
			return new Step(3, name, Outcome.FAIL, "capture layer not loaded: " + platform.describe(),
					List.of("Capture layer not loaded: " + platform.describe()));
		}
		long start = System.nanoTime();
		List<WindowInfo> windows = platform.listWindows();
		double millis = (System.nanoTime() - start) / 1e6;
		List<String> lines = new ArrayList<>(CaptureCheck.describeWindows(windows));
		lines.add(String.format(Locale.ROOT, "Listed in %.1f ms", millis));
		List<String> apps = windows.stream().map(WindowInfo::appName).distinct().limit(6).toList();
		String summary = lines.getFirst() + (apps.isEmpty() ? "" : " (" + String.join(", ", apps)
				+ (windows.stream().map(WindowInfo::appName).distinct().count() > apps.size() ? ", ..." : "") + ")");
		return new Step(3, name, Outcome.PASS, summary, lines);
	}

	private void captureAndCleanup() {
		if (!options.windows()) {
			add(skipped(4, platform.describe()));
			add(skipped(5, platform.describe()));
			return;
		}
		if (!platform.isAvailable()) {
			add(new Step(4, STEP_NAMES.get(3), Outcome.FAIL, "capture layer not loaded: " + platform.describe(),
					List.of("Capture layer not loaded: " + platform.describe())));
			add(skipped(5, "the capture did not run"));
			return;
		}
		List<String> notes = new ArrayList<>();
		boolean paused = false;
		try {
			paused = host.pauseMirror();
			if (paused) {
				notes.add("Your mirror was paused for this step and the next, and started again after them.");
			}
		} catch (Throwable t) {
			notes.add("Could not pause your mirror (" + t + "); its GDI objects may blur the cleanup count.");
		}
		Step capture;
		Step cleanup;
		try {
			CaptureCheck.Result main = CaptureCheck.run(platform, options.capture());
			Variant unaware = unawareVariant(main);
			capture = captureStep(main, unaware, notes);
			cleanup = cleanupStep(main, unaware);
		} catch (Throwable t) {
			capture = new Step(4, STEP_NAMES.get(3), Outcome.FAIL, "failed: " + t, List.of("Failed: " + t));
			cleanup = skipped(5, "the capture did not run");
		}
		add(capture);
		String resumeProblem = null;
		try {
			host.resumeMirror();
		} catch (Throwable t) {
			if (paused) {
				resumeProblem = "could not start your mirror again: " + t;
			}
		}
		if (resumeProblem != null) {
			List<String> details = new ArrayList<>(cleanup.details());
			details.add(resumeProblem);
			cleanup = new Step(5, cleanup.name(), Outcome.FAIL, resumeProblem, details);
		}
		add(cleanup);
	}

	/** The DPI-unaware run, or why it did not run. */
	private record Variant(CaptureCheck.Result result, String skipped) {
	}

	private Variant unawareVariant(CaptureCheck.Result main) {
		if (!main.passed()) {
			return new Variant(null, "the main capture check did not pass");
		}
		if (displayDpi <= 0 || displayDpi == EnvironmentProbe.DEFAULT_DPI) {
			return new Variant(null, displayDpi <= 0 ? "display scaling unknown" : "display at 100 %, nothing is scaled");
		}
		return new Variant(CaptureCheck.run(platform, options.capture().withEnvironment(Map.of(COMPAT_LAYER, DPI_UNAWARE))),
				null);
	}

	private Step captureStep(CaptureCheck.Result main, Variant unaware, List<String> notes) {
		List<String> lines = new ArrayList<>(notes);
		lines.add("Test window: " + options.capture().java() + " -cp " + options.capture().classpath());
		lines.add(main.report().getFirst());
		List<CaptureCheck.Step> subSteps = captureSubSteps(main);
		subSteps.forEach(s -> lines.add(s.line()));
		CaptureCheck.Measurements m = main.measurements();
		lines.add(numbers(m));
		Outcome outcome = combine(subSteps);
		String summary = outcome == Outcome.FAIL ? firstFailure(subSteps) : captureSummary(m);

		Outcome variant;
		String variantLine;
		if (unaware.result() == null) {
			variant = Outcome.SKIP;
			variantLine = unaware.skipped();
		} else {
			CaptureCheck.Result r = unaware.result();
			CaptureCheck.Measurements u = r.measurements();
			double awtScale = awtScale(u.testWindowInfo());
			List<CaptureCheck.Step> unawareSteps = captureSubSteps(r);
			double fill = u.sourceWidth() > 0 && u.patternWidth() > 0 ? u.patternWidth() / (double) u.sourceWidth() : 0;
			String sizes = "captured " + u.sourceWidth() + " × " + u.sourceHeight() + " of a window listed at "
					+ u.listedWidth() + " × " + u.listedHeight() + ", pattern " + u.patternWidth() + " × "
					+ u.patternHeight() + String.format(Locale.ROOT, " (%.0f %% of the frame's width)", fill * 100);
			if (combine(unawareSteps) == Outcome.FAIL) {
				variant = Outcome.FAIL;
				variantLine = firstFailure(unawareSteps);
			} else if (Math.abs(awtScale - 1.0) > 0.01) {
				variant = Outcome.SKIP;
				variantLine = "the compatibility layer had no effect (the test window drew at scale " + awtScale + ")";
			} else if (fill < UNAWARE_FILL) {
				variant = Outcome.FAIL;
				variantLine = "the picture fills only part of the frame: " + sizes;
			} else {
				variant = Outcome.PASS;
				variantLine = u.patternFrames() + " of " + u.frames() + " frames right, " + sizes;
			}
			lines.add(UNAWARE + " (" + COMPAT_LAYER + "=" + DPI_UNAWARE + "):");
			unawareSteps.forEach(s -> lines.add("  " + s.line()));
			lines.add("  " + numbers(u));
		}
		lines.add(variant + " " + UNAWARE + ": " + variantLine);
		if (variant == Outcome.FAIL) {
			outcome = Outcome.FAIL;
			summary = UNAWARE + ": " + variantLine;
		}
		return new Step(4, STEP_NAMES.get(3), outcome, summary, lines);
	}

	private Step cleanupStep(CaptureCheck.Result main, Variant unaware) {
		List<String> lines = new ArrayList<>();
		List<CaptureCheck.Step> subSteps = new ArrayList<>(cleanupSubSteps(main));
		subSteps.forEach(s -> lines.add(s.line()));
		if (unaware.result() != null) {
			for (CaptureCheck.Step s : cleanupSubSteps(unaware.result())) {
				subSteps.add(s);
				lines.add(UNAWARE + ": " + s.line());
			}
		}
		Outcome outcome = combine(subSteps);
		CaptureCheck.Measurements m = main.measurements();
		String summary = outcome == Outcome.FAIL ? firstFailure(subSteps)
				: outcome == Outcome.SKIP ? "the capture did not get that far"
				: "test window closed, session released" + (m.gdiBefore() >= 0
						? ", GDI objects " + m.gdiBefore() + " → " + m.gdiDuring() + " → " + m.gdiAfter() : "");
		return new Step(5, STEP_NAMES.get(4), outcome, summary, lines);
	}

	// ---- Helpers ----

	private static boolean isCleanup(CaptureCheck.Step step) {
		return step.name().equals(CaptureCheck.STEP_CLOSED) || step.name().equals(CaptureCheck.STEP_CLEANUP);
	}

	private static List<CaptureCheck.Step> captureSubSteps(CaptureCheck.Result result) {
		return result.steps().stream().filter(s -> !isCleanup(s)).toList();
	}

	private static List<CaptureCheck.Step> cleanupSubSteps(CaptureCheck.Result result) {
		return result.steps().stream().filter(SelfTest::isCleanup).toList();
	}

	/** FAIL if any failed, else PASS if any passed, else SKIP. */
	static Outcome combine(List<CaptureCheck.Step> subSteps) {
		if (subSteps.stream().anyMatch(s -> s.outcome() == Outcome.FAIL)) {
			return Outcome.FAIL;
		}
		return subSteps.stream().anyMatch(s -> s.outcome() == Outcome.PASS) ? Outcome.PASS : Outcome.SKIP;
	}

	private static String firstFailure(List<CaptureCheck.Step> subSteps) {
		return subSteps.stream().filter(s -> s.outcome() == Outcome.FAIL).findFirst()
				.map(s -> s.name() + ": " + s.detail()).orElse("");
	}

	private static String captureSummary(CaptureCheck.Measurements m) {
		CaptureStats stats = m.stats();
		String timing = stats == null || Double.isNaN(stats.averageMillis()) ? ""
				: String.format(Locale.ROOT, ", capture %.1f ms avg / %.1f ms worst, frame interval p50 %.1f / p95 %.1f ms",
				stats.averageMillis(), stats.worstMillis(), stats.intervalP50Millis(), stats.intervalP95Millis());
		return String.format(Locale.ROOT, "%d of %d frames right at %d × %d, %.1f fps", m.patternFrames(), m.frames(),
				m.sourceWidth(), m.sourceHeight(), m.statusFps()) + timing;
	}

	private static String numbers(CaptureCheck.Measurements m) {
		CaptureStats s = m.stats();
		String line = String.format(Locale.ROOT, "Numbers: window listed %d × %d, captured %d × %d, %d DPI, %d frames,"
						+ " %.1f fps received, status %.1f fps", m.listedWidth(), m.listedHeight(), m.sourceWidth(),
				m.sourceHeight(), m.dpi(), m.frames(), m.receivedFps(), m.statusFps());
		if (s != null) {
			line += String.format(Locale.ROOT, "; capture per frame avg %.2f ms, worst %.2f ms, first %.2f ms (grab %.2f +"
							+ " convert %.2f ms), enough for %.0f fps; frame interval p50 %.2f ms, p95 %.2f ms; %d failures",
					s.averageMillis(), s.worstMillis(), s.firstFrameMillis(), s.averageGrabMillis(),
					s.averageConvertMillis(), s.capacityFps(), s.intervalP50Millis(), s.intervalP95Millis(), s.failures());
		}
		if (!m.testWindowInfo().isEmpty()) {
			line += "; test window: " + String.join("; ", m.testWindowInfo());
		}
		return line;
	}

	/** The Java2D scale the test window reported ({@code "pattern 640 x 360 scale 1.50 ..."}); NaN if it did not. */
	static double awtScale(List<String> testWindowInfo) {
		for (String line : testWindowInfo) {
			Matcher matcher = AWT_SCALE.matcher(line);
			if (matcher.find()) {
				return Double.parseDouble(matcher.group(1));
			}
		}
		return Double.NaN;
	}

	private static Step skipped(int number, String reason) {
		return new Step(number, STEP_NAMES.get(number - 1), Outcome.SKIP, reason, List.of("Skipped: " + reason));
	}

	private List<String> report(double seconds) {
		Result partial = new Result(steps, List.of());
		List<String> lines = new ArrayList<>();
		lines.add("Mirror self-test report");
		lines.add("Written " + ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xx", Locale.ROOT))
				+ String.format(Locale.ROOT, ", took %.2f s", seconds));
		lines.add("Result: " + partial.verdict());
		lines.add("The report holds app names, sizes and timings: no window titles except the test window's, no pixels.");
		for (Step step : steps) {
			lines.add("");
			lines.add(step.heading());
			step.details().forEach(detail -> lines.add("  " + detail));
		}
		return lines;
	}
}
