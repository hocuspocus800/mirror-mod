package dev.mirrormod.mirror.capture;

/**
 * The title shown in a list row: browsers end their titles with {@code " - " + app name} (Chrome:
 * {@code "YouTube - Google Chrome"}), which the row already shows under the title, so that suffix is dropped.
 *
 * <p>The match is exact and case-sensitive, except that zero-width characters in the title are skipped: Microsoft
 * Edge writes {@code "Microsoft​ Edge"} (a zero-width space after "Microsoft", added on purpose, see
 * textslashplain.com/2022/01/14/recognizing-edge-windows) while its file description is {@code "Microsoft Edge"}.
 * Em and en dashes are not treated as separators: Firefox uses {@code " — Mozilla Firefox"}, which does not end with its
 * file description "Firefox" anyway.
 */
public final class DisplayTitles {
	private static final String SEPARATOR = " - ";

	private DisplayTitles() {
	}

	/** {@code title} without a trailing {@code " - " + appName}; unchanged if it has none or nothing would be left. */
	public static String displayTitle(String title, String appName) {
		if (title == null || appName == null || appName.isEmpty()) {
			return title;
		}
		String suffix = SEPARATOR + appName;
		int t = title.length();
		for (int s = suffix.length() - 1; s >= 0; s--) {
			while (t > 0 && isZeroWidth(title.charAt(t - 1))) {
				t--;
			}
			if (t == 0 || title.charAt(t - 1) != suffix.charAt(s)) {
				return title;
			}
			t--;
		}
		String rest = title.substring(0, t);
		return rest.isBlank() ? title : rest;
	}

	/** Zero-width space, non-joiner, joiner, word joiner and BOM. */
	static boolean isZeroWidth(char c) {
		return c == '​' || c == '‌' || c == '‍' || c == '⁠' || c == '﻿';
	}
}
