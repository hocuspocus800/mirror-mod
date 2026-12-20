package dev.mirrormod.mirror.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/** An {@link Executor} that only queues; the test decides when, and in which order, tasks run. */
final class ManualExecutor implements Executor {
	private final List<Runnable> queue = new ArrayList<>();

	@Override
	public void execute(Runnable task) {
		queue.add(task);
	}

	int pending() {
		return queue.size();
	}

	/** Runs the task submitted {@code index}-th among those still queued (0 = oldest). */
	void run(int index) {
		queue.remove(index).run();
	}

	void runAll() {
		while (!queue.isEmpty()) {
			run(0);
		}
	}
}
