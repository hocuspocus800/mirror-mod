package dev.mirrormod.mirror.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;

/**
 * The mirror's state, free of Minecraft: the window list, the selection and its capture session, the toggle, the
 * opacity, the mirror's saved position, the status line and the frame's empty state. The settings screen and the HUD
 * drive it; it talks to capture only through the {@code capture} interfaces.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The window list is the concatenation of each source's {@code listWindows()}, in the order the sources were
 *       given (the test pattern first when it is shown, then the platform source). {@link #refresh()} lists on the
 *       listing executor; the newest refresh wins.</li>
 *   <li>{@link #select} closes any old session and, while the toggle is on, opens one at once. The selection is
 *       matched across refreshes with {@link WindowInfo#sameWindow}, and its title is updated from the newest listing
 *       (that is the title saved for re-attaching).</li>
 *   <li>Toggle off closes the session and keeps the selection; toggle on opens a session for it again.</li>
 *   <li>Outside a world nothing can show the mirror: {@link #suspend()} closes the session the same way and
 *       {@link #resume()} opens it again once a world is back, without touching the toggle or the selection.</li>
 *   <li>When the session reports {@link SessionStatus.Kind#CLOSED}, {@link #tick()} closes it, clears the selection,
 *       removes that window's row (the rest of the list stays) and shows {@link FrameState#WINDOW_CLOSED} and
 *       {@link MirrorStatus.Kind#STOPPED} until another window is picked. Paused sessions stay open, so the renderer
 *       keeps the last frame.</li>
 *   <li>On launch, a window whose app name and raw title both equal the saved ones exactly is selected again, or else
 *       nothing is ("Not mirroring"). It is matched once, against the first listing taken in a world: the first
 *       {@link #resume()} requests it, so a window opened while the game was starting still counts and one closed
 *       meanwhile does not. Listings before that (none are made at client start) leave the saved selection alone.</li>
 *   <li>{@link #holdCapture} (the self-test's capture steps) stops capturing without touching the toggle, the
 *       selection or what is saved; nothing opens a session until it is released.</li>
 * </ul>
 *
 * <h2>Threads</h2>
 * All methods must be called on the render thread; the object is not thread-safe otherwise. The one exception is
 * internal: {@link #refresh()} hands the listing executor a task that calls {@link CaptureSource#isAvailable()} and
 * {@link CaptureSource#listWindows()} there (never on the caller's thread) and publishes the result in an
 * {@link AtomicReference} that keeps only the newest refresh's result. {@link #tick()} takes it from there and applies
 * it, dropping a result older than one already applied. Sessions are only read through their thread-safe
 * {@link CaptureSession#status()} and are opened and closed on the render thread.
 *
 * <p>Call {@link #tick()} once per rendered frame (at least once per client tick) before reading the state.
 */
public final class MirrorState {
	/** What the window list box shows. */
	public enum ListMode {
		/** The first listing has not finished yet: the list box with no rows and no message. */
		LOADING,
		/** {@link #windows()} has rows. */
		ROWS,
		/** "No windows found": a source can capture (the platform or the test pattern), but nothing is listed. */
		NO_WINDOWS,
		/** "Not available on this system": no listed source can capture. */
		UNAVAILABLE
	}

	/** What the mirror frame shows in the settings screen when there is no picture to draw. */
	public enum FrameState {
		/** A window is selected: draw its frames (none yet while the session starts). */
		NONE,
		/** "No window selected": nothing has been picked (or the selection was cleared). */
		NO_SELECTION,
		/** "Window closed": the mirrored window went away; stays until another window is picked. */
		WINDOW_CLOSED
	}

	private static final Logger LOGGER = LoggerFactory.getLogger("Mirror");

	private final List<CaptureSource> sources;
	private final Executor listExecutor;
	private final CaptureSettings captureSettings;

	private boolean enabled;
	private int opacity;
	private RectFractions mirror;

	/** Written by the listing executor, taken by {@link #tick()}: the only state shared between threads. */
	private final AtomicReference<Listing> pendingListing = new AtomicReference<>();
	private int requestedGeneration;
	private int appliedGeneration;
	private boolean listed;
	private boolean anySourceAvailable;
	private List<WindowInfo> windows = List.of();
	/** Windows seen closing, so listings requested before that do not bring their rows back. */
	private final List<ClosedWindow> recentlyClosed = new ArrayList<>();

	private WindowInfo selected;
	private CaptureSession session;
	/** The session's status as last read; null without a session. */
	private SessionStatus sessionStatus;
	/** The source refused to start a session for the selection (status "capture failed" until retried). */
	private boolean openFailed;
	private FrameState frameState = FrameState.NO_SELECTION;
	private Aspect aspect = Aspect.DEFAULT;

	/** The saved selection to re-attach to; null once the re-attach listing was applied or something was picked. */
	private String reattachApp;
	private String reattachTitle;
	/** The listing requested by the first {@link #resume()} for re-attaching; 0 until then. */
	private int reattachGeneration;

	/** {@link #suspend()} closed the session; {@link #resume()} opens it again. */
	private boolean suspended;
	/** {@link #holdCapture} is on: no session is opened until it is released. */
	private boolean held;
	private boolean shutDown;

	/**
	 * @param sources      the sources to list, in order (the test pattern first when shown, then the platform source)
	 * @param listExecutor runs window listings off the render thread (the daemon worker)
	 * @param config       the loaded settings: toggle, opacity, mirror position, saved selection and capture rate
	 */
	public MirrorState(List<CaptureSource> sources, Executor listExecutor, MirrorConfig config) {
		this.sources = List.copyOf(sources);
		this.listExecutor = Objects.requireNonNull(listExecutor, "listExecutor");
		this.captureSettings = new CaptureSettings(config.captureFps());
		this.enabled = config.isEnabled();
		this.opacity = config.opacity();
		this.mirror = config.mirror();
		this.reattachApp = config.selectedApp();
		this.reattachTitle = config.selectedTitle();
	}

	// ---- Window list ----

	/** Starts listing the windows on the listing executor; {@link #tick()} applies the result. */
	public void refresh() {
		if (shutDown) {
			return;
		}
		int generation = ++requestedGeneration;
		List<CaptureSource> toList = sources;
		try {
			listExecutor.execute(() -> publish(list(generation, toList)));
		} catch (RejectedExecutionException e) {
			LOGGER.warn("Mirror: could not start listing windows", e);
		}
	}

	/** The current rows, in list order. */
	public List<WindowInfo> windows() {
		return windows;
	}

	public ListMode listMode() {
		if (!listed) {
			return ListMode.LOADING;
		}
		if (!windows.isEmpty()) {
			return ListMode.ROWS;
		}
		return anySourceAvailable ? ListMode.NO_WINDOWS : ListMode.UNAVAILABLE;
	}

	/** The row of the selected window in {@link #windows()}, or -1 (nothing selected, or it is not listed). */
	public int selectedIndex() {
		if (selected != null) {
			for (int i = 0; i < windows.size(); i++) {
				if (windows.get(i).sameWindow(selected)) {
					return i;
				}
			}
		}
		return -1;
	}

	// ---- Selection, toggle, session ----

	/** The selected window, or null. */
	public WindowInfo selected() {
		return selected;
	}

	/**
	 * Picks a window (a row of {@link #windows()}): closes any old session and, while the toggle is on, starts capturing
	 * at once. Picking the window that is already selected keeps its session.
	 */
	public void select(WindowInfo window) {
		Objects.requireNonNull(window, "window");
		cancelReattach();
		if (window.sameWindow(selected)) {
			selected = window;
			if (enabled && session == null) {
				openSession(); // only after a failed start: try again
			}
			return;
		}
		closeSession();
		selected = window;
		frameState = FrameState.NONE;
		aspect = Aspect.of(window.width(), window.height(), aspect);
		if (enabled) {
			openSession();
		}
	}

	/** Clears the selection and stops capturing. Does nothing when nothing is selected. */
	public void deselect() {
		cancelReattach();
		if (selected == null) {
			return;
		}
		closeSession();
		selected = null;
		frameState = FrameState.NO_SELECTION;
	}

	/** The header toggle. */
	public boolean isEnabled() {
		return enabled;
	}

	/** Off: stops capturing and keeps the selection. On: starts capturing the selection again. */
	public void setEnabled(boolean enabled) {
		if (enabled == this.enabled) {
			return;
		}
		this.enabled = enabled;
		if (!enabled) {
			closeSession();
		} else if (selected != null) {
			openSession();
		}
	}

	/**
	 * The running session, or null (nothing selected, toggle off, or it could not start). The renderer takes and
	 * releases frames and sets the display size through it; it must not close it. It changes on {@link #select},
	 * {@link #deselect}, {@link #setEnabled}, {@link #tick()} and {@link #shutdown()}; drop the texture when it becomes
	 * null (the mirror disappears in game).
	 */
	public CaptureSession session() {
		return session;
	}

	/**
	 * Applies the newest finished listing (and, once, re-attaches to the saved window from the listing the first
	 * {@link #resume()} requested), then reads the session's status and handles a closed window. Call on the render
	 * thread once per frame.
	 */
	public void tick() {
		if (shutDown) {
			return;
		}
		Listing listing = pendingListing.getAndSet(null);
		if (listing != null && listing.generation() > appliedGeneration) {
			apply(listing);
		}
		if (session != null) {
			sessionStatus = session.status();
			if (sessionStatus.kind() == SessionStatus.Kind.CLOSED) {
				onWindowClosed();
			} else {
				aspect = Aspect.of(sessionStatus.sourceWidth(), sessionStatus.sourceHeight(), aspect);
			}
		}
	}

	/**
	 * No world is loaded (the title screen, or between worlds), so nothing can show the mirror: stops capturing until
	 * {@link #resume()}. The toggle, the selection and what is saved stay as they are. Nothing to do without a
	 * session.
	 */
	public void suspend() {
		if (session != null || openFailed) {
			closeSession();
			suspended = true;
		}
	}

	/**
	 * A world is shown (call every frame in one). The first call requests the listing the saved window is re-attached
	 * from. If {@link #suspend()} stopped capturing, captures the selection again (while the toggle is on and nothing
	 * else has started a session meanwhile). Cheap to call every frame.
	 */
	public void resume() {
		if (reattachApp != null && reattachGeneration == 0 && !shutDown) {
			refresh();
			reattachGeneration = requestedGeneration;
		}
		if (suspended) {
			suspended = false;
			if (enabled && selected != null && session == null) {
				openSession();
			}
		}
	}

	/**
	 * Holds capturing (true) or lets it go on (false), for the self-test's capture steps: holding closes the session
	 * and keeps any from opening (toggle, selection, {@link #resume()}); the toggle, the selection and what is saved
	 * stay as they are. Releasing captures the selection again when the toggle is on.
	 */
	public void holdCapture(boolean hold) {
		if (hold == held) {
			return;
		}
		held = hold;
		if (hold) {
			closeSession();
		} else if (enabled && selected != null && session == null) {
			openSession();
		}
	}

	/** Closes the session (client shutdown). The settings stay readable for {@link #writeTo}; nothing starts again. */
	public void shutdown() {
		shutDown = true;
		closeSession();
	}

	// ---- What the UI shows ----

	public MirrorStatus status() {
		if (session != null) {
			return switch (sessionStatus.kind()) {
				case STARTING, LIVE -> MirrorStatus.live(
						sessionStatus.sourceWidth() > 0 ? sessionStatus.sourceWidth() : selected.width(),
						sessionStatus.sourceHeight() > 0 ? sessionStatus.sourceHeight() : selected.height(),
						sessionStatus.fps());
				case PAUSED_MINIMIZED -> MirrorStatus.paused(MirrorStatus.PausedReason.MINIMIZED);
				case PAUSED_FAILED -> MirrorStatus.paused(MirrorStatus.PausedReason.CAPTURE_FAILED);
				// Seen right after opening; the next tick() handles it.
				case CLOSED -> MirrorStatus.stopped();
			};
		}
		if (openFailed) {
			return MirrorStatus.paused(MirrorStatus.PausedReason.CAPTURE_FAILED);
		}
		if (frameState == FrameState.WINDOW_CLOSED) {
			return MirrorStatus.stopped();
		}
		if (selected == null && listMode() == ListMode.UNAVAILABLE) {
			return MirrorStatus.unavailable();
		}
		return MirrorStatus.idle();
	}

	public FrameState frameState() {
		return frameState;
	}

	/**
	 * The source's aspect: the session's source size once known, before that the listed window size; 16:9 until a
	 * window is picked. Kept after the window closes or the toggle goes off, so the frame does not jump.
	 */
	public Aspect sourceAspect() {
		return aspect;
	}

	// ---- Opacity and position ----

	/** Percent, 10 to 100. */
	public int opacity() {
		return opacity;
	}

	/** Clamped to 10 to 100; applied live. */
	public void setOpacity(int opacity) {
		this.opacity = Math.max(MirrorConfig.MIN_OPACITY, Math.min(MirrorConfig.MAX_OPACITY, opacity));
	}

	/**
	 * The mirror rectangle on this screen: the saved fractions (or the default rectangle) fitted to the
	 * {@link #sourceAspect() source aspect}. This applies the aspect-change rule (keep the top-left corner and width,
	 * recompute the height, clamp) and maps the position to a resized screen.
	 */
	public IntRect mirrorRect(MirrorGeometry geometry) {
		return mirror == null ? geometry.defaultRect(aspect) : geometry.fromFractions(mirror, aspect);
	}

	/** Stores a rectangle produced by moving or resizing on this screen. */
	public void setMirrorRect(MirrorGeometry geometry, IntRect rect) {
		mirror = geometry.toFractions(rect);
	}

	/** "Reset position and size": back to the default rectangle. */
	public void resetMirrorRect() {
		mirror = null;
	}

	// ---- Persistence ----

	/**
	 * Copies what is saved into {@code config}: toggle, opacity, mirror fractions (null = default) and the selected
	 * window's app name and raw title. Until the re-attach listing was applied the saved selection is kept as it was,
	 * so saving early (for example before the first world) does not forget it. The caller then saves the config (on
	 * settings close and toggle change).
	 */
	public void writeTo(MirrorConfig config) {
		config.setEnabled(enabled);
		config.setOpacity(opacity);
		config.setMirror(mirror);
		if (selected != null && selected.appName() != null && selected.title() != null) {
			config.setSelection(selected.appName(), selected.title());
		} else if (selected == null && reattachApp != null) {
			config.setSelection(reattachApp, reattachTitle);
		} else {
			config.setSelection(null, null);
		}
	}

	// ---- Internals ----

	/** Runs on the listing executor. Never throws: a failing source contributes no rows. */
	private static Listing list(int generation, List<CaptureSource> sources) {
		List<WindowInfo> rows = new ArrayList<>();
		boolean anyAvailable = false;
		for (CaptureSource source : sources) {
			try {
				if (source.isAvailable()) {
					anyAvailable = true;
					rows.addAll(List.copyOf(source.listWindows()));
				}
			} catch (RuntimeException e) {
				LOGGER.warn("Mirror: listing the windows of capture source {} failed", source.id(), e);
			}
		}
		return new Listing(generation, List.copyOf(rows), anyAvailable);
	}

	/** Runs on the listing executor: keeps whichever of the waiting and the new result is newer. */
	private void publish(Listing listing) {
		pendingListing.accumulateAndGet(listing,
				(waiting, fresh) -> waiting == null || fresh.generation() > waiting.generation() ? fresh : waiting);
	}

	private void apply(Listing listing) {
		appliedGeneration = listing.generation();
		listed = true;
		anySourceAvailable = listing.anySourceAvailable();
		// A listing requested after a close was seen reflects it; older ones may still contain the closed window.
		recentlyClosed.removeIf(closed -> closed.generation() < listing.generation());
		List<WindowInfo> rows = new ArrayList<>(listing.windows());
		rows.removeIf(row -> recentlyClosed.stream().anyMatch(closed -> closed.window().sameWindow(row)));
		windows = List.copyOf(rows);
		if (selected != null) {
			for (WindowInfo row : windows) {
				if (row.sameWindow(selected)) {
					selected = row;
					break;
				}
			}
		}
		if (reattachApp != null && reattachGeneration != 0 && listing.generation() >= reattachGeneration) {
			String app = reattachApp;
			String title = reattachTitle;
			cancelReattach();
			for (WindowInfo row : windows) {
				if (app.equals(row.appName()) && title.equals(row.title())) {
					LOGGER.info("Mirror: mirroring the saved window of {} again", app);
					select(row);
					break;
				}
			}
		}
	}

	private void onWindowClosed() {
		WindowInfo closed = selected;
		LOGGER.info("Mirror: the mirrored window of {} was closed", closed.appName());
		closeSession();
		selected = null;
		frameState = FrameState.WINDOW_CLOSED;
		List<WindowInfo> rows = new ArrayList<>(windows);
		rows.removeIf(closed::sameWindow);
		windows = List.copyOf(rows);
		recentlyClosed.add(new ClosedWindow(closed, requestedGeneration));
	}

	private void openSession() {
		if (shutDown || held) {
			return;
		}
		CaptureSource source = sourceOf(selected);
		try {
			if (source == null) {
				throw new IllegalStateException("no capture source with id " + selected.sourceId());
			}
			CaptureSession opened = Objects.requireNonNull(source.open(selected, captureSettings), "session");
			session = opened;
			sessionStatus = opened.status();
			openFailed = false;
		} catch (RuntimeException e) {
			// The contract says sources do not throw; if one does anyway, report "capture failed" instead of crashing.
			LOGGER.warn("Mirror: could not start capturing the window of {}", selected.appName(), e);
			if (session != null) {
				closeSession();
			}
			openFailed = true;
		}
	}

	/**
	 * Closes the session if there is one; also clears a failed start (nothing is being captured now). Does not wait for
	 * the capture thread, which may be inside a capture call: the render thread never waits on it.
	 */
	private void closeSession() {
		CaptureSession closing = session;
		session = null;
		sessionStatus = null;
		openFailed = false;
		if (closing != null) {
			try {
				closing.closeWithoutWaiting();
			} catch (RuntimeException e) {
				LOGGER.warn("Mirror: closing a capture session failed", e);
			}
		}
	}

	private CaptureSource sourceOf(WindowInfo window) {
		for (CaptureSource source : sources) {
			if (source.id().equals(window.sourceId())) {
				return source;
			}
		}
		return null;
	}

	private void cancelReattach() {
		reattachApp = null;
		reattachTitle = null;
	}

	/** One finished listing: rows in list order, and whether any source could capture. */
	private record Listing(int generation, List<WindowInfo> windows, boolean anySourceAvailable) {
	}

	/** A window seen closing, and the newest refresh generation requested at that moment. */
	private record ClosedWindow(WindowInfo window, int generation) {
	}
}
