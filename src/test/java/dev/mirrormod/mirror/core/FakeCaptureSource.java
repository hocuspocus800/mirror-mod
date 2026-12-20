package dev.mirrormod.mirror.core;

import java.util.ArrayList;
import java.util.List;

import dev.mirrormod.mirror.capture.CaptureSession;
import dev.mirrormod.mirror.capture.CaptureSettings;
import dev.mirrormod.mirror.capture.CaptureSource;
import dev.mirrormod.mirror.capture.WindowInfo;

/** A scripted {@link CaptureSource}: lists whatever {@link #windows} holds and records every session it opens. */
final class FakeCaptureSource implements CaptureSource {
	private final String id;
	private final boolean available;
	volatile List<WindowInfo> windows = List.of();
	volatile boolean failListing;
	boolean failOpening;
	final List<FakeCaptureSession> opened = new ArrayList<>();
	final List<CaptureSettings> openedWith = new ArrayList<>();
	volatile Thread listedOn;
	volatile int listCalls;

	FakeCaptureSource(String id, boolean available) {
		this.id = id;
		this.available = available;
	}

	/** A window of this source, {@code width x height} physical pixels. */
	WindowInfo window(long handle, String app, String title, int width, int height) {
		return new WindowInfo(id, handle, 100 + handle, title, title, app, width, height);
	}

	@Override
	public String id() {
		return id;
	}

	@Override
	public boolean isAvailable() {
		return available;
	}

	@Override
	public String describe() {
		return "fake " + id;
	}

	@Override
	public List<WindowInfo> listWindows() {
		listCalls++;
		listedOn = Thread.currentThread();
		if (failListing) {
			throw new IllegalStateException("listing failed");
		}
		return windows;
	}

	@Override
	public CaptureSession open(WindowInfo window, CaptureSettings settings) {
		if (failOpening) {
			throw new IllegalStateException("open failed");
		}
		FakeCaptureSession session = new FakeCaptureSession(window);
		opened.add(session);
		openedWith.add(settings);
		return session;
	}

	/** The most recently opened session. */
	FakeCaptureSession last() {
		return opened.get(opened.size() - 1);
	}

	/** Sessions that were opened and are still open. */
	long openCount() {
		return opened.stream().filter(session -> !session.isClosed()).count();
	}
}
