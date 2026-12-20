package dev.mirrormod.mirror.capture;

import java.util.Locale;

/**
 * App name rules for the window list: the {@code FileDescription} from the executable's version resource, else the
 * executable's file name without {@code .exe}, else {@link #UNKNOWN_APP} when the process could not be opened.
 */
public final class AppNames {
	/** Shown when the owning process cannot be opened (for example an elevated or protected process). */
	public static final String UNKNOWN_APP = "Unknown app";

	/**
	 * The version-resource language and code page tried when an executable has no {@code \VarFileInfo\Translation}
	 * table: US English, Unicode, the most common pair.
	 */
	public static final int FALLBACK_TRANSLATION = 0x04B0_0409;

	private AppNames() {
	}

	/**
	 * @param exePath         full path of the executable ({@code QueryFullProcessImageNameW}), or {@code null} if the
	 *                        process could not be opened
	 * @param fileDescription the version resource's {@code FileDescription}, or {@code null} if there is none
	 */
	public static String resolve(String exePath, String fileDescription) {
		if (exePath == null || exePath.isBlank()) {
			return UNKNOWN_APP;
		}
		String description = clean(fileDescription);
		if (!description.isEmpty()) {
			return description;
		}
		String base = exeBaseName(exePath);
		return base.isEmpty() ? UNKNOWN_APP : base;
	}

	/** The file name of a Windows (or Unix) path without a trailing {@code .exe} in any case; "" if none. */
	public static String exeBaseName(String exePath) {
		String name = exePath.strip();
		int slash = Math.max(name.lastIndexOf('\\'), name.lastIndexOf('/'));
		name = name.substring(slash + 1);
		if (name.toLowerCase(Locale.ROOT).endsWith(".exe")) {
			name = name.substring(0, name.length() - 4);
		}
		return name.strip();
	}

	/**
	 * The {@code VerQueryValueW} sub-block for the file description in one language: {@code translation} is an entry of
	 * the {@code \VarFileInfo\Translation} array read as a little-endian DWORD (language in the low word, code page in
	 * the high word), e.g. {@code 0x04B00409} gives {@code \StringFileInfo\040904b0\FileDescription}.
	 */
	public static String fileDescriptionSubBlock(int translation) {
		int language = translation & 0xFFFF;
		int codePage = translation >>> 16;
		return String.format(Locale.ROOT, "\\StringFileInfo\\%04x%04x\\FileDescription", language, codePage);
	}

	/**
	 * How many UTF-16 characters may be read for a {@code VerQueryValueW} string: the {@code puLen} it reported, but
	 * never past the end of the version block the value points into (a malformed resource could claim more).
	 *
	 * @param reportedChars the string length {@code VerQueryValueW} reported
	 * @param offsetBytes   where the value starts, in bytes from the start of the block
	 * @param blockBytes    the block's size in bytes
	 * @return 0 when the value does not start inside the block
	 */
	public static int boundedChars(int reportedChars, long offsetBytes, long blockBytes) {
		if (reportedChars <= 0 || offsetBytes < 0 || offsetBytes >= blockBytes) {
			return 0;
		}
		return (int) Math.min(reportedChars, (blockBytes - offsetBytes) / 2);
	}

	/** Trims whitespace and stray NUL characters some version resources carry; "" for {@code null}. */
	static String clean(String value) {
		if (value == null) {
			return "";
		}
		int end = value.indexOf('\0');
		return (end >= 0 ? value.substring(0, end) : value).strip();
	}
}
