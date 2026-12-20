package dev.mirrormod.mirror.selftest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.CaptureSources;
import dev.mirrormod.mirror.capture.WindowInfo;

class CaptureCheckTest {
	@Test
	void anUnavailableSourceSkipsEveryStep() {
		CaptureCheck.Result result = CaptureCheck.run(CaptureSources.unavailable("not Windows (Mac OS X 27.2)"),
				CaptureCheck.Options.defaults());
		assertFalse(result.passed(), "nothing passed");
		assertEquals(List.of(CaptureCheck.STEP_START, CaptureCheck.STEP_FIND, CaptureCheck.STEP_CAPTURE,
						CaptureCheck.STEP_PATTERN, CaptureCheck.STEP_COUNTER, CaptureCheck.STEP_CLOSED, CaptureCheck.STEP_CLEANUP),
				result.steps().stream().map(CaptureCheck.Step::name).toList());
		for (CaptureCheck.Step step : result.steps()) {
			assertEquals(CaptureCheck.Outcome.SKIP, step.outcome());
			assertEquals("capture not available: not Windows (Mac OS X 27.2)", step.detail());
		}
		assertEquals("Capture source: unavailable (not Windows (Mac OS X 27.2))", result.report().getFirst());
		assertEquals("SKIP Start test window: capture not available: not Windows (Mac OS X 27.2)", result.report().get(1));
		assertEquals(-1, result.measurements().gdiBefore());
		assertTrue(Double.isNaN(result.measurements().receivedFps()));
	}

	@Test
	void theMinimizeStepIsListedOnlyWhenAsked() {
		CaptureCheck.Result result = CaptureCheck.run(CaptureSources.unavailable("x"),
				CaptureCheck.Options.defaults().withMinimizeCheck(true));
		assertTrue(result.steps().stream().anyMatch(s -> s.name().equals(CaptureCheck.STEP_MINIMIZE)));
	}

	@Test
	void stepLinesReadNaturally() {
		assertEquals("PASS Cleanup: session closed", new CaptureCheck.Step("Cleanup", CaptureCheck.Outcome.PASS, "session closed").line());
		assertEquals("FAIL Capture frames", new CaptureCheck.Step("Capture frames", CaptureCheck.Outcome.FAIL, "").line());
	}

	@Test
	void describesWindowsByAppNameAndSizeOnly() {
		List<WindowInfo> windows = List.of(
				new WindowInfo("win32", 1, 2, "Secret bank tab - Google Chrome", "Secret bank tab", "Google Chrome", 1920, 1032),
				new WindowInfo("win32", 3, 4, "notes.txt - Notepad", "notes.txt", "Notepad", 800, 600));
		List<String> lines = CaptureCheck.describeWindows(windows);
		assertEquals(List.of("2 windows passed the filter", "  Google Chrome, 1920 × 1032", "  Notepad, 800 × 600"), lines);
		assertTrue(lines.stream().noneMatch(l -> l.contains("Secret") || l.contains("notes")), "no titles");
		assertEquals(List.of("1 window passed the filter", "  Notepad, 800 × 600"),
				CaptureCheck.describeWindows(windows.subList(1, 2)));
	}

	@Test
	void classpathRootOfAJarResourceIsTheJar(@TempDir Path dir) throws Exception {
		Path jar = dir.resolve("mods dir").resolve("mirror-0.1.0.jar");
		URL url = URI.create("jar:" + jar.toUri() + "!/dev/mirrormod/mirror/selftest/TestWindowMain.class").toURL();
		assertEquals(Optional.of(jar), CaptureCheck.classpathRoot(url, "dev/mirrormod/mirror/selftest/TestWindowMain.class"));
	}

	@Test
	void classpathRootThroughAClassLoaderOverARealJar(@TempDir Path dir) throws Exception {
		// Like Knot: a class loader over the jar's file: URL (path.toUri().toURL(), so spaces and non-ASCII are encoded).
		Path jar = dir.resolve("Application Support/.minecraft mods ü").resolve("mirror-0.1.0.jar");
		Files.createDirectories(jar.getParent());
		String resource = "dev/mirrormod/mirror/selftest/TestWindowMain.class";
		try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
			out.putNextEntry(new JarEntry(resource));
			out.write(new byte[] {(byte) 0xCA, (byte) 0xFE});
			out.closeEntry();
		}
		try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
			URL url = loader.getResource(resource);
			assertEquals("jar", url.getProtocol());
			assertEquals(Optional.of(jar), CaptureCheck.classpathRoot(url, resource));
		}
	}

	@Test
	void classpathRootOfADirectoryResourceIsTheDirectory(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("classes/java/main/dev/mirrormod/mirror/selftest/TestWindowMain.class");
		URL url = file.toUri().toURL();
		assertEquals(Optional.of(dir.resolve("classes/java/main")),
				CaptureCheck.classpathRoot(url, "dev/mirrormod/mirror/selftest/TestWindowMain.class"));
		assertEquals(Optional.empty(), CaptureCheck.classpathRoot(null, "x"));
		assertEquals(Optional.empty(), CaptureCheck.classpathRoot(URI.create("http://example.com/x.class").toURL(), "x.class"));
	}

	@Test
	void testWindowClasspathFindsTheClassesAndTheFont() {
		String classpath = CaptureCheck.testWindowClasspath();
		boolean hasClass = false;
		boolean hasFont = false;
		for (String entry : classpath.split(File.pathSeparator)) {
			Path root = Path.of(entry);
			hasClass |= Files.exists(root.resolve("dev/mirrormod/mirror/selftest/TestWindowMain.class"));
			hasFont |= Files.exists(root.resolve("assets/mirror/fonts/Geist-Regular.ttf"));
		}
		assertTrue(hasClass && hasFont, classpath);
	}

	@Test
	void currentJavaIsAnExecutableOfThisRuntime() {
		Path java = CaptureCheck.currentJava();
		assertTrue(Files.isRegularFile(java), java.toString());
		assertTrue(java.startsWith(Path.of(System.getProperty("java.home"))));
	}

	@Test
	void defaultOptionsCaptureForThreeSeconds() {
		CaptureCheck.Options options = CaptureCheck.Options.defaults();
		assertEquals(Duration.ofSeconds(3), options.captureTime());
		assertFalse(options.checkMinimize());
		assertEquals(List.of("-Dsun.java2d.d3d=false"), options.withJvmArgs(List.of("-Dsun.java2d.d3d=false")).jvmArgs());
	}

	@Test
	void javaLaunchersAreRecognisedByName() {
		for (String name : List.of("java", "java.exe", "javaw.exe", "JAVAW.EXE")) {
			assertTrue(CaptureCheck.isJavaLauncher(name), name);
		}
		for (String name : List.of("MinecraftLauncher.exe", "javac", "java.dll", "prismlauncher")) {
			assertFalse(CaptureCheck.isJavaLauncher(name), name);
		}
	}

	@Test
	void environmentAndClasspathCanBeChanged() {
		CaptureCheck.Options options = CaptureCheck.Options.defaults()
				.withEnvironment(Map.of("__COMPAT_LAYER", "DPIUNAWARE")).withClasspath("mirror.jar");
		assertEquals(Map.of("__COMPAT_LAYER", "DPIUNAWARE"), options.environment());
		assertEquals("mirror.jar", options.classpath());
		assertTrue(CaptureCheck.Options.defaults().environment().isEmpty());
	}

	@Test
	void aJavaThatCannotStartFailsTheFirstStepAndSkipsTheRest(@TempDir Path dir) {
		CaptureCheck.Result result = CaptureCheck.run(new AvailableSource(), new CaptureCheck.Options(dir.resolve("no-java"),
				"x.jar", List.of(), Map.of(), Duration.ofSeconds(1), false));
		assertEquals(CaptureCheck.Outcome.FAIL, result.steps().getFirst().outcome());
		assertTrue(result.steps().getFirst().detail().contains("IOException"), result.steps().getFirst().detail());
		assertTrue(result.steps().stream().skip(1).allMatch(s -> s.outcome() == CaptureCheck.Outcome.SKIP));
	}

	/** Claims to be available; the check never gets as far as listing or opening. */
	private static final class AvailableSource implements CaptureSource {
		@Override
		public String id() {
			return "fake";
		}

		@Override
		public boolean isAvailable() {
			return true;
		}

		@Override
		public String describe() {
			return "fake";
		}

		@Override
		public List<WindowInfo> listWindows() {
			return List.of();
		}

		@Override
		public CaptureSession open(WindowInfo window, CaptureSettings settings) {
			throw new AssertionError("not reached");
		}
	}
}
