package dev.mirrormod.mirror.capture;

/**
 * The properties of one top-level window that decide whether it is listed (see {@link WindowFilter}).
 *
 * <p>The Windows lister reads them in the order {@link WindowFilter} checks them and stops early: for a window of our
 * own process it reads nothing else (asking our own windows for their title would send them a message), and for an
 * invisible window it skips the title and DWM calls. Fields it did not read keep their default ({@code false} / 0);
 * the filter's verdict does not depend on them.
 *
 * @param ownProcess  the window belongs to the process doing the listing (the game)
 * @param shellWindow the window is the desktop shell's window ({@code GetShellWindow})
 * @param visible     {@code IsWindowVisible}
 * @param titleLength length of the title in UTF-16 units ({@code GetWindowTextW})
 * @param exStyle     extended window styles ({@code GetWindowLongPtrW(GWL_EXSTYLE)})
 * @param owned       the window has an owner ({@code GetWindow(GW_OWNER) != NULL})
 * @param cloaked     DWM reports the window cloaked ({@code DWMWA_CLOAKED != 0}), e.g. on another virtual desktop or a
 *                    suspended UWP app
 */
public record WindowTraits(
		boolean ownProcess,
		boolean shellWindow,
		boolean visible,
		int titleLength,
		long exStyle,
		boolean owned,
		boolean cloaked) {

	/** A window of our own process; nothing else was read. */
	public static WindowTraits ofOwnProcess() {
		return new WindowTraits(true, false, false, 0, 0, false, false);
	}
}
