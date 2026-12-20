package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class UiTextTest {
	private final LangFileText text = LangFileText.load();

	@Test
	void keysClassListsExactlyTheLanguageFile() throws Exception {
		Set<String> keys = new HashSet<>();
		for (Field f : UiText.Keys.class.getFields()) {
			keys.add((String) f.get(null));
		}
		assertEquals(text.values().keySet(), keys);
	}

	@Test
	void formatsLikeI18n() {
		assertEquals("100%", text.get(UiText.Keys.PANEL_OPACITY_VALUE, 100));
		assertEquals("640 × 360", text.get(UiText.Keys.PANEL_SIZE_VALUE, 640, 360));
		assertEquals("1920 × 1080 · 30 fps", text.get(UiText.Keys.STATUS_LIVE_DETAIL, 1920, 1080, 30));
		assertEquals("1920 × 1080", text.get(UiText.Keys.STATUS_LIVE_DETAIL_NO_RATE, 1920, 1080));
		assertEquals("936 × 527", text.get(UiText.Keys.BADGE_SIZE, 936, 527));
		assertEquals("mirror.no.such.key", text.get("mirror.no.such.key"));
		assertTrue(text.get(UiText.Keys.PANEL_SIZE_VALUE).startsWith("Format error: "));
		// Characters: U+00D7 and U+00B7, each with a space on both sides.
		assertEquals(" × ", text.get(UiText.Keys.BADGE_SIZE, "", ""));
		assertTrue(text.get(UiText.Keys.STATUS_LIVE_DETAIL, 1, 2, 3).contains(" · "));
	}
}
