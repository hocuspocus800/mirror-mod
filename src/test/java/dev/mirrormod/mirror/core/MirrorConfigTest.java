package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MirrorConfigTest {
	@TempDir
	Path dir;

	private final List<String> warnings = new ArrayList<>();

	private Path file() {
		return dir.resolve("config").resolve("mirror.json");
	}

	private MirrorConfig loadText(String json) throws IOException {
		Files.createDirectories(file().getParent());
		Files.writeString(file(), json);
		return MirrorConfig.load(file(), warnings::add);
	}

	private static void assertDefaults(MirrorConfig config) {
		assertTrue(config.isEnabled());
		assertEquals(100, config.opacity());
		assertNull(config.mirror());
		assertNull(config.selectedApp());
		assertNull(config.selectedTitle());
		assertNull(config.showTestPattern());
		assertEquals(30, config.captureFps());
	}

	@Test
	void defaults() {
		MirrorConfig config = new MirrorConfig();
		assertDefaults(config);
		assertTrue(config.showTestPattern(true));
		assertFalse(config.showTestPattern(false));
	}

	@Test
	void roundTrip() {
		MirrorConfig config = new MirrorConfig();
		config.setEnabled(false);
		config.setOpacity(60);
		config.setMirror(new RectFractions(0.0125, 24 / 1080.0, 1 / 3.0));
		config.setSelection("Google Chrome", "Lofi beats <live> & \"chill\" \\ – 日本語 🎧 - Google Chrome");
		config.setShowTestPattern(false);
		config.setCaptureFps(24);
		assertTrue(config.save(file(), warnings::add));

		MirrorConfig loaded = MirrorConfig.load(file(), warnings::add);
		assertFalse(loaded.isEnabled());
		assertEquals(60, loaded.opacity());
		assertEquals(config.mirror(), loaded.mirror());
		assertEquals("Google Chrome", loaded.selectedApp());
		assertEquals(config.selectedTitle(), loaded.selectedTitle());
		assertEquals(Boolean.FALSE, loaded.showTestPattern());
		assertFalse(loaded.showTestPattern(true));
		assertEquals(24, loaded.captureFps());
		assertEquals(List.of(), warnings);
	}

	@Test
	void defaultsRoundTripWithAbsentKeysLeftOut() throws IOException {
		assertTrue(new MirrorConfig().save(file(), warnings::add));
		String json = Files.readString(file());
		assertFalse(json.contains("mirror\""), json);
		assertFalse(json.contains("selected"), json);
		assertFalse(json.contains("showTestPattern"), json);
		assertDefaults(MirrorConfig.load(file(), warnings::add));
		assertEquals(List.of(), warnings);
	}

	@Test
	void missingFileGivesDefaultsWithoutAWarning() {
		assertDefaults(MirrorConfig.load(file(), warnings::add));
		assertEquals(List.of(), warnings);
	}

	@Test
	void corruptFileGivesDefaultsAndOneWarning() throws IOException {
		assertDefaults(loadText("{ \"enabled\": false, \"opacity\": 5"));
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("not valid JSON"), warnings.get(0));
	}

	@Test
	void notAnObjectGivesDefaultsAndOneWarning() throws IOException {
		assertDefaults(loadText("[1, 2, 3]"));
		assertEquals(1, warnings.size());
		warnings.clear();
		assertDefaults(loadText(""));
		assertEquals(1, warnings.size());
	}

	@Test
	void binaryGarbageNeverThrows() throws IOException {
		Files.createDirectories(file().getParent());
		Files.write(file(), new byte[] {(byte) 0xff, (byte) 0xfe, 0, 1, 2, (byte) 0x80, '{'});
		assertDefaults(MirrorConfig.load(file(), warnings::add));
		assertEquals(1, warnings.size());
	}

	@Test
	void absurdNestingNeverThrows() throws IOException {
		assertDefaults(loadText("{\"a\":" + "[".repeat(100_000)));
		assertEquals(1, warnings.size());
	}

	@Test
	void unreadablePathGivesDefaultsAndOneWarning() throws IOException {
		Files.createDirectories(file()); // a directory where the file should be
		MirrorConfig config = MirrorConfig.load(file(), warnings::add);
		assertDefaults(config);
		assertEquals(1, warnings.size());
		assertTrue(config.fileUnusable(), "the caller must not write the defaults over it at once");
	}

	@Test
	void aFileThatIsNotAnObjectIsKeptAsABadCopyAndFlagged() throws IOException {
		String edited = "{ \"enabled\": false, \"opacity\": 55, }} hand edit";
		MirrorConfig config = loadText(edited);
		assertDefaults(config);
		assertTrue(config.fileUnusable());
		Path copy = file().resolveSibling("mirror.json.bad");
		assertEquals(edited, Files.readString(copy), "the hand edit survives the next save");
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("kept a copy as mirror.json.bad"), warnings.get(0));

		warnings.clear();
		loadText("[]");
		assertEquals("[]", Files.readString(copy), "a newer bad file replaces the copy");
	}

	@Test
	void usableFilesAreNotFlaggedOrCopied() throws IOException {
		assertFalse(MirrorConfig.load(file(), warnings::add).fileUnusable(), "missing file");
		assertFalse(loadText("{ \"opacity\": \"lots\" }").fileUnusable(), "a bad value only");
		assertFalse(loadText("{}").fileUnusable());
		assertFalse(Files.exists(file().resolveSibling("mirror.json.bad")));
		assertFalse(new MirrorConfig().fileUnusable());
	}

	@Test
	void partialFileKeepsDefaultsForMissingKeysSilently() throws IOException {
		MirrorConfig config = loadText("{ \"opacity\": 42 }");
		assertEquals(42, config.opacity());
		assertTrue(config.isEnabled());
		assertNull(config.mirror());
		assertEquals(30, config.captureFps());
		assertEquals(List.of(), warnings);
	}

	@Test
	void unknownKeysAreIgnored() throws IOException {
		MirrorConfig config = loadText("{ \"opacity\": 55, \"future\": { \"x\": [1, 2] }, \"theme\": \"dark\" }");
		assertEquals(55, config.opacity());
		assertEquals(List.of(), warnings);
	}

	@Test
	void jsonNullMeansAbsent() throws IOException {
		assertDefaults(loadText("{ \"enabled\": null, \"opacity\": null, \"mirror\": null, \"selectedApp\": null, "
				+ "\"selectedTitle\": null, \"showTestPattern\": null, \"captureFps\": null }"));
		assertEquals(List.of(), warnings);
	}

	@Test
	void outOfRangeValuesAreClampedWithOneWarning() throws IOException {
		MirrorConfig config = loadText("{ \"opacity\": 5, \"captureFps\": 1000, "
				+ "\"mirror\": { \"x\": -0.5, \"y\": 1.5, \"width\": 0.25 } }");
		assertEquals(10, config.opacity());
		assertEquals(60, config.captureFps());
		assertEquals(new RectFractions(0, 1, 0.25), config.mirror());
		assertEquals(1, warnings.size());
		String warning = warnings.get(0);
		assertTrue(warning.contains("opacity") && warning.contains("captureFps") && warning.contains("mirror.x")
				&& warning.contains("mirror.y"), warning);

		warnings.clear();
		config = loadText("{ \"opacity\": 150, \"captureFps\": 0 }");
		assertEquals(100, config.opacity());
		assertEquals(1, config.captureFps());
		assertEquals(1, warnings.size());
	}

	@Test
	void fractionalNumbersRound() throws IOException {
		MirrorConfig config = loadText("{ \"opacity\": 55.5, \"captureFps\": 29.4 }");
		assertEquals(56, config.opacity());
		assertEquals(29, config.captureFps());
		assertEquals(List.of(), warnings);
	}

	@Test
	void wrongTypesKeepTheirDefaultsWithOneWarning() throws IOException {
		MirrorConfig config = loadText("{ \"enabled\": \"no\", \"opacity\": \"50\", \"mirror\": [0, 0, 0.5], "
				+ "\"showTestPattern\": 1, \"captureFps\": true, \"selectedApp\": 7, \"selectedTitle\": \"x\" }");
		assertDefaults(config);
		assertEquals(1, warnings.size());
	}

	@Test
	void incompleteMirrorFallsBackToTheDefaultRect() throws IOException {
		assertNull(loadText("{ \"mirror\": { \"x\": 0.1, \"y\": 0.1 } }").mirror());
		assertNull(loadText("{ \"mirror\": { \"x\": 0.1, \"y\": 0.1, \"width\": \"wide\" } }").mirror());
		assertEquals(2, warnings.size());
	}

	@Test
	void selectionNeedsBothAppAndTitle() throws IOException {
		MirrorConfig config = loadText("{ \"selectedTitle\": \"Secret project - Notes\" }");
		assertNull(config.selectedApp());
		assertNull(config.selectedTitle());
		assertEquals(1, warnings.size());
		assertFalse(warnings.get(0).contains("Secret"), "titles never go into the log");
		assertThrows(IllegalArgumentException.class, () -> new MirrorConfig().setSelection("Chrome", null));
		assertThrows(IllegalArgumentException.class, () -> new MirrorConfig().setSelection(null, "x"));
	}

	@Test
	void showTestPatternAbsentLetsTheCallerDecide() throws IOException {
		MirrorConfig config = loadText("{ \"enabled\": true }");
		assertNull(config.showTestPattern());
		assertTrue(config.showTestPattern(true));
		assertFalse(config.showTestPattern(false));
		assertTrue(loadText("{ \"showTestPattern\": true }").showTestPattern(false));
	}

	@Test
	void toleratesAByteOrderMark() throws IOException {
		Files.createDirectories(file().getParent());
		Files.write(file(), ("﻿{ \"opacity\": 70 }").getBytes(StandardCharsets.UTF_8));
		assertEquals(70, MirrorConfig.load(file(), warnings::add).opacity());
		assertEquals(List.of(), warnings);
	}

	@Test
	void settersClamp() {
		MirrorConfig config = new MirrorConfig();
		config.setOpacity(0);
		assertEquals(10, config.opacity());
		config.setOpacity(101);
		assertEquals(100, config.opacity());
		config.setCaptureFps(-3);
		assertEquals(1, config.captureFps());
		config.setCaptureFps(240);
		assertEquals(60, config.captureFps());
	}

	@Test
	void saveCreatesTheDirectoryReplacesTheFileAndLeavesNoTemporaryFile() throws IOException {
		Path target = dir.resolve("a").resolve("b").resolve("mirror.json");
		MirrorConfig config = new MirrorConfig();
		config.setOpacity(20);
		assertTrue(config.save(target, warnings::add));
		config.setOpacity(80);
		assertTrue(config.save(target, warnings::add));
		assertEquals(80, MirrorConfig.load(target, warnings::add).opacity());
		try (Stream<Path> files = Files.list(target.getParent())) {
			assertEquals(List.of(target), files.toList());
		}
		assertEquals(List.of(), warnings);
	}

	@Test
	void saveFailureReturnsFalseWithAWarningAndKeepsTheOldFile() throws IOException {
		Path blocker = dir.resolve("blocked");
		Files.writeString(blocker, "a file where the config directory should be");
		assertFalse(new MirrorConfig().save(blocker.resolve("mirror.json"), warnings::add));
		assertEquals(1, warnings.size());

		// The target is a non-empty directory: the move fails, the temporary file is removed.
		warnings.clear();
		Path target = dir.resolve("taken");
		Files.createDirectories(target.resolve("inside"));
		assertFalse(new MirrorConfig().save(target, warnings::add));
		assertEquals(1, warnings.size());
		assertFalse(Files.exists(dir.resolve("taken.tmp")));
		assertTrue(Files.isDirectory(target.resolve("inside")));
	}

	@Test
	void unpairedSurrogatesInATitleDoNotBreakSaving() {
		MirrorConfig config = new MirrorConfig();
		config.setSelection("App", "broken \uD83D title");
		assertTrue(config.save(file(), warnings::add));
		MirrorConfig loaded = MirrorConfig.load(file(), warnings::add);
		assertEquals("App", loaded.selectedApp());
		assertEquals("broken ? title", loaded.selectedTitle());
		assertEquals(List.of(), warnings);
	}

	@Test
	void writtenFileIsReadableJson() throws IOException {
		MirrorConfig config = new MirrorConfig();
		config.setMirror(new RectFractions(0.25, 0.5, 0.5));
		config.setSelection("Discord", "#general | Builders Guild");
		assertTrue(config.save(file(), warnings::add));
		String json = Files.readString(file());
		assertTrue(json.contains("\"enabled\": true"), json);
		assertTrue(json.contains("\"opacity\": 100"), json);
		assertTrue(json.contains("\"x\": 0.25"), json);
		assertTrue(json.contains("\"selectedTitle\": \"#general | Builders Guild\""), json);
		assertTrue(json.contains("\"captureFps\": 30"), json);
		assertTrue(json.endsWith("}\n"), json);
	}
}
