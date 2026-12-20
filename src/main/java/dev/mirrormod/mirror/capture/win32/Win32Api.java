package dev.mirrormod.mirror.capture.win32;

import java.lang.reflect.Method;
import java.util.List;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;

/**
 * Our own JNA declarations of the few Win32 functions the backend uses, written from the documentation on
 * learn.microsoft.com (jna-platform's prebuilt mappings are deliberately not used). Unicode ("W") entry points only.
 *
 * <p>64-bit only: every pointer-sized type ({@code HWND}, {@code HDC}, {@code HBITMAP}, {@code HGDIOBJ},
 * {@code HANDLE}, {@code LONG_PTR}, {@code LPARAM}, {@code DPI_AWARENESS_CONTEXT}) is a Java {@code long}, which has the
 * same size and calling convention as a pointer on x64 and ARM64 Windows. {@code BOOL} is a Java {@code boolean} (JNA
 * passes it as a 32-bit int), {@code DWORD}/{@code UINT}/{@code int} a Java {@code int}. Out-parameters are Java arrays,
 * which JNA copies to native memory and back around the call.
 */
final class Win32Api {
	// GetWindowLongPtrW
	static final int GWL_EXSTYLE = -20;
	// GetWindow
	static final int GW_OWNER = 4;
	// PrintWindow: also capture content drawn with DirectComposition / GPU (Chrome, D3D windows). Value from winuser.h.
	static final int PW_RENDERFULLCONTENT = 0x0000_0002;
	// SetThreadDpiAwarenessContext
	static final long DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 = -4;
	// GetGuiResources
	static final int GR_GDIOBJECTS = 0;
	// CreateDIBSection
	static final int DIB_RGB_COLORS = 0;
	static final int BI_RGB = 0;
	static final int BITMAPINFOHEADER_SIZE = 40;
	/** {@code BITMAPINFO}: the header plus one {@code RGBQUAD} (unused for 32 bpp {@code BI_RGB}). */
	static final int BITMAPINFO_SIZE = BITMAPINFOHEADER_SIZE + 4;
	// DwmGetWindowAttribute
	static final int DWMWA_EXTENDED_FRAME_BOUNDS = 9;
	static final int DWMWA_CLOAKED = 14;
	static final int S_OK = 0;
	// OpenProcess
	static final int PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
	// timeBeginPeriod / timeEndPeriod
	static final int TIMERR_NOERROR = 0;
	// MonitorFromWindow
	static final int MONITOR_DEFAULTTONEAREST = 2;
	// GetDpiForMonitor: MONITOR_DPI_TYPE
	static final int MDT_EFFECTIVE_DPI = 0;
	// RtlGetVersion: sizeof(RTL_OSVERSIONINFOW) = 5 ULONGs + WCHAR szCSDVersion[128]
	static final int OSVERSIONINFOW_SIZE = 5 * 4 + 128 * 2;
	static final int STATUS_SUCCESS = 0;
	// RegGetValueW
	/** {@code HKEY_LOCAL_MACHINE}: {@code (HKEY)(ULONG_PTR)((LONG)0x80000002)}, sign-extended to 64 bits. */
	static final long HKEY_LOCAL_MACHINE = 0xFFFF_FFFF_8000_0002L;
	static final int RRF_RT_REG_SZ = 0x0000_0002;
	static final int RRF_RT_REG_DWORD = 0x0000_0010;
	static final int ERROR_SUCCESS = 0;

	/** {@code WNDENUMPROC}: {@code BOOL CALLBACK EnumWindowsProc(HWND hwnd, LPARAM lParam)}. */
	interface WndEnumProc extends Callback {
		boolean callback(long hwnd, long lParam);
	}

	interface User32 extends Library {
		boolean EnumWindows(WndEnumProc lpEnumFunc, long lParam);

		boolean IsWindowVisible(long hWnd);

		int GetWindowTextLengthW(long hWnd);

		int GetWindowTextW(long hWnd, char[] lpString, int nMaxCount);

		long GetWindowLongPtrW(long hWnd, int nIndex);

		long GetWindow(long hWnd, int uCmd);

		long GetShellWindow();

		/** Returns the thread id (0 if the handle is invalid); writes the process id to {@code lpdwProcessId[0]}. */
		int GetWindowThreadProcessId(long hWnd, int[] lpdwProcessId);

		boolean IsWindow(long hWnd);

		boolean IsIconic(long hWnd);

		/** {@code lpRect}: left, top, right, bottom. */
		boolean GetWindowRect(long hWnd, int[] lpRect);

		boolean PrintWindow(long hwnd, long hdcBlt, int nFlags);

		/** Returns the previous context, or 0 (NULL) if {@code dpiContext} was invalid. Windows 10 1607+. */
		long SetThreadDpiAwarenessContext(long dpiContext);

		/** Windows 10 1607+. 0 for an invalid window. */
		int GetDpiForWindow(long hwnd);

		int GetGuiResources(long hProcess, int uiFlags);

		/** The monitor the window is on (with {@link #MONITOR_DEFAULTTONEAREST}: the nearest one, never 0). */
		long MonitorFromWindow(long hwnd, int dwFlags);

		/** The system DPI (the primary monitor's at sign-in). Windows 10 1607+. */
		int GetDpiForSystem();
	}

	interface Gdi32 extends Library {
		/** {@code hdc = 0}: a memory DC compatible with the screen, owned by the calling thread. */
		long CreateCompatibleDC(long hdc);

		long CreateDIBSection(long hdc, Pointer pbmi, int usage, PointerByReference ppvBits, long hSection, int offset);

		/** Returns the previously selected object, 0 (NULL) on failure. */
		long SelectObject(long hdc, long h);

		boolean DeleteObject(long ho);

		boolean DeleteDC(long hdc);

		boolean GdiFlush();
	}

	interface Dwmapi extends Library {
		/** Returns an HRESULT ({@link #S_OK} on success). {@code pvAttribute}: a RECT (4 ints) or a DWORD (1 int). */
		int DwmGetWindowAttribute(long hwnd, int dwAttribute, int[] pvAttribute, int cbAttribute);
	}

	interface Kernel32 extends Library {
		long OpenProcess(int dwDesiredAccess, boolean bInheritHandle, int dwProcessId);

		/** {@code lpdwSize[0]}: buffer size in characters on input, characters written (without the NUL) on output. */
		boolean QueryFullProcessImageNameW(long hProcess, int dwFlags, char[] lpExeName, int[] lpdwSize);

		boolean CloseHandle(long hObject);

		/** The pseudo handle (-1) for the current process; needs no closing. */
		long GetCurrentProcess();
	}

	interface Winmm extends Library {
		/** Asks for a timer resolution of {@code uPeriod} ms for this process; {@link #TIMERR_NOERROR} on success. */
		int timeBeginPeriod(int uPeriod);

		/** Undoes one {@code timeBeginPeriod} with the same period. */
		int timeEndPeriod(int uPeriod);
	}

	interface Shcore extends Library {
		/** Returns an HRESULT; writes the DPI to {@code dpiX[0]} and {@code dpiY[0]}. Windows 8.1+. */
		int GetDpiForMonitor(long hmonitor, int dpiType, int[] dpiX, int[] dpiY);
	}

	interface Ntdll extends Library {
		/**
		 * Fills an {@code RTL_OSVERSIONINFOW} ({@link #OSVERSIONINFOW_SIZE} bytes, size in the first ULONG); returns an
		 * NTSTATUS, {@link #STATUS_SUCCESS} on success. Unlike {@code GetVersionEx} it is not subject to the
		 * compatibility manifest, so it reports the real build.
		 */
		int RtlGetVersion(Pointer lpVersionInformation);
	}

	interface Advapi32 extends Library {
		/**
		 * Reads one registry value; returns {@link #ERROR_SUCCESS} on success. {@code pcbData[0]}: buffer size in bytes
		 * on input, bytes written on output.
		 */
		int RegGetValueW(long hkey, WString lpSubKey, WString lpValue, int dwFlags, int[] pdwType, Pointer pvData,
				int[] pcbData);
	}

	interface Version extends Library {
		int GetFileVersionInfoSizeW(WString lptstrFilename, int[] lpdwHandle);

		boolean GetFileVersionInfoW(WString lptstrFilename, int dwHandle, int dwLen, Pointer lpData);

		boolean VerQueryValueW(Pointer pBlock, WString lpSubBlock, PointerByReference lplpBuffer, int[] puLen);
	}

	/** The DLL names, for {@code describe()}. */
	static final List<String> LIBRARIES = List.of("user32", "gdi32", "dwmapi", "kernel32", "version", "winmm", "shcore",
			"ntdll", "advapi32");

	final User32 user32;
	final Gdi32 gdi32;
	final Dwmapi dwmapi;
	final Kernel32 kernel32;
	final Version version;
	final Winmm winmm;
	final Shcore shcore;
	final Ntdll ntdll;
	final Advapi32 advapi32;

	private Win32Api() {
		user32 = bind("user32", User32.class);
		gdi32 = bind("gdi32", Gdi32.class);
		dwmapi = bind("dwmapi", Dwmapi.class);
		kernel32 = bind("kernel32", Kernel32.class);
		version = bind("version", Version.class);
		winmm = bind("winmm", Winmm.class);
		shcore = bind("shcore", Shcore.class);
		ntdll = bind("ntdll", Ntdll.class);
		advapi32 = bind("advapi32", Advapi32.class);
	}

	/** Loads the {@link #LIBRARIES} and checks that every declared function exists. Throws if anything is missing. */
	static Win32Api load() {
		if (Native.POINTER_SIZE != 8) {
			throw new UnsupportedOperationException("needs a 64-bit Java runtime (pointer size " + Native.POINTER_SIZE + ")");
		}
		return new Win32Api();
	}

	private static <T extends Library> T bind(String library, Class<T> type) {
		T instance = Native.load(library, type);
		// Native.load only opens the DLL; look every function up now so a missing one fails here, not mid-capture.
		NativeLibrary dll = NativeLibrary.getInstance(library);
		for (Method method : type.getMethods()) {
			if (method.getDeclaringClass() == type) {
				dll.getFunction(method.getName());
			}
		}
		return instance;
	}
}
