package dev.mirrormod.mirror.capture.win32;

import com.sun.jna.Memory;
import com.sun.jna.WString;

import dev.mirrormod.mirror.capture.WindowsVersion;

/**
 * The OS version for the self-test report: {@code RtlGetVersion} (the real version, which {@code GetVersionEx} hides
 * from processes without a compatibility manifest) plus three values of the
 * {@code HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion} key, read with {@code RegGetValueW}. Read-only.
 */
final class Win32Environment {
	private static final String CURRENT_VERSION = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion";
	private static final int MAX_VALUE_BYTES = 512;

	private Win32Environment() {
	}

	/** See {@link dev.mirrormod.mirror.capture.PlatformDiagnostics#osVersion()}; null if {@code RtlGetVersion} fails. */
	static String osVersion(Win32Api api) {
		try (Memory info = new Memory(Win32Api.OSVERSIONINFOW_SIZE)) {
			info.clear();
			info.setInt(0, Win32Api.OSVERSIONINFOW_SIZE); // dwOSVersionInfoSize
			if (api.ntdll.RtlGetVersion(info) != Win32Api.STATUS_SUCCESS) {
				return null;
			}
			int major = info.getInt(4);
			int minor = info.getInt(8);
			int build = info.getInt(12);
			return WindowsVersion.describe(major, minor, build, registryDword(api, "UBR"),
					registryString(api, "DisplayVersion"), registryString(api, "InstallationType"));
		}
	}

	private static int registryDword(Win32Api api, String value) {
		try (Memory data = new Memory(4)) {
			int[] size = {4};
			int status = api.advapi32.RegGetValueW(Win32Api.HKEY_LOCAL_MACHINE, new WString(CURRENT_VERSION),
					new WString(value), Win32Api.RRF_RT_REG_DWORD, null, data, size);
			return status == Win32Api.ERROR_SUCCESS ? data.getInt(0) : -1;
		}
	}

	private static String registryString(Win32Api api, String value) {
		try (Memory data = new Memory(MAX_VALUE_BYTES)) {
			data.clear();
			int[] size = {MAX_VALUE_BYTES - 2}; // leave room for a terminating NUL in any case
			int status = api.advapi32.RegGetValueW(Win32Api.HKEY_LOCAL_MACHINE, new WString(CURRENT_VERSION),
					new WString(value), Win32Api.RRF_RT_REG_SZ, null, data, size);
			return status == Win32Api.ERROR_SUCCESS ? data.getWideString(0) : null;
		}
	}
}
