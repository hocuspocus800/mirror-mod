package dev.mirrormod.mirror.render;

/**
 * Marks a screen that draws the mirror itself (the settings screen, with its frame chrome). While such a screen is
 * open, {@link MirrorHudElement} skips the HUD copy so the picture is not drawn twice.
 */
public interface DrawsMirror {
}
