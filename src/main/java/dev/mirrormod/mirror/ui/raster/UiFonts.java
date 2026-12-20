package dev.mirrormod.mirror.ui.raster;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.TextAttribute;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The bundled Geist fonts (SIL OFL 1.1, see {@code assets/mirror/fonts/OFL.txt}), loaded from the mod jar with
 * {@link Font#createFont(int, InputStream)}. Never falls back to an installed system font: a missing or broken
 * resource throws.
 *
 * <p>Pure Java (java.awt only, no Minecraft imports). {@code createFont} works with {@code java.awt.headless=true},
 * which the game sets. Fonts made by {@code createFont} are rasterized by the JDK's bundled FreeType on macOS and
 * Windows alike (no CoreText, no GDI), so with the same rendering hints both platforms take the same path.
 *
 * <p>Thread-safe. The first call parses the four TTFs (a one-off cost measured by {@link #loadNanos()}).
 */
public final class UiFonts {
	/** Resource folder inside the jar. */
	public static final String RESOURCE_DIR = "/assets/mirror/fonts/";

	public enum Face {
		REGULAR("Geist-Regular.ttf"),
		MEDIUM("Geist-Medium.ttf"),
		SEMIBOLD("Geist-SemiBold.ttf"),
		MONO("GeistMono-Regular.ttf");

		public final String file;

		Face(String file) {
			this.file = file;
		}
	}

	private static volatile Map<Face, Font> base;
	private static volatile long loadNanos = -1;
	private static final int MAX_DERIVED = 128;
	/**
	 * Derived fonts, the most recently used kept. Bounded: for a framebuffer smaller than 408 × 623 the UI scale is
	 * continuous, so a window being resized asks for new sizes all the time.
	 */
	private static final Map<Key, Font> DERIVED = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Key, Font> eldest) {
			return size() > MAX_DERIVED;
		}
	};

	private record Key(Face face, float sizePx, float trackingEm) {
	}

	private UiFonts() {
	}

	/** Loads all four faces if not loaded yet. Throws {@link IllegalStateException} if a font cannot be read. */
	public static void ensureLoaded() {
		if (base != null) {
			return;
		}
		synchronized (UiFonts.class) {
			if (base != null) {
				return;
			}
			long t0 = System.nanoTime();
			Map<Face, Font> fonts = new EnumMap<>(Face.class);
			for (Face face : Face.values()) {
				fonts.put(face, load(face));
			}
			loadNanos = System.nanoTime() - t0;
			base = fonts;
		}
	}

	private static Font load(Face face) {
		String path = RESOURCE_DIR + face.file;
		try (InputStream in = UiFonts.class.getResourceAsStream(path)) {
			if (in == null) {
				throw new IllegalStateException("Missing font resource " + path);
			}
			return Font.createFont(Font.TRUETYPE_FONT, in);
		} catch (IOException | FontFormatException e) {
			throw new IllegalStateException("Cannot load font " + path, e);
		}
	}

	/** Time the first {@link #ensureLoaded()} took, or -1 before that. */
	public static long loadNanos() {
		return loadNanos;
	}

	/**
	 * A face at {@code sizePx} pixels per em (Java2D font size = pixels when the transform is identity), with
	 * kerning and standard ligatures on (Figma and browsers apply both by default; Java2D does not) and
	 * optional tracking in em (Figma letter spacing in percent / 100).
	 */
	public static Font get(Face face, float sizePx, float trackingEm) {
		ensureLoaded();
		Key key = new Key(face, sizePx, trackingEm);
		synchronized (DERIVED) {
			Font f = DERIVED.get(key);
			if (f == null) {
				Map<TextAttribute, Object> attrs = new HashMap<>();
				attrs.put(TextAttribute.SIZE, sizePx);
				attrs.put(TextAttribute.KERNING, TextAttribute.KERNING_ON);
				attrs.put(TextAttribute.LIGATURES, TextAttribute.LIGATURES_ON);
				if (trackingEm != 0f) {
					attrs.put(TextAttribute.TRACKING, trackingEm);
				}
				f = base.get(face).deriveFont(attrs);
				DERIVED.put(key, f);
			}
			return f;
		}
	}

	public static Font get(Face face, float sizePx) {
		return get(face, sizePx, 0f);
	}
}
