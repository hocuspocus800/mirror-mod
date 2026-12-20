package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.font.TextLayout;
import java.util.List;

import org.junit.jupiter.api.Test;

class TextShaperTest {
	private final TextShaper shaper = new TextShaper();
	private final Font medium13 = TextStyles.BODY_MEDIUM.font(1f);

	@Test
	void layoutsAreCached() {
		TextLayout a = shaper.layout("Daily Mix 2", medium13);
		assertSame(a, shaper.layout("Daily Mix 2", medium13));
		assertNotSame(a, shaper.layout("Daily Mix 2", TextStyles.BODY_MEDIUM.font(2f)));
		assertThrows(IllegalArgumentException.class, () -> shaper.layout("", medium13));
		assertEquals(0f, shaper.width("", medium13));
	}

	@Test
	void ellipsizeKeepsFittingTextAndCutsLongText() {
		assertEquals("Lofi beats to build to", shaper.ellipsize("Lofi beats to build to", medium13, 251));
		String longTitle = "A very long window title that cannot possibly fit into the list row";
		String cut = shaper.ellipsize(longTitle, medium13, 217);
		assertTrue(cut.endsWith(TextShaper.ELLIPSIS), cut);
		assertTrue(shaper.width(cut, medium13) <= 217, cut);
		String prefix = cut.substring(0, cut.length() - 1);
		assertTrue(longTitle.startsWith(prefix), cut);
		// The longest such prefix: one more character would not fit.
		String next = longTitle.substring(0, prefix.length() + 1).stripTrailing() + TextShaper.ELLIPSIS;
		assertTrue(shaper.width(next, medium13) > 217 || longTitle.charAt(prefix.length()) == ' ', next);
		assertTrue(!prefix.endsWith(" "), "no space before the ellipsis");
		assertEquals(TextShaper.ELLIPSIS, shaper.ellipsize(longTitle, medium13, 3));
	}

	@Test
	void ellipsizeNeverSplitsASurrogatePair() {
		String title = "Party 🎉🎉🎉🎉🎉🎉🎉 time";
		for (int max = 20; max < 140; max += 3) {
			String cut = shaper.ellipsize(title, medium13, max);
			for (int i = 0; i < cut.length(); i++) {
				char ch = cut.charAt(i);
				if (Character.isHighSurrogate(ch)) {
					assertTrue(i + 1 < cut.length() && Character.isLowSurrogate(cut.charAt(i + 1)), cut);
				}
			}
		}
	}

	@Test
	void wrapsLikeTheNoWindowsMessage() {
		Font hint = TextStyles.HINT.font(1f);
		assertEquals(List.of("Open the app you want to mirror, then press", "refresh."),
				shaper.wrap("Open the app you want to mirror, then press refresh.", hint, 260));
		assertEquals(List.of("Window capture works on Windows only."),
				shaper.wrap("Window capture works on Windows only.", hint, 260));
		List<String> broken = shaper.wrap("Supercalifragilisticexpialidocious", hint, 60);
		assertTrue(broken.size() > 1, broken.toString());
		for (String line : broken) {
			assertTrue(shaper.width(line, hint) <= 60, line);
		}
		assertEquals("Supercalifragilisticexpialidocious", String.join("", broken));
	}

	@Test
	void charactersGeistLacksStillDraw() {
		Font f = TextStyles.BODY_MEDIUM.font(1f);
		String cjk = "日本語";
		assertTrue(f.canDisplayUpTo(cjk) == 0, "Geist has no CJK");
		try (UiCanvas c = new UiCanvas(80, 20)) {
			TextLayout l = shaper.layout("Doc " + cjk, f);
			c.drawText(l, 0, 15, 0xFFFFFFFF);
			int inkRight = 0;
			for (int y = 0; y < 20; y++) {
				for (int x = 0; x < 80; x++) {
					if ((c.pixels()[y * 80 + x] >>> 24) > 128) {
						inkRight = Math.max(inkRight, x);
					}
				}
			}
			assertTrue(l.getAdvance() > shaper.width("Doc ", f) + 20, "fallback glyphs have width");
			assertTrue(inkRight > shaper.width("Doc ", f) + 10, "fallback glyphs have ink: " + inkRight);
		}
	}
}
