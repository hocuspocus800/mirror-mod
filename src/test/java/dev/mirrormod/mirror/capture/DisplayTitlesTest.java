package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DisplayTitlesTest {
	@Test
	void dropsTheBrowserSuffix() {
		assertEquals("YouTube", DisplayTitles.displayTitle("YouTube - Google Chrome", "Google Chrome"));
		assertEquals("Docs - Guide", DisplayTitles.displayTitle("Docs - Guide - Google Chrome", "Google Chrome"));
	}

	@Test
	void skipsTheZeroWidthSpaceEdgePutsInItsName() {
		assertEquals("New tab - Personal",
				DisplayTitles.displayTitle("New tab - Personal - Microsoft​ Edge", "Microsoft Edge"));
	}

	@Test
	void isCaseSensitiveAndExact() {
		assertEquals("YouTube - google chrome", DisplayTitles.displayTitle("YouTube - google chrome", "Google Chrome"));
		assertEquals("YouTube -Google Chrome", DisplayTitles.displayTitle("YouTube -Google Chrome", "Google Chrome"));
		assertEquals("YouTube | Google Chrome", DisplayTitles.displayTitle("YouTube | Google Chrome", "Google Chrome"));
	}

	@Test
	void leavesOtherDashesAlone() {
		assertEquals("Page — Mozilla Firefox", DisplayTitles.displayTitle("Page — Mozilla Firefox", "Firefox"));
		assertEquals("Page – App", DisplayTitles.displayTitle("Page – App", "App"));
	}

	@Test
	void keepsTitlesWithoutTheSuffix() {
		assertEquals("Untitled - Notepad", DisplayTitles.displayTitle("Untitled - Notepad", "Notepad++"));
		assertEquals("Calculator", DisplayTitles.displayTitle("Calculator", "Calculator"));
	}

	@Test
	void keepsTheTitleWhenNothingWouldBeLeft() {
		assertEquals(" - Google Chrome", DisplayTitles.displayTitle(" - Google Chrome", "Google Chrome"));
		assertEquals("   - Google Chrome", DisplayTitles.displayTitle("   - Google Chrome", "Google Chrome"));
	}

	@Test
	void handlesMissingValues() {
		assertEquals("Title", DisplayTitles.displayTitle("Title", null));
		assertEquals("Title", DisplayTitles.displayTitle("Title", ""));
		assertEquals(null, DisplayTitles.displayTitle(null, "App"));
		assertEquals("", DisplayTitles.displayTitle("", "App"));
	}
}
