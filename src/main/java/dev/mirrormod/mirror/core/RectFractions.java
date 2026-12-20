package dev.mirrormod.mirror.core;

/**
 * The mirror's position and width as fractions of the screen (framebuffer) size, as saved in the config so they survive
 * a window resize. The height is not stored: it follows from the width and the source's aspect.
 *
 * @param x     left edge / screen width
 * @param y     top edge / screen height
 * @param width mirror width / screen width
 */
public record RectFractions(double x, double y, double width) {
}
