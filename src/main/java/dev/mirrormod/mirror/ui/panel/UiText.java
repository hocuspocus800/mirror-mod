package dev.mirrormod.mirror.ui.panel;

/**
 * UI string lookup for the painters, so they stay free of Minecraft imports. The keys and values live in
 * {@code assets/mirror/lang/en_us.json}.
 *
 * <p>In the game this is {@code I18n::get}; unit tests read the same JSON file. Implementations follow
 * {@code I18n.get}: the value is formatted with {@code String.format(Locale.ROOT, value, args)}, and a missing key
 * gives the key itself.
 */
@FunctionalInterface
public interface UiText {
	String get(String key, Object... args);

	/**
	 * Every key in {@code en_us.json}: the painters use the panel, list, frame and badge keys;
	 * {@link PanelModelMapper} formats the status line and the test pattern's row from the others. {@code UiTextTest}
	 * checks that this list and the JSON file match.
	 */
	final class Keys {
		private Keys() {
		}

		public static final String PANEL_TITLE = "mirror.panel.title";
		public static final String PANEL_WINDOW = "mirror.panel.window";
		public static final String PANEL_OPACITY = "mirror.panel.opacity";
		public static final String PANEL_SIZE = "mirror.panel.size";
		/** One argument: the opacity in percent. */
		public static final String PANEL_OPACITY_VALUE = "mirror.panel.opacity.value";
		/** Two arguments: width and height in pixels. */
		public static final String PANEL_SIZE_VALUE = "mirror.panel.size.value";
		public static final String PANEL_RESET = "mirror.panel.reset";
		public static final String PANEL_HINT = "mirror.panel.hint";
		public static final String PANEL_KEY_ESC = "mirror.panel.key.esc";
		public static final String PANEL_CLOSE_HINT = "mirror.panel.close_hint";

		public static final String STATUS_LIVE = "mirror.status.live";
		/** Three arguments: source width, source height, whole frames per second. */
		public static final String STATUS_LIVE_DETAIL = "mirror.status.live.detail";
		/** Two arguments: source width and height (before the first rate measurement). */
		public static final String STATUS_LIVE_DETAIL_NO_RATE = "mirror.status.live.detail_no_rate";
		public static final String STATUS_PAUSED = "mirror.status.paused";
		public static final String STATUS_PAUSED_MINIMIZED = "mirror.status.paused.minimized";
		public static final String STATUS_PAUSED_CAPTURE_FAILED = "mirror.status.paused.capture_failed";
		public static final String STATUS_STOPPED = "mirror.status.stopped";
		public static final String STATUS_IDLE = "mirror.status.idle";
		public static final String STATUS_UNAVAILABLE = "mirror.status.unavailable";

		public static final String LIST_EMPTY_TITLE = "mirror.list.empty.title";
		public static final String LIST_EMPTY_BODY = "mirror.list.empty.body";
		public static final String LIST_UNAVAILABLE_TITLE = "mirror.list.unavailable.title";
		public static final String LIST_UNAVAILABLE_BODY = "mirror.list.unavailable.body";

		public static final String FRAME_NO_SELECTION_TITLE = "mirror.frame.no_selection.title";
		public static final String FRAME_NO_SELECTION_BODY = "mirror.frame.no_selection.body";
		public static final String FRAME_CLOSED_TITLE = "mirror.frame.closed.title";
		public static final String FRAME_CLOSED_BODY = "mirror.frame.closed.body";

		/** Two arguments: width and height in pixels. */
		public static final String BADGE_SIZE = "mirror.badge.size";

		public static final String TEST_PATTERN_TITLE = "mirror.test_pattern.title";
		public static final String TEST_PATTERN_APP = "mirror.test_pattern.app";
	}
}
