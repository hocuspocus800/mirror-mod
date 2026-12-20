package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AppNamesTest {
	private static final String CHROME = "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe";

	@Test
	void prefersTheFileDescription() {
		assertEquals("Google Chrome", AppNames.resolve(CHROME, "Google Chrome"));
	}

	@Test
	void trimsTheDescriptionAndCutsStrayNuls() {
		assertEquals("Visual Studio Code", AppNames.resolve("C:\\x\\Code.exe", "  Visual Studio Code \t"));
		assertEquals("Notepad", AppNames.resolve("C:\\Windows\\notepad.exe", "Notepad\0\0garbage"));
	}

	@Test
	void fallsBackToTheExeNameWithoutExtension() {
		assertEquals("chrome", AppNames.resolve(CHROME, null));
		assertEquals("chrome", AppNames.resolve(CHROME, "   "));
		assertEquals("chrome", AppNames.resolve(CHROME, "\0"));
		assertEquals("SETUP", AppNames.resolve("D:\\Tools\\SETUP.EXE", null));
		assertEquals("my.tool", AppNames.resolve("C:\\a b\\my.tool.exe", null));
		assertEquals("launcher", AppNames.resolve("C:\\games\\launcher", null));
	}

	@Test
	void usesTheGenericNameWhenTheProcessCouldNotBeOpened() {
		assertEquals("Unknown app", AppNames.resolve(null, null));
		assertEquals("Unknown app", AppNames.resolve(null, "Ignored"));
		assertEquals("Unknown app", AppNames.resolve("  ", null));
		assertEquals("Unknown app", AppNames.resolve("C:\\weird\\.exe", null));
	}

	@Test
	void exeBaseNameHandlesBothSeparators() {
		assertEquals("javaw", AppNames.exeBaseName("C:\\Program Files\\Java\\bin\\javaw.exe"));
		assertEquals("javaw", AppNames.exeBaseName("C:/Program Files/Java/bin/javaw.Exe"));
		assertEquals("app", AppNames.exeBaseName("app.exe"));
	}

	@Test
	void buildsTheFileDescriptionSubBlockFromATranslationEntry() {
		// Translation entries are {WORD language, WORD code page}; read as a little-endian DWORD.
		assertEquals("\\StringFileInfo\\040904b0\\FileDescription", AppNames.fileDescriptionSubBlock(0x04B0_0409));
		assertEquals("\\StringFileInfo\\040704e4\\FileDescription", AppNames.fileDescriptionSubBlock(0x04E4_0407));
		assertEquals("\\StringFileInfo\\00000000\\FileDescription", AppNames.fileDescriptionSubBlock(0));
		assertEquals("\\StringFileInfo\\040904b0\\FileDescription",
				AppNames.fileDescriptionSubBlock(AppNames.FALLBACK_TRANSLATION));
	}

	@Test
	void versionStringReadsStayInsideTheBlock() {
		assertEquals(14, AppNames.boundedChars(14, 100, 400), "a normal value");
		assertEquals(150, AppNames.boundedChars(100_000, 100, 400), "an inflated length is cut at the block's end");
		assertEquals(0, AppNames.boundedChars(5, 400, 400), "starts at the end");
		assertEquals(0, AppNames.boundedChars(5, -8, 400), "starts before the block");
		assertEquals(0, AppNames.boundedChars(0, 100, 400));
		assertEquals(0, AppNames.boundedChars(3, 399, 400), "half a character left");
	}
}
