package dev.mirrormod.mirror.capture.win32;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;

import dev.mirrormod.mirror.capture.AppNames;
import dev.mirrormod.mirror.capture.CaptureLog;
import dev.mirrormod.mirror.capture.DisplayTitles;
import dev.mirrormod.mirror.capture.PixelRect;
import dev.mirrormod.mirror.capture.WindowFilter;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.capture.WindowTraits;

/**
 * Lists the windows that can be mirrored: {@code EnumWindows} in the order Windows reports them (top of the Z order
 * first), the Alt+Tab rules of {@link WindowFilter}, app names from the executable's version resource (cached per
 * executable path). Sizes are physical pixels: the listing thread is switched to per-monitor-v2 DPI awareness for the
 * call and switched back afterwards.
 *
 * <p>One listing at a time ({@code synchronized}); the {@code EnumWindows} callback is a field, so it stays strongly
 * referenced while Windows calls it.
 */
final class Win32WindowLister {
	private static final int MAX_TITLE_CHARS = 8192;
	private static final int MAX_PATH_CHARS = 32768;

	private final Win32Api api;
	private final long ownProcessId = ProcessHandle.current().pid();
	private final Map<String, String> appNamesByExe = new ConcurrentHashMap<>();
	private final CaptureLog log = new CaptureLog();
	private final List<Long> handles = new ArrayList<>();
	private final Win32Api.WndEnumProc collector = (hwnd, lParam) -> {
		handles.add(hwnd);
		return true;
	};
	private final char[] pathBuffer = new char[MAX_PATH_CHARS];

	Win32WindowLister(Win32Api api) {
		this.api = api;
	}

	synchronized List<WindowInfo> list() {
		long previousDpi = Win32Dpi.enterPerMonitorV2(api, log);
		try {
			handles.clear();
			if (!api.user32.EnumWindows(collector, 0)) {
				log.warnOnce("EnumWindows", "Mirror: EnumWindows failed; the window list may be incomplete", null);
			}
			long shell = api.user32.GetShellWindow();
			List<WindowInfo> windows = new ArrayList<>();
			Map<WindowFilter.Rejection, Integer> rejected = new EnumMap<>(WindowFilter.Rejection.class);
			for (long hwnd : handles) {
				Candidate candidate = inspect(hwnd, shell);
				Optional<WindowFilter.Rejection> rejection = WindowFilter.rejection(candidate.traits);
				if (rejection.isPresent()) {
					rejected.merge(rejection.get(), 1, Integer::sum);
				} else {
					windows.add(describe(hwnd, candidate));
				}
			}
			CaptureLog.LOG.debug("Mirror: {} top-level windows, {} listed, skipped {}", handles.size(), windows.size(), rejected);
			return windows;
		} finally {
			handles.clear();
			Win32Dpi.leave(api, previousDpi);
		}
	}

	private record Candidate(WindowTraits traits, int processId, String title) {
	}

	/** Reads the traits in the order the filter checks them, stopping as soon as the verdict is known. */
	private Candidate inspect(long hwnd, long shell) {
		int[] pid = {0};
		api.user32.GetWindowThreadProcessId(hwnd, pid);
		if (Integer.toUnsignedLong(pid[0]) == ownProcessId) {
			return new Candidate(WindowTraits.ofOwnProcess(), pid[0], "");
		}
		boolean shellWindow = hwnd == shell;
		boolean visible = api.user32.IsWindowVisible(hwnd);
		if (shellWindow || !visible) {
			return new Candidate(new WindowTraits(false, shellWindow, visible, 0, 0, false, false), pid[0], "");
		}
		String title = title(hwnd);
		long exStyle = api.user32.GetWindowLongPtrW(hwnd, Win32Api.GWL_EXSTYLE);
		boolean owned = api.user32.GetWindow(hwnd, Win32Api.GW_OWNER) != 0;
		int[] cloaked = {0};
		boolean isCloaked = api.dwmapi.DwmGetWindowAttribute(hwnd, Win32Api.DWMWA_CLOAKED, cloaked, 4) == Win32Api.S_OK
				&& cloaked[0] != 0;
		return new Candidate(new WindowTraits(false, false, true, title.length(), exStyle, owned, isCloaked), pid[0], title);
	}

	private String title(long hwnd) {
		int length = api.user32.GetWindowTextLengthW(hwnd);
		if (length <= 0) {
			return "";
		}
		char[] buffer = new char[Math.min(length, MAX_TITLE_CHARS) + 1];
		int copied = api.user32.GetWindowTextW(hwnd, buffer, buffer.length);
		return new String(buffer, 0, Math.max(0, copied));
	}

	private WindowInfo describe(long hwnd, Candidate candidate) {
		String exePath = exePath(candidate.processId);
		String appName = exePath == null ? AppNames.UNKNOWN_APP
				: appNamesByExe.computeIfAbsent(exePath, path -> AppNames.resolve(path, fileDescription(path)));
		// A minimized window's frame is a small placeholder rectangle off screen: report its size as unknown (0).
		PixelRect size = api.user32.IsIconic(hwnd) ? null : Win32Grabber.visibleBounds(api, hwnd);
		WindowInfo info = new WindowInfo(Win32CaptureSource.ID, hwnd, Integer.toUnsignedLong(candidate.processId),
				candidate.title, DisplayTitles.displayTitle(candidate.title, appName), appName,
				size == null ? 0 : size.width(), size == null ? 0 : size.height());
		if (CaptureLog.LOG.isDebugEnabled()) {
			CaptureLog.LOG.debug("Mirror: window {} \"{}\" ({}) {} x {}", Long.toHexString(hwnd), candidate.title, appName,
					info.width(), info.height());
		}
		return info;
	}

	/** The executable's full Win32 path, or {@code null} if the process cannot be opened or queried. */
	private String exePath(int processId) {
		long process = api.kernel32.OpenProcess(Win32Api.PROCESS_QUERY_LIMITED_INFORMATION, false, processId);
		if (process == 0) {
			return null;
		}
		try {
			int[] size = {pathBuffer.length};
			if (!api.kernel32.QueryFullProcessImageNameW(process, 0, pathBuffer, size)) {
				return null;
			}
			return new String(pathBuffer, 0, Math.max(0, Math.min(size[0], pathBuffer.length)));
		} finally {
			api.kernel32.CloseHandle(process);
		}
	}

	/**
	 * {@code FileDescription} from the version resource: each language of {@code \VarFileInfo\Translation} in turn,
	 * then {@link AppNames#FALLBACK_TRANSLATION}. {@code null} when there is none.
	 */
	private String fileDescription(String exePath) {
		WString file = new WString(exePath);
		int size = api.version.GetFileVersionInfoSizeW(file, new int[1]);
		if (size <= 0) {
			return null;
		}
		Memory block = new Memory(size);
		try {
			if (!api.version.GetFileVersionInfoW(file, 0, size, block)) {
				return null;
			}
			List<Integer> translations = new ArrayList<>();
			PointerByReference value = new PointerByReference();
			int[] length = {0};
			if (api.version.VerQueryValueW(block, new WString("\\VarFileInfo\\Translation"), value, length)
					&& value.getValue() != null) {
				Pointer table = value.getValue();
				long available = block.size() - (Pointer.nativeValue(table) - Pointer.nativeValue(block));
				int bytes = (int) Math.max(0, Math.min(length[0], available));
				for (int i = 0; i + 4 <= bytes; i += 4) {
					translations.add(table.getInt(i));
				}
			}
			translations.add(AppNames.FALLBACK_TRANSLATION);
			for (int translation : translations) {
				String description = queryString(block, AppNames.fileDescriptionSubBlock(translation));
				if (description != null && !description.isBlank()) {
					return description;
				}
			}
			return null;
		} finally {
			block.close();
		}
	}

	private String queryString(Memory block, String subBlock) {
		PointerByReference value = new PointerByReference();
		int[] length = {0};
		if (!api.version.VerQueryValueW(block, new WString(subBlock), value, length) || length[0] <= 0
				|| value.getValue() == null) {
			return null;
		}
		// puLen counts characters, possibly including the terminating NUL: read that many and cut at the first NUL.
		// The pointer points into the block; never read past the block's end, whatever a malformed resource claims.
		int chars = AppNames.boundedChars(length[0], Pointer.nativeValue(value.getValue()) - Pointer.nativeValue(block),
				block.size());
		if (chars <= 0) {
			return null;
		}
		String text = new String(value.getValue().getCharArray(0, chars));
		int nul = text.indexOf('\0');
		return nul >= 0 ? text.substring(0, nul) : text;
	}
}
