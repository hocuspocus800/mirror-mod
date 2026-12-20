package dev.mirrormod.mirror.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class FrameExchangeTest {
	private static Frame publish(FrameExchange exchange, long sequence) {
		Frame frame = exchange.acquire();
		assertNotNull(frame);
		frame.prepare(1, 1, 1, 1);
		frame.stamp(sequence, 0);
		exchange.publish(frame);
		return frame;
	}

	@Test
	void nothingToTakeAtFirst() {
		assertNull(new FrameExchange().takeNewest());
	}

	@Test
	void theNewestFrameWinsAndIsTakenOnce() {
		FrameExchange exchange = new FrameExchange();
		publish(exchange, 1);
		publish(exchange, 2);
		Frame newest = publish(exchange, 3);
		Frame taken = exchange.takeNewest();
		assertSame(newest, taken);
		assertEquals(3, taken.sequence());
		assertNull(exchange.takeNewest(), "a frame is handed out only once");
		exchange.release(taken);
	}

	@Test
	void producerNeverGetsTheFrameTheConsumerHolds() {
		FrameExchange exchange = new FrameExchange();
		publish(exchange, 1);
		Frame held = exchange.takeNewest();
		for (int i = 2; i < 50; i++) {
			Frame next = exchange.acquire();
			assertNotNull(next, "with one frame held there is always a free one");
			assertNotSame(held, next);
			next.stamp(i, 0);
			exchange.publish(next);
		}
		assertEquals(49, exchange.takeNewest().sequence());
	}

	@Test
	void producerSkipsWhenTheConsumerHoldsEverythingElse() {
		FrameExchange exchange = new FrameExchange();
		publish(exchange, 1);
		Frame a = exchange.takeNewest();
		publish(exchange, 2);
		Frame b = exchange.takeNewest();
		publish(exchange, 3); // pending, not taken
		assertNull(exchange.acquire(), "held, held, pending: nothing free");
		exchange.release(a);
		assertNotNull(exchange.acquire());
		exchange.release(b);
	}

	@Test
	void anAbandonedFrameIsFreeAgain() {
		FrameExchange exchange = new FrameExchange();
		Set<Frame> seen = new HashSet<>();
		for (int i = 0; i < FrameExchange.POOL_SIZE; i++) {
			Frame f = exchange.acquire();
			seen.add(f);
			exchange.abandon(f);
		}
		assertEquals(1, seen.size(), "the same first frame comes back each time");
		assertNull(exchange.takeNewest());
	}

	@Test
	void rejectsMisuse() {
		FrameExchange exchange = new FrameExchange();
		Frame foreign = new Frame(4);
		assertThrows(IllegalArgumentException.class, () -> exchange.release(foreign));
		Frame published = publish(exchange, 1);
		assertThrows(IllegalStateException.class, () -> exchange.release(published), "pending, not held");
		assertThrows(IllegalStateException.class, () -> exchange.publish(published), "not acquired");
		Frame held = exchange.takeNewest();
		exchange.release(held);
		assertThrows(IllegalStateException.class, () -> exchange.release(held), "released twice");
		assertThrows(IllegalStateException.class, () -> exchange.abandon(held), "not being written");
	}

	/**
	 * A producer and a consumer thread hammer the exchange. The producer writes a frame's sequence into its buffer; the
	 * consumer checks the buffer still holds its frame's sequence after a while: it would change if the producer ever
	 * wrote a frame the consumer holds.
	 */
	@Test
	void producerAndConsumerNeverShareAFrame() throws Exception {
		FrameExchange exchange = new FrameExchange();
		AtomicBoolean stop = new AtomicBoolean();
		AtomicReference<String> problem = new AtomicReference<>();
		Thread producer = new Thread(() -> {
			long sequence = 0;
			while (!stop.get()) {
				Frame frame = exchange.acquire();
				if (frame == null) {
					problem.compareAndSet(null, "no free frame although the consumer holds at most one");
					return;
				}
				frame.prepare(16, 16, 16, 16);
				sequence++;
				for (int i = 0; i < 16 * 16; i++) {
					frame.rgba().putInt(i * 4, (int) sequence);
				}
				frame.stamp(sequence, System.nanoTime());
				exchange.publish(frame);
			}
		});
		producer.start();
		long taken = 0;
		long lastSequence = 0;
		long end = System.nanoTime() + 300_000_000L;
		while (System.nanoTime() < end && problem.get() == null) {
			Frame frame = exchange.takeNewest();
			if (frame == null) {
				Thread.onSpinWait();
				continue;
			}
			taken++;
			long sequence = frame.sequence();
			if (sequence <= lastSequence) {
				problem.compareAndSet(null, "sequence went back from " + lastSequence + " to " + sequence);
			}
			lastSequence = sequence;
			for (int round = 0; round < 3; round++) {
				for (int i = 0; i < 16 * 16; i++) {
					if (frame.rgba().getInt(i * 4) != (int) sequence) {
						problem.compareAndSet(null, "a held frame was overwritten");
					}
				}
				Thread.yield();
			}
			exchange.release(frame);
		}
		stop.set(true);
		producer.join(2000);
		assertNull(problem.get(), problem.get());
		assertTrue(taken > 10, "took " + taken + " frames");
	}
}
