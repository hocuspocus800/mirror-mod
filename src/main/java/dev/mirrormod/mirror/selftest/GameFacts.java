package dev.mirrormod.mirror.selftest;

/**
 * What only the running game can tell the self-test, read on the render thread by {@link SelfTestRunner}. Minecraft-free
 * so {@link EnvironmentProbe} can be tested and run without the game.
 *
 * @param versions          for example {@code "Mirror 0.1.0, Minecraft 26.2, Fabric Loader 0.20.1, Fabric API 0.161.2+26.2"}
 * @param backend           the graphics backend ({@code DeviceInfo.backendName()}: "OpenGL" or "Vulkan")
 * @param renderer          the GPU device, vendor and driver as the backend reports them
 * @param framebufferWidth  the game's framebuffer in physical pixels
 * @param framebufferHeight see {@code framebufferWidth}
 * @param guiScale          Minecraft's GUI scale in use (the Mirror UI ignores it)
 * @param contentScaleX     GLFW's content scale of the game window (1.5 on a 150 % display)
 * @param contentScaleY     see {@code contentScaleX}
 * @param nativeWindow      the game window's native handle (an {@code HWND} on Windows), 0 if unknown
 */
public record GameFacts(
		String versions,
		String backend,
		String renderer,
		int framebufferWidth,
		int framebufferHeight,
		int guiScale,
		float contentScaleX,
		float contentScaleY,
		long nativeWindow) {
}
