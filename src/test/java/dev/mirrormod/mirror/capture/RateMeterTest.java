package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateMeterTest {
	private static final long SECOND = 1_000_000_000L;
	/** Frame intervals rounded up, so n of them span at least a second. */
	private static final long AT_30 = Math.ceilDiv(SECOND, 30);
	private static final long AT_60 = Math.ceilDiv(SECOND, 60);

	@Test
	void isNanBeforeTheFirstWindowCloses() {
		RateMeter meter = new RateMeter(SECOND);
		assertTrue(Double.isNaN(meter.rate()));
		for (int i = 0; i < 30; i++) {
			meter.mark(1000 + i * AT_30); // 29 intervals: still short of one second
		}
		assertTrue(Double.isNaN(meter.rate()));
	}

	@Test
	void measuresASteadyStreamExactly() {
		RateMeter meter = new RateMeter(SECOND);
		long interval = AT_30;
		for (int i = 0; i <= 30; i++) {
			meter.mark(5 * SECOND + i * interval);
		}
		assertEquals(30.0, meter.rate(), 0.01);
		for (int i = 31; i <= 90; i++) {
			meter.mark(5 * SECOND + i * interval);
		}
		assertEquals(30.0, meter.rate(), 0.01);
	}

	@Test
	void followsRateChangesWindowByWindow() {
		RateMeter meter = new RateMeter(SECOND);
		long t = 0;
		meter.mark(t);
		for (int i = 0; i < 60; i++) {
			meter.mark(t += AT_60);
		}
		assertEquals(60.0, meter.rate(), 0.01);
		for (int i = 0; i < 10; i++) {
			meter.mark(t += SECOND / 10);
		}
		assertEquals(10.0, meter.rate(), 0.01);
	}

	@Test
	void resetForgetsTheRateAndTheGap() {
		RateMeter meter = new RateMeter(SECOND);
		long t = 0;
		for (int i = 0; i <= 30; i++) {
			meter.mark(t = i * AT_30);
		}
		assertEquals(30.0, meter.rate(), 0.01);
		meter.reset();
		assertTrue(Double.isNaN(meter.rate()));
		// Resume ten seconds later: the pause is not counted.
		t += 10 * SECOND;
		for (int i = 0; i <= 30; i++) {
			meter.mark(t + i * AT_30);
		}
		assertEquals(30.0, meter.rate(), 0.01);
	}

	@Test
	void rejectsNonPositiveWindows() {
		assertThrows(IllegalArgumentException.class, () -> new RateMeter(0));
	}
}
