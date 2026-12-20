package dev.mirrormod.mirror.pattern;

import java.util.OptionalInt;

/**
 * The counter strip's code: {@value #CELLS} black or white cells. Cell 0 is always white and cell 1 always black
 * (reference levels for the reader), then 16 bits of {@code counter mod 65536} most significant first, then a 4-bit
 * check (the XOR of the four nibbles, XOR {@code 1010}) so an all-black or all-white strip never reads as valid.
 */
public final class CounterCode {
	public static final int CELLS = 22;
	static final int DATA_BITS = 16;
	static final int CHECK_BITS = 4;
	static final int FIRST_DATA_CELL = 2;

	private CounterCode() {
	}

	/** The cells for {@code counter}: {@code true} = white. */
	public static boolean[] encode(long counter) {
		int value = (int) (counter & 0xFFFF);
		boolean[] cells = new boolean[CELLS];
		cells[0] = true;
		cells[1] = false;
		for (int b = 0; b < DATA_BITS; b++) {
			cells[FIRST_DATA_CELL + b] = ((value >>> (DATA_BITS - 1 - b)) & 1) != 0;
		}
		int check = check(value);
		for (int b = 0; b < CHECK_BITS; b++) {
			cells[FIRST_DATA_CELL + DATA_BITS + b] = ((check >>> (CHECK_BITS - 1 - b)) & 1) != 0;
		}
		return cells;
	}

	/** The 16-bit value, or empty when the reference cells or the check do not match. */
	public static OptionalInt decode(boolean[] cells) {
		if (cells.length != CELLS || !cells[0] || cells[1]) {
			return OptionalInt.empty();
		}
		int value = 0;
		for (int b = 0; b < DATA_BITS; b++) {
			value = (value << 1) | (cells[FIRST_DATA_CELL + b] ? 1 : 0);
		}
		int check = 0;
		for (int b = 0; b < CHECK_BITS; b++) {
			check = (check << 1) | (cells[FIRST_DATA_CELL + DATA_BITS + b] ? 1 : 0);
		}
		return check == check(value) ? OptionalInt.of(value) : OptionalInt.empty();
	}

	static int check(int value) {
		return ((value ^ (value >>> 4) ^ (value >>> 8) ^ (value >>> 12)) & 0xF) ^ 0b1010;
	}
}
