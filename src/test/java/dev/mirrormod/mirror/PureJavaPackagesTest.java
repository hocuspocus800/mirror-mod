package dev.mirrormod.mirror;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.core.MirrorGeometry;

/**
 * The logic the settings screen and the HUD are built from ({@code core}, {@code ui.panel}, {@code ui.raster},
 * {@code ui.UiScale}) has no Minecraft, Blaze3D or Fabric imports, so its unit tests cover it as it runs in the game.
 * Checked on the compiled classes: the classes a class refers to are named in its constant pool. (Minecraft is on the
 * test classpath, so compiling the tests would not catch an import.)
 */
class PureJavaPackagesTest {
	private static final List<String> FORBIDDEN = List.of("net/minecraft/", "com/mojang/", "net/fabricmc/");

	@Test
	void theSettingsLogicHasNoMinecraftImports() throws Exception {
		Path root = Path.of(MirrorGeometry.class.getResource("MirrorGeometry.class").toURI()).getParent().getParent();
		check(classesIn(root.resolve("core")));
		check(classesIn(root.resolve("ui/panel")));
		check(classesIn(root.resolve("ui/raster")));
		check(List.of(root.resolve("ui/UiScale.class")));
	}

	private static List<Path> classesIn(Path dir) throws IOException {
		try (Stream<Path> files = Files.walk(dir)) {
			List<Path> classes = files.filter(p -> p.toString().endsWith(".class")).toList();
			assertFalse(classes.isEmpty(), dir.toString());
			return classes;
		}
	}

	private static void check(List<Path> classes) throws IOException {
		for (Path c : classes) {
			String pool;
			try (InputStream in = Files.newInputStream(c)) {
				pool = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
			}
			for (String forbidden : FORBIDDEN) {
				assertFalse(pool.contains(forbidden), c.getFileName() + " refers to " + forbidden);
			}
		}
	}
}
