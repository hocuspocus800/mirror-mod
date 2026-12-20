package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class PanelWarmupTest {
	@Test
	void paintsOnAWorkerThreadAtTheScalesInUse() throws Exception {
		// At client start it runs on the daemon worker, not on the thread that later paints the panel.
		long nanos = CompletableFuture.supplyAsync(() -> PanelWarmup.run(1f)).get(30, TimeUnit.SECONDS);
		assertTrue(nanos > 0);
		assertTrue(PanelWarmup.run(480 / 623f) > 0, "the shrunk scale of the default 854 x 480 window");
		assertTrue(PanelWarmup.run(2f) > 0);
	}
}
