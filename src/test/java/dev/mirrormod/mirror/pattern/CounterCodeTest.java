package dev.mirrormod.mirror.pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

class CounterCodeTest {
	@Test
	void roundTripsEverySixteenBitValue() {
		for (int value = 0; value <= 0xFFFF; value++) {
			assertEquals(OptionalInt.of(value), CounterCode.decode(CounterCode.encode(value)), "value " + value);
		}
	}

	@Test
	void encodesTheCounterModulo65536() {
		assertEquals(OptionalInt.of(0), CounterCode.decode(CounterCode.encode(65536)));
		assertEquals(OptionalInt.of(99_999 & 0xFFFF), CounterCode.decode(CounterCode.encode(99_999)));
	}

	@Test
	void startsWithAWhiteAndABlackReferenceCell() {
		boolean[] cells = CounterCode.encode(12345);
		assertEquals(CounterCode.CELLS, cells.length);
		assertTrue(cells[0]);
		assertFalse(cells[1]);
	}

	@Test
	void anySingleFlippedCellIsRejected() {
		for (int value : new int[] {0, 1, 0x00FF, 0x1234, 0xFFFF}) {
			for (int cell = 0; cell < CounterCode.CELLS; cell++) {
				boolean[] cells = CounterCode.encode(value);
				cells[cell] = !cells[cell];
				assertTrue(CounterCode.decode(cells).isEmpty(), "value " + value + ", cell " + cell);
			}
		}
	}

	@Test
	void uniformStripsAreNotValid() {
		boolean[] black = new boolean[CounterCode.CELLS];
		boolean[] white = new boolean[CounterCode.CELLS];
		Arrays.fill(white, true);
		assertTrue(CounterCode.decode(black).isEmpty());
		assertTrue(CounterCode.decode(white).isEmpty());
		// With the reference cells right but the rest uniform, the check still fails.
		white[1] = false;
		black[0] = true;
		assertTrue(CounterCode.decode(white).isEmpty());
		assertTrue(CounterCode.decode(black).isEmpty());
		assertTrue(CounterCode.decode(new boolean[5]).isEmpty());
	}
}
