package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.WindowFilter.Rejection;

class WindowFilterTest {
	/** A normal app window: visible, titled, unowned, no special styles. */
	private static WindowTraits normal() {
		return new WindowTraits(false, false, true, 12, 0x0000_0100L /* WS_EX_WINDOWEDGE */, false, false);
	}

	private static Optional<Rejection> rejection(WindowTraits t) {
		return WindowFilter.rejection(t);
	}

	@Test
	void listsANormalWindow() {
		assertTrue(WindowFilter.isListed(normal()));
	}

	@Test
	void rejectsOwnProcessWindows() {
		assertEquals(Optional.of(Rejection.OWN_PROCESS), rejection(WindowTraits.ofOwnProcess()));
	}

	@Test
	void rejectsTheShellWindow() {
		WindowTraits shell = new WindowTraits(false, true, true, 12, 0, false, false);
		assertEquals(Optional.of(Rejection.SHELL_WINDOW), rejection(shell));
	}

	@Test
	void rejectsInvisibleWindows() {
		WindowTraits hidden = new WindowTraits(false, false, false, 12, 0, false, false);
		assertEquals(Optional.of(Rejection.NOT_VISIBLE), rejection(hidden));
	}

	@Test
	void rejectsUntitledWindows() {
		WindowTraits untitled = new WindowTraits(false, false, true, 0, 0, false, false);
		assertEquals(Optional.of(Rejection.NO_TITLE), rejection(untitled));
	}

	@Test
	void rejectsToolWindowsEvenWithAppWindowStyle() {
		long tool = WindowFilter.WS_EX_TOOLWINDOW;
		assertEquals(Optional.of(Rejection.TOOL_WINDOW), rejection(new WindowTraits(false, false, true, 5, tool, false, false)));
		assertEquals(Optional.of(Rejection.TOOL_WINDOW),
				rejection(new WindowTraits(false, false, true, 5, tool | WindowFilter.WS_EX_APPWINDOW, false, false)));
	}

	@Test
	void rejectsOwnedWindowsUnlessTheyAreAppWindows() {
		assertEquals(Optional.of(Rejection.OWNED), rejection(new WindowTraits(false, false, true, 5, 0, true, false)));
		assertTrue(WindowFilter.isListed(new WindowTraits(false, false, true, 5, WindowFilter.WS_EX_APPWINDOW, true, false)));
	}

	@Test
	void rejectsCloakedWindows() {
		assertEquals(Optional.of(Rejection.CLOAKED), rejection(new WindowTraits(false, false, true, 5, 0, false, true)));
		assertFalse(WindowFilter.isListed(new WindowTraits(false, false, true, 5, WindowFilter.WS_EX_APPWINDOW, true, true)));
	}

	@Test
	void ownProcessWinsOverEverythingElse() {
		WindowTraits ownButNormalLooking = new WindowTraits(true, false, true, 12, 0, false, false);
		assertEquals(Optional.of(Rejection.OWN_PROCESS), rejection(ownButNormalLooking));
	}

	@Test
	void styleConstantsMatchWinuser() {
		assertEquals(0x80L, WindowFilter.WS_EX_TOOLWINDOW);
		assertEquals(0x40000L, WindowFilter.WS_EX_APPWINDOW);
	}
}
