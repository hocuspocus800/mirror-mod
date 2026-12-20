package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WindowsVersionTest {
	@Test
	void windows11IsAClientBuildFrom22000() {
		assertEquals("Windows 11 24H2 (10.0.26100.2605, Client)",
				WindowsVersion.describe(10, 0, 26100, 2605, "24H2", "Client"));
		assertEquals("Windows 11 21H2 (10.0.22000.194, Client)",
				WindowsVersion.describe(10, 0, 22000, 194, "21H2", "Client"));
		assertEquals("Windows 10 22H2 (10.0.19045.5247, Client)",
				WindowsVersion.describe(10, 0, 19045, 5247, "22H2", "Client"));
	}

	@Test
	void serversAreNotWindows11() {
		assertEquals("Windows Server (10.0.26100.32230, Server)",
				WindowsVersion.describe(10, 0, 26100, 32230, "24H2", "Server"));
		assertEquals("Windows Server (10.0.20348.1, Server Core)",
				WindowsVersion.describe(10, 0, 20348, 1, null, "Server Core"));
	}

	@Test
	void missingRegistryValuesAreLeftOut() {
		assertEquals("Windows 11 (10.0.26100)", WindowsVersion.describe(10, 0, 26100, -1, null, null));
		assertEquals("Windows (6.3.9600)", WindowsVersion.describe(6, 3, 9600, -1, " ", ""));
	}
}
