package dev.mirrormod.mirror.selftest;

import java.awt.Font;
import java.awt.font.TextLayout;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.mirrormod.mirror.ui.raster.TextShaper;
import dev.mirrormod.mirror.ui.raster.TextStyles;
import dev.mirrormod.mirror.ui.raster.UiCanvas;
import dev.mirrormod.mirror.ui.raster.UiFonts;

/**
 * Self-test step 2, UI drawing, Minecraft-free part: the bundled fonts load ({@link UiFonts}) and one line of text
 * rasterizes through the path the settings screen uses ({@link TextShaper} → {@link UiCanvas} → premultiplied RGBA
 * bytes), with sane metrics and ink inside the canvas. The game then uploads the canvas into a {@code UiTexture} on the
 * render thread ({@link SelfTest.Host#upload}).
 *
 * <p>The ink coverage is reported as a number so a Mac and a PC run can be compared: glyph rendering differs a little
 * between Java runtimes, a missing or broken font changes it a lot.
 */
public final class UiDrawCheck {
	/** The sample line: letters with ascenders and descenders, digits, and the kerning pair "Ty". */
	public static final String SAMPLE = "Mirror self-test 0123456789 Typography";
	private static final int PAD = 4;
	private static final int TEXT_ARGB = 0xFFFFFFFF;

	private UiDrawCheck() {
	}

	/**
	 * @param problem why the step fails, or {@code null}
	 * @param canvas  the rasterized line for the upload (the caller closes it); {@code null} if drawing failed
	 */
	public record Result(String summary, List<String> lines, String problem, UiCanvas canvas) {
		public Result {
			lines = List.copyOf(lines);
		}
	}

	/** Loads the fonts and draws {@link #SAMPLE} in the body medium text style at UI scale {@code scale}. Never throws. */
	public static Result run(float scale) {
		List<String> lines = new ArrayList<>();
		List<String> problems = new ArrayList<>();
		try {
			UiFonts.ensureLoaded();
			List<String> names = new ArrayList<>();
			for (UiFonts.Face face : UiFonts.Face.values()) {
				String name = UiFonts.get(face, 13f).getFontName(Locale.ROOT);
				names.add(name);
				if (!name.startsWith("Geist")) {
					problems.add(face.file + " loaded as \"" + name + "\"");
				}
			}
			lines.add(String.format(Locale.ROOT, "Fonts: %s (parsed in %.0f ms)", String.join(", ", names),
					UiFonts.loadNanos() / 1e6));
		} catch (RuntimeException | Error e) {
			return new Result("fonts did not load: " + e, List.of("Fonts: " + e), "fonts did not load: " + e, null);
		}

		UiCanvas canvas = null;
		try {
			Font font = TextStyles.BODY_MEDIUM.font(scale);
			TextLayout layout = new TextShaper().layout(SAMPLE, font);
			float lineHeight = TextStyles.BODY_MEDIUM.lineHeight(scale);
			int width = (int) Math.ceil(layout.getAdvance()) + 2 * PAD;
			int height = (int) Math.ceil(lineHeight) + 2 * PAD;
			canvas = new UiCanvas(width, height);
			float baseline = canvas.baselineInLineBox(font, PAD, lineHeight);
			canvas.drawText(layout, PAD, baseline, TEXT_ARGB);

			Ink ink = Ink.of(canvas);
			float size = font.getSize2D();
			lines.add(String.format(Locale.ROOT, "Raster: \"%s\" in %s at UI scale %s: %.1f px font, advance %.1f px,"
							+ " ascent %.1f, descent %.1f; %d ink pixels (coverage %.1f), ink box x %d-%d y %d-%d in a %d × %d"
							+ " canvas", SAMPLE, TextStyles.BODY_MEDIUM.figmaName(), scale, size, layout.getAdvance(),
					layout.getAscent(), layout.getDescent(), ink.pixels, ink.coverage, ink.left, ink.right, ink.top,
					ink.bottom, width, height));
			if (layout.getAdvance() < 0.3f * size * SAMPLE.length() || layout.getAdvance() > size * SAMPLE.length()) {
				problems.add("implausible advance " + layout.getAdvance());
			}
			if (layout.getAscent() < 0.5f * size || layout.getAscent() > 1.2f * size) {
				problems.add("implausible ascent " + layout.getAscent());
			}
			if (ink.pixels < 0.05 * layout.getAdvance() * size) {
				problems.add("almost no ink (" + ink.pixels + " pixels)");
			} else if (ink.left < 1 || ink.top < 1 || ink.right > width - 2 || ink.bottom > height - 2) {
				problems.add("ink reaches the canvas edge (clipped glyphs)");
			}
			String bytes = checkRgbaBytes(canvas);
			lines.add("RGBA bytes for the texture: " + (bytes == null ? "premultiplied R, G, B, A as expected" : bytes));
			if (bytes != null) {
				problems.add(bytes);
			}
			String problem = problems.isEmpty() ? null : String.join("; ", problems);
			String summary = problem != null ? problem
					: String.format(Locale.ROOT, "Geist fonts loaded, a line rasterized (%d ink pixels, %d × %d)", ink.pixels,
					width, height);
			return new Result(summary, lines, problem, canvas);
		} catch (RuntimeException | Error e) {
			if (canvas != null) {
				canvas.close();
			}
			lines.add("Raster: " + e);
			return new Result("drawing failed: " + e, lines, "drawing failed: " + e, null);
		}
	}

	/** White text on a clear canvas is premultiplied white: R = G = B = A in every pixel of the RGBA bytes. */
	private static String checkRgbaBytes(UiCanvas canvas) {
		int n = canvas.width() * canvas.height();
		ByteBuffer bytes = ByteBuffer.allocateDirect(n * 4);
		canvas.writeRgba(bytes);
		int[] pixels = canvas.pixels();
		for (int i = 0; i < n; i++) {
			int a = pixels[i] >>> 24;
			int r = bytes.get(i * 4) & 0xFF;
			int g = bytes.get(i * 4 + 1) & 0xFF;
			int b = bytes.get(i * 4 + 2) & 0xFF;
			int ba = bytes.get(i * 4 + 3) & 0xFF;
			if (ba != a || r != a || g != a || b != a) {
				return String.format(Locale.ROOT, "pixel %d is R %d G %d B %d A %d, expected all %d", i, r, g, b, ba, a);
			}
		}
		return null;
	}

	/** Pixels with any coverage, their summed coverage and their bounding box. */
	private record Ink(int pixels, double coverage, int left, int top, int right, int bottom) {
		static Ink of(UiCanvas canvas) {
			int w = canvas.width();
			int h = canvas.height();
			int[] px = canvas.pixels();
			int count = 0;
			long alpha = 0;
			int left = w;
			int top = h;
			int right = -1;
			int bottom = -1;
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int a = px[y * w + x] >>> 24;
					if (a > 0) {
						count++;
						alpha += a;
						left = Math.min(left, x);
						top = Math.min(top, y);
						right = Math.max(right, x);
						bottom = Math.max(bottom, y);
					}
				}
			}
			return new Ink(count, alpha / 255.0, left, top, right, bottom);
		}
	}
}
