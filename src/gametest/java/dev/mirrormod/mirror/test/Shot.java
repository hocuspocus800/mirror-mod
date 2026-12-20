package dev.mirrormod.mirror.test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;

/**
 * A game screenshot as {@code 0xAARRGGBB} pixels, row-major from the top-left (alpha is always 255: the game forces
 * it), plus the colour arithmetic the checks use. Screenshots land in the game directory's {@code screenshots/}
 * ({@code build/run/clientGameTest/screenshots/}, wiped on every run).
 */
record Shot(String name, Path path, int width, int height, int[] argb) {
	/** Takes a screenshot named {@code name} (no counter prefix) and reads it back. */
	static Shot take(ClientGameTestContext context, String name) {
		Path path = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
		try {
			BufferedImage image = ImageIO.read(path.toFile());
			int w = image.getWidth();
			int h = image.getHeight();
			return new Shot(name, path, w, h, image.getRGB(0, 0, w, h, null, 0, w));
		} catch (IOException e) {
			throw new AssertionError("Cannot read " + path, e);
		}
	}

	int rgb(int x, int y) {
		return argb[y * width + x] & 0xFFFFFF;
	}

	/** {@code top * a + bottom * (1 - a)} per channel, rounded. */
	static int mix(int top, int bottom, double a) {
		int rgb = 0;
		for (int shift = 16; shift >= 0; shift -= 8) {
			double v = ((top >> shift) & 0xFF) * a + ((bottom >> shift) & 0xFF) * (1 - a);
			rgb |= (int) Math.round(v) << shift;
		}
		return rgb;
	}

	/** A premultiplied {@code 0xAARRGGBB} pixel drawn over an opaque {@code 0xRRGGBB} one (ONE, ONE_MINUS_SRC_ALPHA). */
	static int overPremultiplied(int premultiplied, int bottom) {
		double keep = 1 - (premultiplied >>> 24) / 255.0;
		int rgb = 0;
		for (int shift = 16; shift >= 0; shift -= 8) {
			double v = ((premultiplied >> shift) & 0xFF) + ((bottom >> shift) & 0xFF) * keep;
			rgb |= (int) Math.min(255, Math.round(v)) << shift;
		}
		return rgb;
	}

	static int maxChannelDiff(int x, int y) {
		int max = 0;
		for (int shift = 16; shift >= 0; shift -= 8) {
			max = Math.max(max, Math.abs(((x >> shift) & 0xFF) - ((y >> shift) & 0xFF)));
		}
		return max;
	}
}
