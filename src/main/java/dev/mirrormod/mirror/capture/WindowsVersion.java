package dev.mirrormod.mirror.capture;

/**
 * Formats the Windows version for the self-test report from what {@code RtlGetVersion} and the
 * {@code HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion} registry key say. The registry's {@code ProductName} is
 * not used: it still reads "Windows 10" on Windows 11. Windows 11 is a client build of 22000 or later.
 */
public final class WindowsVersion {
	/** The first Windows 11 build. */
	public static final int WINDOWS_11_BUILD = 22000;

	private WindowsVersion() {
	}

	/**
	 * For example {@code "Windows 11 24H2 (10.0.26100.2605, Client)"} or {@code "Windows Server (10.0.26100.32230, Server)"}.
	 *
	 * @param major            {@code dwMajorVersion}
	 * @param minor            {@code dwMinorVersion}
	 * @param build            {@code dwBuildNumber}
	 * @param revision         the {@code UBR} value (update build revision), -1 if unknown
	 * @param displayVersion   {@code DisplayVersion} such as {@code "24H2"}, or {@code null}
	 * @param installationType {@code InstallationType}: {@code "Client"}, {@code "Server"}, ... or {@code null}
	 */
	public static String describe(int major, int minor, int build, int revision, String displayVersion,
			String installationType) {
		boolean server = installationType != null && installationType.startsWith("Server");
		String name;
		if (server) {
			name = "Windows Server";
		} else if (major == 10 && build >= WINDOWS_11_BUILD) {
			name = "Windows 11";
		} else if (major == 10) {
			name = "Windows 10";
		} else {
			name = "Windows";
		}
		StringBuilder text = new StringBuilder(name);
		if (!server && displayVersion != null && !displayVersion.isBlank()) {
			text.append(' ').append(displayVersion.strip());
		}
		text.append(" (").append(major).append('.').append(minor).append('.').append(build);
		if (revision >= 0) {
			text.append('.').append(revision);
		}
		if (installationType != null && !installationType.isBlank()) {
			text.append(", ").append(installationType.strip());
		}
		return text.append(')').toString();
	}
}
