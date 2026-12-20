package dev.mirrormod.mirror.capture;

import java.util.Optional;

/**
 * The usual Alt+Tab rules for which top-level windows can be mirrored: visible, with a title, not a tool window, not
 * owned unless it has {@code WS_EX_APPWINDOW}, not cloaked, not the desktop shell, and not a window of the game's own
 * process.
 */
public final class WindowFilter {
	/** {@code WS_EX_TOOLWINDOW}: not in the taskbar or Alt+Tab. */
	public static final long WS_EX_TOOLWINDOW = 0x0000_0080L;
	/** {@code WS_EX_APPWINDOW}: forces a top-level window onto the taskbar, even when owned. */
	public static final long WS_EX_APPWINDOW = 0x0004_0000L;

	/** Why a window is not listed, in the order the rules are checked. */
	public enum Rejection {
		OWN_PROCESS,
		SHELL_WINDOW,
		NOT_VISIBLE,
		NO_TITLE,
		TOOL_WINDOW,
		OWNED,
		CLOAKED
	}

	private WindowFilter() {
	}

	/** The first rule {@code window} breaks, or empty when it is listed. A tool window stays out even with {@code WS_EX_APPWINDOW}. */
	public static Optional<Rejection> rejection(WindowTraits window) {
		if (window.ownProcess()) {
			return Optional.of(Rejection.OWN_PROCESS);
		}
		if (window.shellWindow()) {
			return Optional.of(Rejection.SHELL_WINDOW);
		}
		if (!window.visible()) {
			return Optional.of(Rejection.NOT_VISIBLE);
		}
		if (window.titleLength() <= 0) {
			return Optional.of(Rejection.NO_TITLE);
		}
		if ((window.exStyle() & WS_EX_TOOLWINDOW) != 0) {
			return Optional.of(Rejection.TOOL_WINDOW);
		}
		if (window.owned() && (window.exStyle() & WS_EX_APPWINDOW) == 0) {
			return Optional.of(Rejection.OWNED);
		}
		if (window.cloaked()) {
			return Optional.of(Rejection.CLOAKED);
		}
		return Optional.empty();
	}

	public static boolean isListed(WindowTraits window) {
		return rejection(window).isEmpty();
	}
}
