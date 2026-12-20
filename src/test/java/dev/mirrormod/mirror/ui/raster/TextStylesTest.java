package dev.mirrormod.mirror.ui.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Font;
import java.awt.font.TextAttribute;

import org.junit.jupiter.api.Test;

/** The {@link TextStyles} constants scale their size, line height and letter spacing, and apply their letter case. */
class TextStylesTest {
	@Test
	void scalesSizeLineHeightAndLetterSpacing() {
		assertEquals(0.66f, TextStyles.LABEL.letterSpacingPx(1f), 1e-5);
		assertEquals(0.825f, TextStyles.LABEL.letterSpacingPx(1.25f), 1e-5);
		assertEquals(-0.15f, TextStyles.TITLE.letterSpacingPx(1f), 1e-5);
		assertEquals(40f, TextStyles.TITLE.lineHeight(2f));
		Font f = TextStyles.LABEL.font(2f);
		assertEquals(22f, f.getSize2D());
		assertEquals(0.06f, (Float) f.getAttributes().get(TextAttribute.TRACKING), 1e-6);
		assertEquals("Geist SemiBold", f.getFontName());
		assertEquals(30f, TextStyles.TITLE.font(2f).getSize2D());
	}

	@Test
	void labelsAreUpperCaseOthersUnchanged() {
		assertEquals("WINDOW", TextStyles.LABEL.apply("Window"));
		assertEquals("Opacity", TextStyles.HINT.apply("Opacity"));
		// Root locale: no Turkish dotted capital I.
		assertEquals("INFO", TextStyles.LABEL.apply("info"));
	}
}
