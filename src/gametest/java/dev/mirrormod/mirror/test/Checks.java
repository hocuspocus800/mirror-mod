package dev.mirrormod.mirror.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.fabricmc.loader.api.FabricLoader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The checks of one client game test: each is logged and reported as PASS or FAIL and the test goes on, so one run
 * shows every result; {@link #finish} writes the report into the game directory and fails the test if any check did.
 */
final class Checks {
	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror/gametest");

	private final String title;
	private final List<String> report = new ArrayList<>();
	private final List<String> failures = new ArrayList<>();

	Checks(String title) {
		this.title = title;
	}

	void check(boolean condition, String what) {
		String line = (condition ? "PASS " : "FAIL ") + what;
		report.add(line);
		LOGGER.info("{} check: {}", title, line);
		if (!condition) {
			failures.add(what);
		}
	}

	/** A measured value or an observation for the report. */
	void note(String line) {
		report.add(line);
		LOGGER.info("{}: {}", title, line);
	}

	/** Stops the test at once: for preconditions the rest of the test depends on. */
	static void require(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError("Failed: " + what);
		}
	}

	/** Writes the report to {@code fileName} in the game directory. */
	void write(String fileName) {
		Path file = FabricLoader.getInstance().getGameDir().resolve(fileName);
		try {
			Files.write(file, report);
			LOGGER.info("{} results written to {}", title, file.toAbsolutePath());
		} catch (IOException e) {
			throw new AssertionError("Cannot write " + file, e);
		}
	}

	/** Throws if any check failed. */
	void throwIfFailed() {
		if (!failures.isEmpty()) {
			throw new AssertionError(title + " checks failed: " + String.join("; ", failures));
		}
	}
}
