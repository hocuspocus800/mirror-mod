package dev.mirrormod.mirror.selftest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A running {@link TestWindowMain} process: started with a given Java executable and class path, watched through its
 * standard output, told to minimize or restore through its standard input, and ended by closing that input (or
 * killed if it does not go). Minecraft-free.
 */
public final class TestWindowProcess implements AutoCloseable {
	private static final int KEPT_LINES = 40;

	private final Process process;
	private final String token;
	private final CountDownLatch ready = new CountDownLatch(1);
	private final Deque<String> lines = new ArrayDeque<>();
	private final List<String> info = new ArrayList<>();
	private final OutputStream commands;

	private TestWindowProcess(Process process, String token) {
		this.process = process;
		this.token = token;
		this.commands = process.getOutputStream();
		Thread reader = new Thread(this::readOutput, "Mirror test window output");
		reader.setDaemon(true);
		reader.start();
	}

	/**
	 * Starts {@code java [jvmArgs] -cp classpath TestWindowMain token seconds x y width height} and returns at once.
	 *
	 * @param java        the {@code java} (or {@code javaw}) executable to run
	 * @param classpath   a class path holding {@link TestWindowMain} and the {@code pattern} package
	 * @param jvmArgs     extra JVM options, e.g. {@code -Dsun.java2d.d3d=false}
	 * @param environment extra environment variables on top of this process's own
	 */
	public static TestWindowProcess start(Path java, String classpath, List<String> jvmArgs,
			Map<String, String> environment, String token, int seconds, int x, int y, int width, int height)
			throws IOException {
		List<String> command = new ArrayList<>();
		command.add(java.toString());
		command.add("-Djava.awt.headless=false");
		command.addAll(jvmArgs);
		command.add("-cp");
		command.add(classpath);
		command.add(TestWindowMain.class.getName());
		command.add(token);
		command.add(Integer.toString(seconds));
		command.add(Integer.toString(x));
		command.add(Integer.toString(y));
		command.add(Integer.toString(width));
		command.add(Integer.toString(height));
		ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
		builder.environment().putAll(environment);
		Process process = builder.start();
		return new TestWindowProcess(process, token);
	}

	/** The window title the test window uses. */
	public String title() {
		return TestWindowMain.TITLE_PREFIX + token;
	}

	/** Waits until the window reported its first frame on screen; false on timeout or if the process ended first. */
	public boolean awaitReady(Duration timeout) throws InterruptedException {
		long deadline = System.nanoTime() + timeout.toNanos();
		while (System.nanoTime() < deadline) {
			if (ready.await(50, TimeUnit.MILLISECONDS)) {
				return true;
			}
			if (!process.isAlive()) {
				return ready.getCount() == 0;
			}
		}
		return false;
	}

	/** The {@code INFO} lines printed so far (without the prefix), e.g. the pattern size and the drawing pipeline. */
	public synchronized List<String> infoLines() {
		return List.copyOf(info);
	}

	/** The last lines of output, for a failure report. */
	public synchronized String recentOutput() {
		return String.join(" | ", lines);
	}

	/** Sends {@link TestWindowMain#MINIMIZE} or {@link TestWindowMain#RESTORE}. */
	public void send(String command) throws IOException {
		commands.write((command + "\n").getBytes(StandardCharsets.UTF_8));
		commands.flush();
	}

	/** Closes the window's standard input (it exits on end of input) and waits; true if it exited within the time. */
	public boolean end(Duration timeout) throws InterruptedException {
		try {
			commands.close();
		} catch (IOException e) {
			// Already gone.
		}
		return process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
	}

	public boolean isAlive() {
		return process.isAlive();
	}

	/** Kills the process if it still runs. Idempotent. */
	@Override
	public void close() {
		try {
			commands.close();
		} catch (IOException e) {
			// Already gone.
		}
		if (process.isAlive()) {
			process.destroy();
			try {
				if (!process.waitFor(2, TimeUnit.SECONDS)) {
					process.destroyForcibly();
				}
			} catch (InterruptedException e) {
				process.destroyForcibly();
				Thread.currentThread().interrupt();
			}
		}
	}

	private void readOutput() {
		try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			for (String line; (line = in.readLine()) != null; ) {
				record(line);
			}
		} catch (IOException e) {
			// The process ended.
		}
	}

	private synchronized void record(String line) {
		lines.addLast(line);
		if (lines.size() > KEPT_LINES) {
			lines.removeFirst();
		}
		if (line.startsWith(TestWindowMain.INFO + " ")) {
			info.add(line.substring(TestWindowMain.INFO.length() + 1));
		} else if (line.equals(TestWindowMain.READY + " " + token)) {
			ready.countDown();
		}
	}
}
