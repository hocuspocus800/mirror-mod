package dev.mirrormod.mirror.ui.raster;

import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Text measurement and shaping for the UI rasters, with a small cache of {@link TextLayout}s (shaping is most of a
 * panel repaint's cost, and the panel shows the same strings frame after frame).
 *
 * <p>Characters the bundled Geist faces cannot show (CJK or emoji in a window title, say) are drawn with the
 * runtime's logical {@link Font#DIALOG} font at the same size, so a title stays readable instead of showing empty
 * boxes. That fallback is the only place a platform font can appear; the fixed UI strings are all Geist.
 *
 * <p>Uses the same font render context as {@link UiCanvas} (grayscale anti-aliasing, fractional metrics, identity
 * transform). Not thread-safe: one per painter.
 */
public final class TextShaper {
	/** U+2026, what CSS {@code text-overflow: ellipsis} appends. */
	public static final String ELLIPSIS = "…";

	private static final int CACHE_SIZE = 512;

	private final FontRenderContext frc = new FontRenderContext(null, RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
			RenderingHints.VALUE_FRACTIONALMETRICS_ON);
	private final Map<Key, TextLayout> cache = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Key, TextLayout> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	private record Key(String text, Font font) {
	}

	public FontRenderContext fontRenderContext() {
		return frc;
	}

	/** The shaped line (kerning, ligatures, tracking from the font), cached. {@code text} must not be empty. */
	public TextLayout layout(String text, Font font) {
		if (text.isEmpty()) {
			throw new IllegalArgumentException("Cannot lay out empty text");
		}
		return cache.computeIfAbsent(new Key(text, font), k -> shape(k.text(), k.font()));
	}

	private TextLayout shape(String text, Font font) {
		if (font.canDisplayUpTo(text) == -1) {
			return new TextLayout(text, font, frc);
		}
		AttributedString as = new AttributedString(text, font.getAttributes());
		Font fallback = new Font(Font.DIALOG, Font.PLAIN, 1).deriveFont(font.getSize2D());
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			int next = i + Character.charCount(cp);
			if (!font.canDisplay(cp) && !Character.isWhitespace(cp)) {
				as.addAttribute(TextAttribute.FONT, fallback, i, next);
			} else {
				as.addAttribute(TextAttribute.FONT, font, i, next);
			}
			i = next;
		}
		return new TextLayout(as.getIterator(), frc);
	}

	/** Advance width in pixels; 0 for empty text. */
	public float width(String text, Font font) {
		return text.isEmpty() ? 0f : layout(text, font).getAdvance();
	}

	/**
	 * The text as CSS {@code white-space: nowrap; overflow: hidden; text-overflow: ellipsis} shows it in a box
	 * {@code maxWidth} wide: unchanged if it fits, else the longest prefix (cut between grapheme clusters, trailing
	 * spaces dropped) that fits together with an ellipsis. If not even the ellipsis fits, the ellipsis alone.
	 */
	public String ellipsize(String text, Font font, float maxWidth) {
		if (width(text, font) <= maxWidth) {
			return text;
		}
		int[] cuts = graphemeBoundaries(text);
		int lo = 0, hi = cuts.length - 1; // the longest fitting prefix ends at cuts[lo]
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (width(prefix(text, cuts[mid]) + ELLIPSIS, font) <= maxWidth) {
				lo = mid;
			} else {
				hi = mid - 1;
			}
		}
		return prefix(text, cuts[lo]) + ELLIPSIS;
	}

	private static String prefix(String text, int end) {
		return text.substring(0, end).stripTrailing();
	}

	/** Offsets 0, every grapheme boundary, then {@code text.length()} excluded (it is the untruncated text). */
	private static int[] graphemeBoundaries(String text) {
		BreakIterator it = BreakIterator.getCharacterInstance();
		it.setText(text);
		List<Integer> out = new ArrayList<>();
		for (int b = it.first(); b != BreakIterator.DONE && b < text.length(); b = it.next()) {
			out.add(b);
		}
		return out.stream().mapToInt(Integer::intValue).toArray();
	}

	/**
	 * Greedy word wrap into lines no wider than {@code maxWidth} (CSS normal wrapping at spaces, with
	 * {@code word-break: break-word}: a word longer than a line is split between grapheme clusters).
	 */
	public List<String> wrap(String text, Font font, float maxWidth) {
		List<String> lines = new ArrayList<>();
		String line = "";
		for (String word : text.trim().split("\\s+")) {
			if (word.isEmpty()) {
				continue;
			}
			String candidate = line.isEmpty() ? word : line + " " + word;
			if (width(candidate, font) <= maxWidth) {
				line = candidate;
				continue;
			}
			if (!line.isEmpty()) {
				lines.add(line);
			}
			line = word;
			while (width(line, font) > maxWidth && line.codePointCount(0, line.length()) > 1) {
				int cut = longestFittingPrefix(line, font, maxWidth);
				lines.add(line.substring(0, cut));
				line = line.substring(cut);
			}
		}
		if (!line.isEmpty()) {
			lines.add(line);
		}
		return lines;
	}

	/** End of the longest prefix (at a grapheme boundary, at least one cluster) no wider than {@code maxWidth}. */
	private int longestFittingPrefix(String word, Font font, float maxWidth) {
		BreakIterator it = BreakIterator.getCharacterInstance();
		it.setText(word);
		int best = it.next();
		for (int b = it.next(); b != BreakIterator.DONE; b = it.next()) {
			if (width(word.substring(0, b), font) > maxWidth) {
				break;
			}
			best = b;
		}
		return best;
	}
}
