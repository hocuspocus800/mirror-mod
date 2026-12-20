package dev.mirrormod.mirror.selftest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.CaptureSources;

/**
 * The package rules of the capture, pattern and self-test code, checked on the compiled classes: class names a class
 * refers to appear in its constant pool, so a plain byte search finds every dependency.
 */
class DependencyRulesTest {
	private static Path classesRoot() throws URISyntaxException {
		Path anyClass = Path.of(CaptureSources.class.getResource("CaptureSources.class").toURI());
		return anyClass.getParent().getParent().getParent().getParent().getParent(); // .../dev/mirrormod/mirror/capture
	}

	private static List<Path> classesIn(String packagePath) throws IOException, URISyntaxException {
		Path dir = classesRoot().resolve(packagePath);
		try (Stream<Path> files = Files.walk(dir)) {
			return files.filter(p -> p.toString().endsWith(".class")).toList();
		}
	}

	private static String constants(Path classFile) throws IOException {
		try (InputStream in = Files.newInputStream(classFile)) {
			return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
		}
	}

	@Test
	void captureAndPatternCodeHasNoMinecraftImports() throws Exception {
		for (String pkg : new String[] {"dev/mirrormod/mirror/capture", "dev/mirrormod/mirror/pattern"}) {
			List<Path> classes = classesIn(pkg);
			assertFalse(classes.isEmpty(), pkg);
			for (Path c : classes) {
				String pool = constants(c);
				assertFalse(pool.contains("net/minecraft/") || pool.contains("com/mojang/") || pool.contains("net/fabricmc/"),
						c + " refers to Minecraft or Fabric");
			}
		}
	}

	@Test
	void theTestWindowUsesAwtAndThePatternOnly() throws Exception {
		for (String name : new String[] {"TestWindowMain", "TestWindowMain$1"}) {
			Path c = classesRoot().resolve("dev/mirrormod/mirror/selftest/" + name + ".class");
			assertTrue(Files.exists(c), c.toString());
			String pool = constants(c);
			assertFalse(pool.contains("net/minecraft/") || pool.contains("com/sun/jna/") || pool.contains("org/slf4j/")
					|| pool.contains("dev/mirrormod/mirror/capture/"), c + " must load neither Minecraft nor JNA");
		}
	}

	@Test
	void thePatternNeverTouchesOnScreenAwt() throws Exception {
		for (Path c : classesIn("dev/mirrormod/mirror/pattern")) {
			String pool = constants(c);
			for (String forbidden : new String[] {"java/awt/Toolkit", "java/awt/Desktop", "java/awt/Robot", "java/awt/Frame",
					"java/awt/Window", "java/awt/Canvas", "javax/swing/", "com/sun/jna/"}) {
				assertFalse(pool.contains(forbidden), c + " refers to " + forbidden);
			}
		}
	}

	@Test
	void onlyTheWin32PackageUsesJna() throws Exception {
		for (Path c : classesIn("dev/mirrormod/mirror/capture")) {
			if (!c.toString().contains("win32")) {
				assertFalse(constants(c).contains("com/sun/jna/"), c + " uses JNA outside capture.win32");
			}
		}
	}

	@Test
	void jnaPlatformMappingsAreNotUsed() throws Exception {
		for (Path c : classesIn("dev/mirrormod/mirror/capture/win32")) {
			assertFalse(constants(c).contains("com/sun/jna/platform/"), c + " uses jna-platform");
		}
	}

	@Test
	void onlyTheSelfTestRunnerTouchesTheGame() throws Exception {
		for (Path c : classesIn("dev/mirrormod/mirror/selftest")) {
			if (c.getFileName().toString().startsWith("SelfTestRunner")) {
				continue;
			}
			String pool = constants(c);
			assertFalse(pool.contains("net/minecraft/") || pool.contains("com/mojang/") || pool.contains("net/fabricmc/")
					|| pool.contains("org/lwjgl/") || pool.contains("dev/mirrormod/mirror/Mirror"),
					c + " refers to Minecraft, Fabric, LWJGL or the game-side runtime");
		}
	}
}
