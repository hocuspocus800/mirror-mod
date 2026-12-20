package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FrameIntervalsTest {
	private static final long MS = 1_000_000L;

	@Test
	void noIntervalBeforeTheSecondFrame() {
		FrameIntervals intervals = new FrameIntervals(8);
		assertTrue(Double.isNaN(intervals.percentileMillis(50)));
		intervals.mark(100 * MS);
		assertTrue(Double.isNaN(intervals.percentileMillis(50)));
		intervals.mark(133 * MS);
		assertEquals(33.0, intervals.percentileMillis(50), 1e-9);
	}

	@Test
	void percentilesUseNearestRank() {
		FrameIntervals intervals = new FrameIntervals(64);
		long t = 0;
		intervals.mark(t);
		// The uneven pacing of a 15.6 ms timer: 31.25 and 46.875 ms alternating, plus one 60 ms hiccup.
		for (int i = 0; i < 19; i++) {
			t += (i % 2 == 0 ? 31_250_000L : 46_875_000L);
			intervals.mark(t);
		}
		t += 60 * MS;
		intervals.mark(t);
		assertEquals(31.25, intervals.percentileMillis(50), 1e-9); // 10 of 20 are 31.25
		assertEquals(46.875, intervals.percentileMillis(95), 1e-9); // rank 19 of 20
		assertEquals(60.0, intervals.percentileMillis(100), 1e-9);
		assertEquals(31.25, intervals.percentileMillis(0), 1e-9);
	}

	@Test
	void aGapStartsANewRun() {
		FrameIntervals intervals = new FrameIntervals(8);
		intervals.mark(0);
		intervals.mark(33 * MS);
		intervals.gap(); // minimized for ten seconds
		intervals.mark(10_033 * MS);
		intervals.mark(10_066 * MS);
		assertEquals(33.0, intervals.percentileMillis(100), 1e-9);
	}

	@Test
	void keepsOnlyTheNewestIntervals() {
		FrameIntervals intervals = new FrameIntervals(4);
		long t = 0;
		intervals.mark(t);
		for (int i = 0; i < 4; i++) {
			intervals.mark(t += 100 * MS);
		}
		for (int i = 0; i < 4; i++) {
			intervals.mark(t += 10 * MS);
		}
		assertEquals(10.0, intervals.percentileMillis(100), 1e-9);
	}
}
