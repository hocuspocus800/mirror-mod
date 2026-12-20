package dev.mirrormod.mirror.capture;

/**
 * Extra facts a native source can report for the self-test and the Windows CI job. The Windows source implements it;
 * check with {@code source instanceof PlatformDiagnostics}. No method throws; unknown values are -1 or {@code null}.
 */
public interface PlatformDiagnostics {
	/** GDI objects this process holds right now ({@code GetGuiResources(GR_GDIOBJECTS)}), or -1 if unknown. */
	int gdiObjectCount();

	/** The DPI Windows reports for the window ({@code GetDpiForWindow}; 96 = 100 %), or -1 if unknown. */
	int dpiForWindow(WindowInfo window);

	/** {@link #dpiForWindow} for a raw window handle, such as the game's own window; -1 if unknown. */
	int dpiForWindowHandle(long hwnd);

	/** The system DPI ({@code GetDpiForSystem}: the primary monitor's at sign-in), or -1 if unknown. */
	int systemDpi();

	/**
	 * The OS version as the OS itself reports it, not as the compatibility layer shows it to this process, for example
	 * {@code "Windows 11 24H2 (10.0.26100.2605, Client)"} ({@link WindowsVersion}); {@code null} if unknown.
	 */
	String osVersion();
}
