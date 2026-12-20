package dev.mirrormod.mirror.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.capture.CaptureSettings;

/**
 * The saved settings, {@code config/mirror.json} (the caller passes the path). Mutable; used on the render thread.
 *
 * <pre>{@code
 * {
 *   "enabled": true,
 *   "opacity": 100,
 *   "mirror": { "x": 0.0125, "y": 0.0222, "width": 0.3333 },
 *   "selectedApp": "Google Chrome",
 *   "selectedTitle": "Lofi beats to build to - Google Chrome",
 *   "showTestPattern": true,
 *   "captureFps": 30
 * }
 * }</pre>
 *
 * <ul>
 *   <li>{@code enabled}: the header toggle; default true.</li>
 *   <li>{@code opacity}: percent, 10 to 100, default 100.</li>
 *   <li>{@code mirror}: left, top and width as fractions of the screen ({@link RectFractions}); absent means the
 *       default rectangle. All three are needed.</li>
 *   <li>{@code selectedApp}, {@code selectedTitle}: app name and raw title of the mirrored window, both or neither;
 *       absent means nothing selected. Used to re-attach on launch.</li>
 *   <li>{@code showTestPattern}: list the test pattern source; absent means the caller decides (true in a development
 *       environment, false otherwise).</li>
 *   <li>{@code captureFps}: the most frames per second captured, 1 to 60, default 30.</li>
 * </ul>
 *
 * <p>{@link #load} never throws: a missing file gives the defaults; a file that cannot be read or is not a JSON object
 * gives the defaults and one WARN, and {@link #fileUnusable()} is true so the caller does not write the defaults over
 * it at once; a file that is not a JSON object is also copied to {@code <name>.bad} first, so hand edits survive the
 * next save. A missing key keeps its default silently; a value of the wrong type keeps its default and an
 * out-of-range value is clamped, all reported together in one WARN. Unknown keys are ignored.
 * {@link #save} writes a temporary file next to the target and moves it over the target, creating the directory.
 * Window titles never appear in log messages (privacy).
 */
public final class MirrorConfig {
	public static final int DEFAULT_OPACITY = 100;
	public static final int MIN_OPACITY = 10;
	public static final int MAX_OPACITY = 100;
	public static final int DEFAULT_CAPTURE_FPS = CaptureSettings.DEFAULT_MAX_FPS;
	public static final int MIN_CAPTURE_FPS = 1;
	public static final int MAX_CAPTURE_FPS = 60;

	static final String KEY_ENABLED = "enabled";
	static final String KEY_OPACITY = "opacity";
	static final String KEY_MIRROR = "mirror";
	static final String KEY_MIRROR_X = "x";
	static final String KEY_MIRROR_Y = "y";
	static final String KEY_MIRROR_WIDTH = "width";
	static final String KEY_SELECTED_APP = "selectedApp";
	static final String KEY_SELECTED_TITLE = "selectedTitle";
	static final String KEY_SHOW_TEST_PATTERN = "showTestPattern";
	static final String KEY_CAPTURE_FPS = "captureFps";

	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private boolean enabled = true;
	private int opacity = DEFAULT_OPACITY;
	private RectFractions mirror;
	private String selectedApp;
	private String selectedTitle;
	private Boolean showTestPattern;
	private int captureFps = DEFAULT_CAPTURE_FPS;
	/** {@link #load} found a file it could not use at all; not saved. */
	private boolean fileUnusable;

	/** A config with every default. */
	public MirrorConfig() {
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	/** Percent, 10 to 100. */
	public int opacity() {
		return opacity;
	}

	/** Clamped to 10 to 100. */
	public void setOpacity(int opacity) {
		this.opacity = clamp(opacity, MIN_OPACITY, MAX_OPACITY);
	}

	/** The saved mirror position and width, or null for the default rectangle. */
	public RectFractions mirror() {
		return mirror;
	}

	/** Null means the default rectangle. */
	public void setMirror(RectFractions mirror) {
		this.mirror = mirror;
	}

	/** App name of the selected window, or null when nothing is selected. */
	public String selectedApp() {
		return selectedApp;
	}

	/** Raw title of the selected window, or null when nothing is selected. Never log it above debug level. */
	public String selectedTitle() {
		return selectedTitle;
	}

	/** Both or neither: {@code (null, null)} clears the selection. */
	public void setSelection(String app, String title) {
		if ((app == null) != (title == null)) {
			throw new IllegalArgumentException("selected app and title must both be set or both be null");
		}
		this.selectedApp = app;
		this.selectedTitle = title;
	}

	/** The stored value, or null when the file does not say. */
	public Boolean showTestPattern() {
		return showTestPattern;
	}

	/** The stored value, or {@code whenAbsent} (the caller passes "is this a development environment"). */
	public boolean showTestPattern(boolean whenAbsent) {
		return showTestPattern != null ? showTestPattern : whenAbsent;
	}

	/** Null removes the key, so the caller's default applies. */
	public void setShowTestPattern(Boolean showTestPattern) {
		this.showTestPattern = showTestPattern;
	}

	/** 1 to 60. */
	public int captureFps() {
		return captureFps;
	}

	/** Clamped to 1 to 60. */
	public void setCaptureFps(int captureFps) {
		this.captureFps = clamp(captureFps, MIN_CAPTURE_FPS, MAX_CAPTURE_FPS);
	}

	/**
	 * True when {@link #load} found the file but could not use it at all (unreadable, not valid JSON, not a JSON
	 * object), so these are the defaults: the caller should not write them over the file on its own.
	 */
	public boolean fileUnusable() {
		return fileUnusable;
	}

	/** Reads {@code file}; never throws (see the class comment). */
	public static MirrorConfig load(Path file) {
		return load(file, LOGGER::warn);
	}

	/** {@link #load(Path)} with the WARN going to {@code warn} (called at most once). */
	static MirrorConfig load(Path file, Consumer<String> warn) {
		if (!Files.exists(file)) {
			return new MirrorConfig();
		}
		String text;
		try {
			text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException e) {
			warn.accept("Could not read " + file + " (" + e.getClass().getSimpleName() + "), using the default settings");
			MirrorConfig defaults = new MirrorConfig();
			defaults.fileUnusable = true;
			return defaults;
		}
		List<String> problems = new ArrayList<>();
		MirrorConfig config;
		try {
			config = fromJson(text, problems);
		} catch (RuntimeException e) {
			// Not expected (fromJson checks every type first); the game must still start with a broken file.
			problems.add("could not be read (" + e.getClass().getSimpleName() + "), using the default settings");
			config = new MirrorConfig();
			config.fileUnusable = true;
		}
		if (config.fileUnusable) {
			problems.add(keepCopy(file));
		}
		if (!problems.isEmpty()) {
			warn.accept("Problems in " + file + ": " + String.join("; ", problems));
		}
		return config;
	}

	/** Copies an unusable file to {@code <name>.bad} (replacing an older copy); what to add to the WARN. */
	private static String keepCopy(Path file) {
		Path copy = file.resolveSibling(file.getFileName() + ".bad");
		try {
			Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
			return "kept a copy as " + copy.getFileName();
		} catch (IOException | RuntimeException e) {
			return "could not keep a copy (" + e.getClass().getSimpleName() + ")";
		}
	}

	/** Writes {@code file} atomically; on failure logs a WARN and returns false (never throws). */
	public boolean save(Path file) {
		return save(file, LOGGER::warn);
	}

	/** {@link #save(Path)} with the WARN going to {@code warn}. */
	boolean save(Path file, Consumer<String> warn) {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			Path directory = file.toAbsolutePath().getParent();
			if (directory != null) {
				Files.createDirectories(directory);
			}
			// getBytes replaces unpaired surrogates (possible in window titles) instead of failing like an encoder would.
			Files.write(temp, toJson().getBytes(StandardCharsets.UTF_8));
			try {
				Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException | RuntimeException e) {
			warn.accept("Could not save " + file + " (" + e.getClass().getSimpleName() + ")");
			try {
				Files.deleteIfExists(temp);
			} catch (IOException ignored) {
				// Nothing more to do: the target was not touched.
			}
			return false;
		}
	}

	/** The file contents, pretty-printed. Keys whose value is "absent" are left out. */
	String toJson() {
		JsonObject root = new JsonObject();
		root.addProperty(KEY_ENABLED, enabled);
		root.addProperty(KEY_OPACITY, opacity);
		if (mirror != null) {
			JsonObject rect = new JsonObject();
			rect.addProperty(KEY_MIRROR_X, mirror.x());
			rect.addProperty(KEY_MIRROR_Y, mirror.y());
			rect.addProperty(KEY_MIRROR_WIDTH, mirror.width());
			root.add(KEY_MIRROR, rect);
		}
		if (selectedApp != null) {
			root.addProperty(KEY_SELECTED_APP, selectedApp);
			root.addProperty(KEY_SELECTED_TITLE, selectedTitle);
		}
		if (showTestPattern != null) {
			root.addProperty(KEY_SHOW_TEST_PATTERN, showTestPattern);
		}
		root.addProperty(KEY_CAPTURE_FPS, captureFps);
		return GSON.toJson(root) + "\n";
	}

	/** Parses file contents; every problem found is added to {@code problems} (without values that could be titles). */
	static MirrorConfig fromJson(String text, List<String> problems) {
		MirrorConfig config = new MirrorConfig();
		if (text.startsWith("﻿")) {
			text = text.substring(1); // a byte order mark from an editor such as Notepad
		}
		JsonElement root;
		try {
			root = JsonParser.parseString(text);
		} catch (JsonParseException e) {
			// Gson's nesting limit turns absurdly deep input into a JsonParseException too.
			problems.add("not valid JSON, using the default settings");
			config.fileUnusable = true;
			return config;
		}
		if (!root.isJsonObject()) {
			problems.add("not a JSON object, using the default settings");
			config.fileUnusable = true;
			return config;
		}
		JsonObject object = root.getAsJsonObject();
		config.enabled = readBoolean(object, KEY_ENABLED, problems, true);
		config.opacity = readInt(object, KEY_OPACITY, problems, DEFAULT_OPACITY, MIN_OPACITY, MAX_OPACITY);
		config.mirror = readFractions(object, problems);
		String app = readString(object, KEY_SELECTED_APP, problems);
		String title = readString(object, KEY_SELECTED_TITLE, problems);
		if ((app == null) == (title == null)) {
			config.selectedApp = app;
			config.selectedTitle = title;
		} else {
			problems.add(KEY_SELECTED_APP + " and " + KEY_SELECTED_TITLE + " must be given together, nothing selected");
		}
		config.showTestPattern = readOptionalBoolean(object, KEY_SHOW_TEST_PATTERN, problems);
		config.captureFps = readInt(object, KEY_CAPTURE_FPS, problems, DEFAULT_CAPTURE_FPS, MIN_CAPTURE_FPS,
				MAX_CAPTURE_FPS);
		return config;
	}

	/** The member, or null when it is absent or JSON {@code null}. */
	private static JsonElement member(JsonObject object, String key) {
		JsonElement element = object.get(key);
		return element == null || element.isJsonNull() ? null : element;
	}

	private static boolean readBoolean(JsonObject object, String key, List<String> problems, boolean fallback) {
		Boolean value = readOptionalBoolean(object, key, problems);
		return value != null ? value : fallback;
	}

	private static Boolean readOptionalBoolean(JsonObject object, String key, List<String> problems) {
		JsonElement element = member(object, key);
		if (element == null) {
			return null;
		}
		if (element instanceof JsonPrimitive primitive && primitive.isBoolean()) {
			return primitive.getAsBoolean();
		}
		problems.add(key + " is not true or false, using the default");
		return null;
	}

	private static int readInt(JsonObject object, String key, List<String> problems, int fallback, int min, int max) {
		JsonElement element = member(object, key);
		if (element == null) {
			return fallback;
		}
		Double number = finiteNumber(element);
		if (number == null) {
			problems.add(key + " is not a number, using the default " + fallback);
			return fallback;
		}
		long rounded = Math.round(number);
		if (rounded < min || rounded > max) {
			int clamped = (int) Math.max(min, Math.min(max, rounded));
			problems.add(key + " " + rounded + " is outside " + min + ".." + max + ", using " + clamped);
			return clamped;
		}
		return (int) rounded;
	}

	private static String readString(JsonObject object, String key, List<String> problems) {
		JsonElement element = member(object, key);
		if (element == null) {
			return null;
		}
		if (element instanceof JsonPrimitive primitive && primitive.isString()) {
			return primitive.getAsString();
		}
		problems.add(key + " is not a string");
		return null;
	}

	private static RectFractions readFractions(JsonObject object, List<String> problems) {
		JsonElement element = member(object, KEY_MIRROR);
		if (element == null) {
			return null;
		}
		if (!element.isJsonObject()) {
			problems.add(KEY_MIRROR + " is not an object, using the default position and size");
			return null;
		}
		JsonObject rect = element.getAsJsonObject();
		Double x = fraction(rect, KEY_MIRROR_X, problems);
		Double y = fraction(rect, KEY_MIRROR_Y, problems);
		Double width = fraction(rect, KEY_MIRROR_WIDTH, problems);
		if (x == null || y == null || width == null) {
			problems.add(KEY_MIRROR + " needs numbers x, y and width, using the default position and size");
			return null;
		}
		return new RectFractions(x, y, width);
	}

	/** A member of the mirror object clamped to 0..1, or null when it is missing or not a finite number. */
	private static Double fraction(JsonObject rect, String key, List<String> problems) {
		JsonElement element = member(rect, key);
		Double number = element == null ? null : finiteNumber(element);
		if (number == null) {
			return null;
		}
		if (number < 0 || number > 1) {
			problems.add(KEY_MIRROR + "." + key + " is outside 0..1, clamped");
			return Math.max(0.0, Math.min(1.0, number));
		}
		return number;
	}

	private static Double finiteNumber(JsonElement element) {
		if (element instanceof JsonPrimitive primitive && primitive.isNumber()) {
			double value = primitive.getAsDouble();
			return Double.isFinite(value) ? value : null;
		}
		return null;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
