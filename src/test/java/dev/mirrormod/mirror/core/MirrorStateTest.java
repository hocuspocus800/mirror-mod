package dev.mirrormod.mirror.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.SessionStatus;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.MirrorState.FrameState;
import dev.mirrormod.mirror.core.MirrorState.ListMode;
import dev.mirrormod.mirror.core.MirrorStatus.PausedReason;

class MirrorStateTest {
	private final FakeCaptureSource pattern = new FakeCaptureSource("test-pattern", true);
	private final FakeCaptureSource platform = new FakeCaptureSource("win32", true);
	private final FakeCaptureSource unavailable = new FakeCaptureSource("unavailable", false);
	private final ManualExecutor executor = new ManualExecutor();
	private final MirrorConfig config = new MirrorConfig();
	private final List<MirrorState> states = new ArrayList<>();

	private final WindowInfo testPattern = pattern.window(0, "Mirror", "Test pattern", 1920, 1080);
	private final WindowInfo chrome = platform.window(1, "Google Chrome", "Lofi beats to build to - Google Chrome",
			1920, 1080);
	private final WindowInfo discord = platform.window(2, "Discord", "#general | Builders Guild", 1280, 720);
	private final WindowInfo spotify = platform.window(3, "Spotify", "Daily Mix 2", 1600, 900);

	private MirrorState state(CaptureSource... sources) {
		MirrorState state = new MirrorState(List.of(sources), executor, config);
		states.add(state);
		return state;
	}

	/** A state over the platform source that has listed chrome, discord and spotify. */
	private MirrorState listedState() {
		platform.windows = List.of(chrome, discord, spotify);
		MirrorState state = state(platform);
		refreshNow(state);
		return state;
	}

	/** Refresh, let the listing finish, apply it. */
	private void refreshNow(MirrorState state) {
		state.refresh();
		executor.runAll();
		state.tick();
	}

	/** The first frame in a world: {@code resume()} (which asks for the re-attach listing), the listing, a tick. */
	private void firstWorldFrame(MirrorState state) {
		state.resume();
		executor.runAll();
		state.tick();
	}

	@AfterEach
	void everyOpenedSessionIsClosedExactlyOnce() {
		states.forEach(MirrorState::shutdown);
		for (FakeCaptureSource source : List.of(pattern, platform, unavailable)) {
			for (FakeCaptureSession session : source.opened) {
				assertEquals(1, session.closeCalls(), "session of " + session.window().appName());
			}
		}
	}

	@Nested
	class WindowList {
		@Test
		void refreshListsOnTheExecutorAndTickApplies() {
			platform.windows = List.of(chrome);
			MirrorState state = state(platform);
			assertEquals(ListMode.LOADING, state.listMode());
			state.refresh();
			assertEquals(0, platform.listCalls, "nothing is listed on the caller's thread");
			assertEquals(1, executor.pending());
			executor.runAll();
			assertEquals(1, platform.listCalls);
			assertEquals(ListMode.LOADING, state.listMode(), "applied only by tick()");
			state.tick();
			assertEquals(ListMode.ROWS, state.listMode());
			assertEquals(List.of(chrome), state.windows());
		}

		@Test
		void listingRunsOnTheWorkerThread() throws InterruptedException {
			platform.windows = List.of(chrome);
			ExecutorService worker = Executors.newSingleThreadExecutor();
			MirrorState state = new MirrorState(List.of(platform), worker, config);
			states.add(state);
			state.refresh();
			worker.shutdown();
			assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
			assertNotSame(Thread.currentThread(), platform.listedOn);
			state.tick();
			assertEquals(List.of(chrome), state.windows());
		}

		@Test
		void newestRefreshWinsWhenItFinishesFirst() {
			MirrorState state = state(platform);
			state.refresh();
			state.refresh();
			platform.windows = List.of(discord);
			executor.run(1); // the second refresh finishes first
			platform.windows = List.of(chrome);
			executor.run(0); // the first one finishes later with an older picture
			state.tick();
			assertEquals(List.of(discord), state.windows());
		}

		@Test
		void olderResultArrivingAfterANewerOneWasAppliedIsDropped() {
			MirrorState state = state(platform);
			state.refresh();
			state.refresh();
			platform.windows = List.of(discord);
			executor.run(1);
			state.tick();
			assertEquals(List.of(discord), state.windows());
			platform.windows = List.of(chrome);
			executor.run(0);
			state.tick();
			assertEquals(List.of(discord), state.windows());
		}

		@Test
		void newestRefreshWinsInOrderToo() {
			MirrorState state = state(platform);
			state.refresh();
			state.refresh();
			platform.windows = List.of(chrome);
			executor.run(0);
			platform.windows = List.of(discord, spotify);
			executor.run(0);
			state.tick();
			assertEquals(List.of(discord, spotify), state.windows());
		}

		@Test
		void testPatternIsListedFirst() {
			pattern.windows = List.of(testPattern);
			platform.windows = List.of(chrome, discord);
			MirrorState state = state(pattern, platform);
			refreshNow(state);
			assertEquals(List.of(testPattern, chrome, discord), state.windows());
			assertEquals(ListMode.ROWS, state.listMode());
		}

		@Test
		void noWindowsWhenThePlatformCanCaptureButListsNothing() {
			MirrorState state = state(platform);
			refreshNow(state);
			assertEquals(ListMode.NO_WINDOWS, state.listMode());
			assertEquals(MirrorStatus.idle(), state.status());
		}

		@Test
		void noWindowsWhenOnlyTheListedTestPatternCanCapture() {
			MirrorState state = state(pattern, unavailable);
			refreshNow(state);
			assertEquals(ListMode.NO_WINDOWS, state.listMode());
		}

		@Test
		void testPatternRowWithAnUnavailablePlatform() {
			pattern.windows = List.of(testPattern);
			MirrorState state = state(pattern, unavailable);
			refreshNow(state);
			assertEquals(ListMode.ROWS, state.listMode());
			assertEquals(List.of(testPattern), state.windows());
			assertEquals(MirrorStatus.idle(), state.status());
		}

		@Test
		void unavailableWhenNoListedSourceCanCapture() {
			unavailable.windows = List.of(chrome); // never asked
			MirrorState state = state(unavailable);
			assertEquals(MirrorStatus.idle(), state.status(), "not decided before the first listing");
			refreshNow(state);
			assertEquals(ListMode.UNAVAILABLE, state.listMode());
			assertEquals(List.of(), state.windows());
			assertEquals(0, unavailable.listCalls);
			assertEquals(MirrorStatus.unavailable(), state.status());
		}

		@Test
		void aFailingSourceListsNothingAndTheOthersStillList() {
			pattern.windows = List.of(testPattern);
			platform.failListing = true;
			MirrorState state = state(pattern, platform);
			refreshNow(state);
			assertEquals(List.of(testPattern), state.windows());

			MirrorState platformOnly = state(platform);
			refreshNow(platformOnly);
			assertEquals(ListMode.NO_WINDOWS, platformOnly.listMode());
		}

		@Test
		void refreshKeepsTheOldRowsUntilTheNewListingIsApplied() {
			MirrorState state = listedState();
			platform.windows = List.of(discord);
			state.refresh();
			state.tick();
			assertEquals(List.of(chrome, discord, spotify), state.windows());
			executor.runAll();
			state.tick();
			assertEquals(List.of(discord), state.windows());
		}
	}

	@Nested
	class Selection {
		@Test
		void selectStartsCapturingAtOnceWithTheConfiguredRate() {
			config.setCaptureFps(24);
			MirrorState state = listedState();
			state.select(discord);
			assertEquals(1, platform.opened.size());
			assertEquals(24, platform.openedWith.get(0).maxFps());
			assertSame(platform.last(), state.session());
			assertSame(discord, platform.last().window());
			assertSame(discord, state.selected());
			assertEquals(1, state.selectedIndex());
			assertEquals(FrameState.NONE, state.frameState());
			// Starting: Live with the listed size, no rate yet.
			assertEquals(MirrorStatus.live(1280, 720, Double.NaN), state.status());
		}

		@Test
		void selectingAnotherWindowClosesTheOldSession() {
			MirrorState state = listedState();
			state.select(chrome);
			FakeCaptureSession first = platform.last();
			state.select(spotify);
			assertTrue(first.isClosed());
			assertEquals(2, platform.opened.size());
			assertEquals(1, platform.openCount());
			assertSame(spotify, platform.last().window());
			assertEquals(2, state.selectedIndex());
		}

		@Test
		void selectingTheSelectedWindowKeepsItsSession() {
			MirrorState state = listedState();
			state.select(chrome);
			state.select(chrome);
			assertEquals(1, platform.opened.size());
			assertFalse(platform.last().isClosed());
		}

		@Test
		void testPatternRowsOpenOnTheTestPatternSource() {
			pattern.windows = List.of(testPattern);
			platform.windows = List.of(chrome);
			MirrorState state = state(pattern, platform);
			refreshNow(state);
			state.select(testPattern);
			assertEquals(1, pattern.opened.size());
			assertEquals(0, platform.opened.size());
		}

		@Test
		void deselectStopsCapturing() {
			MirrorState state = listedState();
			state.select(chrome);
			state.deselect();
			assertTrue(platform.last().isClosed());
			assertNull(state.session());
			assertNull(state.selected());
			assertEquals(-1, state.selectedIndex());
			assertEquals(FrameState.NO_SELECTION, state.frameState());
			assertEquals(MirrorStatus.idle(), state.status());
			state.deselect(); // nothing selected: nothing happens
			assertEquals(1, platform.opened.size());
		}

		@Test
		void theSelectionFollowsItsWindowAcrossRefreshes() {
			MirrorState state = listedState();
			state.select(chrome);
			WindowInfo renamed = platform.window(1, "Google Chrome", "Another video - Google Chrome", 1920, 1080);
			platform.windows = List.of(discord, renamed);
			refreshNow(state);
			assertEquals(1, state.selectedIndex());
			assertEquals("Another video - Google Chrome", state.selected().title());
			assertEquals(1, platform.opened.size(), "same window, same session");
			state.writeTo(config);
			assertEquals("Another video - Google Chrome", config.selectedTitle());
		}

		@Test
		void aSelectedWindowMissingFromAListingStaysSelected() {
			MirrorState state = listedState();
			state.select(chrome);
			platform.windows = List.of(discord);
			refreshNow(state);
			assertSame(chrome, state.selected());
			assertEquals(-1, state.selectedIndex());
			assertFalse(platform.last().isClosed());
		}
	}

	@Nested
	class Toggle {
		@Test
		void offStopsCapturingAndKeepsTheSelection() {
			MirrorState state = listedState();
			state.select(chrome);
			state.setEnabled(false);
			assertFalse(state.isEnabled());
			assertTrue(platform.last().isClosed());
			assertNull(state.session());
			assertSame(chrome, state.selected());
			assertEquals(0, state.selectedIndex());
			assertEquals(FrameState.NONE, state.frameState());
			assertEquals(MirrorStatus.idle(), state.status());
		}

		@Test
		void onStartsCapturingTheSelectionAgain() {
			MirrorState state = listedState();
			state.select(chrome);
			state.setEnabled(false);
			state.setEnabled(true);
			assertEquals(2, platform.opened.size());
			assertEquals(1, platform.openCount());
			assertSame(chrome, platform.last().window());
			assertSame(platform.last(), state.session());
		}

		@Test
		void selectingWhileOffCapturesNothingUntilOn() {
			config.setEnabled(false);
			MirrorState state = listedState();
			state.select(discord);
			assertEquals(0, platform.opened.size());
			assertSame(discord, state.selected());
			assertEquals(MirrorStatus.idle(), state.status());
			state.setEnabled(true);
			assertEquals(1, platform.opened.size());
		}

		@Test
		void settingTheSameValueChangesNothing() {
			MirrorState state = listedState();
			state.select(chrome);
			state.setEnabled(true);
			assertEquals(1, platform.opened.size());
			assertFalse(platform.last().isClosed());
		}

		@Test
		void onWithoutASelectionOpensNothing() {
			config.setEnabled(false);
			MirrorState state = listedState();
			state.setEnabled(true);
			assertEquals(0, platform.opened.size());
		}
	}

	@Nested
	class OutsideAWorld {
		@Test
		void suspendStopsCapturingAndKeepsToggleAndSelection() {
			MirrorState state = listedState();
			state.select(chrome);
			state.suspend();
			assertTrue(platform.last().isClosed());
			assertNull(state.session());
			assertTrue(state.isEnabled());
			assertSame(chrome, state.selected());
			state.writeTo(config);
			assertEquals("Google Chrome", config.selectedApp());
		}

		@Test
		void resumeCapturesTheSelectionAgain() {
			MirrorState state = listedState();
			state.select(chrome);
			state.suspend();
			state.resume();
			assertEquals(2, platform.opened.size());
			assertSame(platform.last(), state.session());
			assertSame(chrome, platform.last().window());
			state.resume();
			assertEquals(2, platform.opened.size(), "a second resume opens nothing");
		}

		@Test
		void resumeWithoutSuspendOpensNothing() {
			MirrorState state = listedState();
			state.select(chrome);
			state.resume();
			assertEquals(1, platform.opened.size());
		}

		@Test
		void suspendWithoutASessionChangesNothing() {
			config.setEnabled(false);
			MirrorState state = listedState();
			state.select(chrome);
			state.suspend();
			state.setEnabled(true);
			assertEquals(1, platform.opened.size(), "toggle on still starts capturing");
			state.resume();
			assertEquals(1, platform.opened.size());
		}

		@Test
		void aSessionStartedMeanwhileIsKept() {
			MirrorState state = listedState();
			state.select(chrome);
			state.suspend();
			state.select(discord);
			state.resume();
			assertEquals(2, platform.opened.size());
			assertSame(discord, state.session().window());
		}

		@Test
		void theToggleTurnedOffMeanwhileStaysOff() {
			MirrorState state = listedState();
			state.select(chrome);
			state.suspend();
			state.setEnabled(false);
			state.resume();
			assertEquals(1, platform.opened.size());
			assertNull(state.session());
		}
	}

	@Nested
	class SessionStates {
		@Test
		void liveShowsTheSourceSizeAndRate() {
			MirrorState state = listedState();
			state.select(chrome);
			platform.last().live(2560, 1440, 29.7);
			state.tick();
			assertEquals(MirrorStatus.live(2560, 1440, 29.7), state.status());
		}

		@Test
		void startingWithAnUnknownSizeShowsLiveWithoutDetail() {
			WindowInfo unknown = platform.window(9, "Notepad", "notes.txt - Notepad", 0, 0);
			platform.windows = List.of(unknown);
			MirrorState state = state(platform);
			refreshNow(state);
			state.select(unknown);
			assertEquals(MirrorStatus.live(0, 0, Double.NaN), state.status());
		}

		@Test
		void pausedKeepsTheSessionAndSelection() {
			MirrorState state = listedState();
			state.select(chrome);
			FakeCaptureSession session = platform.last();
			session.live(1920, 1080, 30);
			state.tick();
			session.set(SessionStatus.Kind.PAUSED_MINIMIZED);
			state.tick();
			assertEquals(MirrorStatus.paused(PausedReason.MINIMIZED), state.status());
			assertFalse(session.isClosed());
			assertSame(session, state.session());
			assertSame(chrome, state.selected());
			assertEquals(FrameState.NONE, state.frameState());

			session.set(SessionStatus.Kind.PAUSED_FAILED);
			state.tick();
			assertEquals(MirrorStatus.paused(PausedReason.CAPTURE_FAILED), state.status());

			session.live(1920, 1080, 30);
			state.tick();
			assertEquals(MirrorStatus.live(1920, 1080, 30), state.status());
		}

		@Test
		void closedClearsTheSelectionAndRemovesOnlyThatRow() {
			MirrorState state = listedState();
			state.select(chrome);
			FakeCaptureSession session = platform.last();
			session.set(SessionStatus.Kind.CLOSED);
			state.tick();
			assertTrue(session.isClosed());
			assertNull(state.session());
			assertNull(state.selected());
			assertEquals(List.of(discord, spotify), state.windows());
			assertEquals(-1, state.selectedIndex());
			assertEquals(FrameState.WINDOW_CLOSED, state.frameState());
			assertEquals(MirrorStatus.stopped(), state.status());
		}

		@Test
		void windowClosedStaysUntilAnotherWindowIsPicked() {
			MirrorState state = listedState();
			state.select(chrome);
			platform.last().set(SessionStatus.Kind.CLOSED);
			state.tick();
			state.tick();
			state.setEnabled(false);
			state.setEnabled(true);
			state.deselect();
			platform.windows = List.of(discord, spotify);
			refreshNow(state);
			assertEquals(MirrorStatus.stopped(), state.status());
			assertEquals(FrameState.WINDOW_CLOSED, state.frameState());
			assertEquals(1, platform.opened.size());

			state.select(discord);
			assertEquals(FrameState.NONE, state.frameState());
			assertEquals(MirrorStatus.Kind.LIVE, state.status().kind());
		}

		@Test
		void closingTheOnlyRowLeavesNoWindows() {
			platform.windows = List.of(chrome);
			MirrorState state = state(platform);
			refreshNow(state);
			state.select(chrome);
			platform.last().set(SessionStatus.Kind.CLOSED);
			state.tick();
			assertEquals(ListMode.NO_WINDOWS, state.listMode());
		}

		@Test
		void aListingRequestedBeforeTheCloseDoesNotBringTheRowBack() {
			MirrorState state = listedState();
			state.select(chrome);
			state.refresh(); // listed while chrome was still open
			platform.last().set(SessionStatus.Kind.CLOSED);
			state.tick();
			executor.runAll();
			state.tick();
			assertEquals(List.of(discord, spotify), state.windows());

			// A listing requested after the close is taken as it is.
			platform.windows = List.of(chrome, discord);
			refreshNow(state);
			assertEquals(List.of(chrome, discord), state.windows());
		}

		@Test
		void aSourceThatFailsToStartShowsCaptureFailedAndCanBeRetried() {
			MirrorState state = listedState();
			platform.failOpening = true;
			state.select(chrome);
			assertNull(state.session());
			assertSame(chrome, state.selected());
			assertEquals(MirrorStatus.paused(PausedReason.CAPTURE_FAILED), state.status());

			state.setEnabled(false);
			assertEquals(MirrorStatus.idle(), state.status());
			state.setEnabled(true);
			assertEquals(MirrorStatus.paused(PausedReason.CAPTURE_FAILED), state.status());

			platform.failOpening = false;
			state.select(chrome);
			assertSame(platform.last(), state.session());
			assertEquals(MirrorStatus.Kind.LIVE, state.status().kind());
		}

		@Test
		void aWindowOfAnUnknownSourceShowsCaptureFailed() {
			MirrorState state = state(platform);
			state.select(new WindowInfo("elsewhere", 5, 0, "t", "t", "App", 100, 100));
			assertNull(state.session());
			assertEquals(MirrorStatus.paused(PausedReason.CAPTURE_FAILED), state.status());
		}
	}

	@Nested
	class Reattach {
		@Test
		void exactMatchIsSelectedFromTheFirstListingInAWorld() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome, discord, spotify);
			MirrorState state = state(platform);
			assertNull(state.selected());
			assertEquals(MirrorStatus.idle(), state.status());
			assertEquals(0, executor.pending(), "nothing is listed before a world");
			state.writeTo(config);
			assertEquals("Discord", config.selectedApp(), "not forgotten before the first world");

			firstWorldFrame(state);
			assertSame(discord, state.selected());
			assertEquals(1, state.selectedIndex());
			assertSame(discord, platform.last().window());
			assertEquals(MirrorStatus.Kind.LIVE, state.status().kind());
		}

		@Test
		void aListingBeforeTheFirstWorldNeitherReattachesNorForgets() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome);
			MirrorState state = state(platform);
			refreshNow(state); // listed while the game was starting: Discord not open yet
			assertNull(state.selected());
			state.writeTo(config);
			assertEquals("Discord", config.selectedApp(), "the saved selection is kept");
			assertEquals("#general | Builders Guild", config.selectedTitle());

			platform.windows = List.of(chrome, discord); // opened before joining the world
			firstWorldFrame(state);
			assertSame(discord, state.selected());
			assertSame(discord, platform.last().window());
		}

		@Test
		void aSavedWindowClosedBeforeTheFirstWorldIsNotReopened() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome, discord);
			MirrorState state = state(platform);
			refreshNow(state); // listed while the game was starting: Discord still open
			platform.windows = List.of(chrome); // closed before joining the world
			firstWorldFrame(state);
			assertNull(state.selected());
			assertEquals(0, platform.opened.size(), "the stale window is never opened");
			assertEquals(MirrorStatus.idle(), state.status(), "Not mirroring, not Window closed");
			assertEquals(FrameState.NO_SELECTION, state.frameState());
		}

		@Test
		void onlyTheFirstResumeListsForIt() {
			config.setSelection("Discord", "#general | Builders Guild");
			MirrorState state = state(platform);
			state.resume();
			state.resume();
			assertEquals(1, executor.pending());
			executor.runAll();
			state.tick();
			state.resume();
			assertEquals(0, executor.pending(), "no listing after the re-attach was decided");
		}

		@Test
		void withoutASavedWindowResumeListsNothing() {
			MirrorState state = state(platform);
			state.resume();
			assertEquals(0, executor.pending());
		}

		@Test
		void aNewerListingRequestedMeanwhileCountsToo() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome, discord);
			MirrorState state = state(platform);
			state.resume();
			state.refresh(); // the settings screen opened before the first listing finished
			executor.runAll();
			state.tick();
			assertSame(discord, state.selected());
			assertEquals(1, platform.opened.size());
		}

		@Test
		void anyDifferenceMeansNotMirroring() {
			platform.windows = List.of(chrome, discord, spotify);
			for (String[] saved : new String[][] {
					{"Discord", "#general | Builders Guild "},
					{"Discord", "#General | Builders Guild"},
					{"discord", "#general | Builders Guild"},
					{"Slack", "#general | Builders Guild"}}) {
				MirrorConfig savedConfig = new MirrorConfig();
				savedConfig.setSelection(saved[0], saved[1]);
				MirrorState state = new MirrorState(List.of(platform), executor, savedConfig);
				states.add(state);
				firstWorldFrame(state);
				assertNull(state.selected(), saved[0] + " / " + saved[1]);
				assertEquals(MirrorStatus.idle(), state.status());
				assertEquals(FrameState.NO_SELECTION, state.frameState());
				state.writeTo(savedConfig);
				assertNull(savedConfig.selectedApp());
				assertNull(savedConfig.selectedTitle());
			}
			assertEquals(0, platform.opened.size());
		}

		@Test
		void onlyTheFirstListingInAWorldCounts() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome);
			MirrorState state = state(platform);
			firstWorldFrame(state);
			platform.windows = List.of(chrome, discord);
			refreshNow(state);
			assertNull(state.selected());
		}

		@Test
		void theFirstOfSeveralMatchesWins() {
			WindowInfo twin = platform.window(7, "Discord", "#general | Builders Guild", 800, 600);
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome, twin, discord);
			MirrorState state = state(platform);
			firstWorldFrame(state);
			assertSame(twin, state.selected());
		}

		@Test
		void withTheToggleOffTheWindowIsSelectedButNotCaptured() {
			config.setEnabled(false);
			config.setSelection("Spotify", "Daily Mix 2");
			platform.windows = List.of(chrome, discord, spotify);
			MirrorState state = state(platform);
			firstWorldFrame(state);
			assertSame(spotify, state.selected());
			assertEquals(0, platform.opened.size());
			state.setEnabled(true);
			assertSame(spotify, platform.last().window());
		}

		@Test
		void aPickBeforeTheFirstListingWins() {
			config.setSelection("Discord", "#general | Builders Guild");
			platform.windows = List.of(chrome, discord, spotify);
			MirrorState state = state(platform);
			state.select(spotify);
			firstWorldFrame(state);
			assertSame(spotify, state.selected());
			assertEquals(1, platform.opened.size());
		}

		@Test
		void testPatternReattachesLikeAnyWindow() {
			config.setSelection("Mirror", "Test pattern");
			pattern.windows = List.of(testPattern);
			MirrorState state = state(pattern, unavailable);
			firstWorldFrame(state);
			assertSame(testPattern, state.selected());
			assertEquals(1, pattern.opened.size());
		}
	}

	@Nested
	class HoldCapture {
		@Test
		void closesTheSessionAndKeepsToggleSelectionAndWhatIsSaved() {
			MirrorState state = listedState();
			state.select(chrome);
			state.holdCapture(true);
			assertTrue(platform.last().isClosed());
			assertNull(state.session());
			assertTrue(state.isEnabled(), "the toggle stays on");
			assertSame(chrome, state.selected());
			state.writeTo(config);
			assertTrue(config.isEnabled());
			assertEquals("Google Chrome", config.selectedApp());
		}

		@Test
		void nothingOpensASessionWhileHeld() {
			config.setEnabled(false);
			MirrorState state = listedState();
			state.select(chrome);
			state.holdCapture(true);
			state.setEnabled(true); // the player turns the toggle on during the self-test
			state.select(discord);
			state.suspend();
			state.resume();
			assertEquals(0, platform.opened.size());
			assertSame(discord, state.selected());

			state.holdCapture(false);
			assertEquals(1, platform.opened.size());
			assertSame(discord, state.session().window());
		}

		@Test
		void releasingCapturesAgainOnlyWithTheToggleOn() {
			MirrorState state = listedState();
			state.select(chrome);
			state.holdCapture(true);
			state.setEnabled(false);
			state.holdCapture(false);
			assertEquals(1, platform.opened.size());
			assertNull(state.session());
			state.setEnabled(true);
			assertEquals(2, platform.opened.size());
		}

		@Test
		void holdingTwiceOrReleasingWithoutAHoldChangesNothing() {
			MirrorState state = listedState();
			state.select(chrome);
			state.holdCapture(false);
			assertEquals(1, platform.opened.size());
			state.holdCapture(true);
			state.holdCapture(true);
			state.holdCapture(false);
			assertEquals(2, platform.opened.size());
		}

		@Test
		void aStateShutDownMeanwhileStartsNothing() {
			MirrorState state = listedState();
			state.select(chrome);
			state.holdCapture(true);
			state.shutdown();
			state.holdCapture(false);
			assertEquals(1, platform.opened.size());
		}
	}

	@Nested
	class AspectAndGeometry {
		private final MirrorGeometry hd = new MirrorGeometry(1920, 1080, 1f);

		@Test
		void sixteenByNineUntilAWindowIsPicked() {
			assertEquals(Aspect.DEFAULT, listedState().sourceAspect());
		}

		@Test
		void followsTheListedSizeThenTheSessionSize() {
			WindowInfo classic = platform.window(8, "Paint", "untitled - Paint", 1600, 1200);
			platform.windows = List.of(classic);
			MirrorState state = state(platform);
			refreshNow(state);
			state.select(classic);
			assertEquals(new Aspect(4, 3), state.sourceAspect());
			platform.last().live(1000, 1000, 30);
			state.tick();
			assertEquals(new Aspect(1, 1), state.sourceAspect());
		}

		@Test
		void keptAfterTheWindowClosesAndWhenTheSizeIsUnknown() {
			WindowInfo square = platform.window(8, "App", "square", 900, 900);
			WindowInfo unknown = platform.window(9, "App", "unknown", 0, 0);
			platform.windows = List.of(square, unknown);
			MirrorState state = state(platform);
			refreshNow(state);
			state.select(square);
			platform.last().set(SessionStatus.Kind.CLOSED);
			state.tick();
			assertEquals(new Aspect(1, 1), state.sourceAspect());
			state.select(unknown);
			state.tick(); // starting, size 0 x 0
			assertEquals(new Aspect(1, 1), state.sourceAspect());
		}

		@Test
		void mirrorRectIsTheDefaultUntilMovedAndAfterReset() {
			MirrorState state = listedState();
			assertEquals(new IntRect(24, 24, 640, 360), state.mirrorRect(hd));
			state.setMirrorRect(hd, new IntRect(100, 200, 800, 450));
			assertEquals(new IntRect(100, 200, 800, 450), state.mirrorRect(hd));
			state.resetMirrorRect();
			assertEquals(new IntRect(24, 24, 640, 360), state.mirrorRect(hd));
		}

		@Test
		void mirrorRectFollowsTheSourceShapeKeepingTopLeftAndWidth() {
			WindowInfo classic = platform.window(8, "Paint", "untitled - Paint", 1600, 1200);
			platform.windows = List.of(classic);
			MirrorState state = state(platform);
			refreshNow(state);
			state.setMirrorRect(hd, new IntRect(100, 700, 640, 360));
			state.select(classic);
			assertEquals(new IntRect(100, 600, 640, 480), state.mirrorRect(hd));
		}

		@Test
		void mirrorRectFromTheConfigMapsToTheScreen() {
			config.setMirror(new RectFractions(0.25, 0.25, 0.5));
			MirrorState state = listedState();
			assertEquals(new IntRect(480, 270, 960, 540), state.mirrorRect(hd));
			assertEquals(new IntRect(640, 360, 1280, 720), state.mirrorRect(new MirrorGeometry(2560, 1440, 1.25f)));
		}
	}

	@Nested
	class Persistence {
		@Test
		void startsFromTheConfig() {
			config.setEnabled(false);
			config.setOpacity(35);
			MirrorState state = state(platform);
			assertFalse(state.isEnabled());
			assertEquals(35, state.opacity());
		}

		@Test
		void writeToCopiesWhatIsSaved() {
			MirrorGeometry hd = new MirrorGeometry(1920, 1080, 1f);
			MirrorState state = listedState();
			state.select(chrome);
			state.setOpacity(60);
			state.setEnabled(false);
			state.setMirrorRect(hd, new IntRect(480, 270, 960, 540));
			state.writeTo(config);
			assertFalse(config.isEnabled());
			assertEquals(60, config.opacity());
			assertEquals(new RectFractions(0.25, 0.25, 0.5), config.mirror());
			assertEquals("Google Chrome", config.selectedApp());
			assertEquals("Lofi beats to build to - Google Chrome", config.selectedTitle());

			state.resetMirrorRect();
			state.deselect();
			state.writeTo(config);
			assertNull(config.mirror());
			assertNull(config.selectedApp());
			assertNull(config.selectedTitle());
		}

		@Test
		void aClosedWindowIsNotSaved() {
			config.setSelection("Google Chrome", "Lofi beats to build to - Google Chrome");
			MirrorState state = listedState();
			firstWorldFrame(state);
			platform.last().set(SessionStatus.Kind.CLOSED);
			state.tick();
			state.writeTo(config);
			assertNull(config.selectedApp());
		}

		@Test
		void opacityIsClamped() {
			MirrorState state = state(platform);
			state.setOpacity(3);
			assertEquals(10, state.opacity());
			state.setOpacity(250);
			assertEquals(100, state.opacity());
		}
	}

	@Nested
	class Shutdown {
		@Test
		void closesTheSessionAndStartsNothingAfterwards() {
			MirrorState state = listedState();
			state.select(chrome);
			state.shutdown();
			assertTrue(platform.last().isClosed());
			assertNull(state.session());
			state.writeTo(config);
			assertEquals("Google Chrome", config.selectedApp(), "the selection is still saved");

			state.refresh();
			assertEquals(0, executor.pending());
			state.setEnabled(false);
			state.setEnabled(true);
			state.select(discord);
			state.tick();
			assertEquals(1, platform.opened.size());
			assertNull(state.session());
		}
	}
}
