package dev.mirrormod.mirror.selftest;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferStrategy;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import dev.mirrormod.mirror.pattern.TestPattern;

/**
 * The self-test's test window: a separate process (started by {@link TestWindowProcess} on the game's own Java
 * runtime, so AWT never loads inside the game) that shows the test pattern with its counter advancing at 30 fps.
 * Uses AWT and the {@code pattern} package only: no Minecraft, no JNA.
 *
 * <p>Arguments: {@code <token> [seconds [x y width height]]}; defaults 60 s, at (40, 40), client area 640 x 360
 * (logical pixels; on a scaled display the pattern is drawn at the physical size, one pattern pixel per screen pixel).
 * The window is titled {@code "Mirror self-test <token>"}, is a normal decorated frame and never takes keyboard
 * focus.
 *
 * <p>Protocol on standard output: {@code INFO ...} lines, then {@code READY <token>} once the first frame is on screen.
 * On standard input: {@code minimize} and {@code restore} lines; end of input (the parent closed it or died) exits.
 * It also exits by itself after the given time and when closed.
 */
public final class TestWindowMain {
	public static final String TITLE_PREFIX = "Mirror self-test ";
	public static final String READY = "READY";
	public static final String INFO = "INFO";
	public static final String MINIMIZE = "minimize";
	public static final String RESTORE = "restore";

	private static final long FRAME_NANOS = 1_000_000_000L / 30;

	private final Frame frame;
	private final Canvas canvas;
	private final String token;
	private TestPattern pattern;
	private long counter;
	private boolean announced;

	private TestWindowMain(String token, int x, int y, int width, int height) {
		this.token = token;
		frame = new Frame(TITLE_PREFIX + token);
		frame.setFocusableWindowState(false);
		frame.setAutoRequestFocus(false);
		frame.setResizable(false);
		frame.setIconImage(neutralIcon());
		frame.setBackground(Color.DARK_GRAY);
		canvas = new Canvas();
		canvas.setPreferredSize(new Dimension(width, height));
		canvas.setIgnoreRepaint(true);
		frame.add(canvas);
		frame.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				System.exit(0);
			}
		});
		frame.pack();
		frame.setLocation(x, y);
	}

	public static void main(String[] args) {
		if (args.length != 1 && args.length != 2 && args.length != 6) {
			System.err.println("usage: TestWindowMain <token> [seconds [x y width height]]");
			System.exit(2);
		}
		String token = args[0];
		int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 60;
		int x = args.length > 2 ? Integer.parseInt(args[2]) : 40;
		int y = args.length > 2 ? Integer.parseInt(args[3]) : 40;
		int width = args.length > 2 ? Integer.parseInt(args[4]) : 640;
		int height = args.length > 2 ? Integer.parseInt(args[5]) : 360;

		exitAfter(seconds);
		TestWindowMain window = new TestWindowMain(token, x, y, width, height);
		watchStandardInput(window);
		ScheduledExecutorService renderer = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "test window render");
			t.setDaemon(true);
			return t;
		});
		window.frame.setVisible(true);
		window.canvas.createBufferStrategy(2);
		renderer.scheduleAtFixedRate(window::renderSafely, 0, FRAME_NANOS, TimeUnit.NANOSECONDS);
	}

	/** Ends the process after {@code seconds} on a thread of its own, so a stuck renderer cannot keep it alive. */
	private static void exitAfter(int seconds) {
		Thread timer = new Thread(() -> {
			try {
				Thread.sleep(seconds * 1000L);
			} catch (InterruptedException e) {
				// Exit now.
			}
			System.exit(0);
		}, "test window timeout");
		timer.setDaemon(true);
		timer.start();
	}

	/** Reads commands on a daemon thread; end of input means the parent is gone. */
	private static void watchStandardInput(TestWindowMain window) {
		Thread reader = new Thread(() -> {
			try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
				for (String line; (line = in.readLine()) != null; ) {
					switch (line.strip()) {
						case MINIMIZE -> EventQueue.invokeLater(() -> window.frame.setExtendedState(Frame.ICONIFIED));
						case RESTORE -> EventQueue.invokeLater(() -> window.frame.setExtendedState(Frame.NORMAL));
						default -> System.err.println("unknown command: " + line);
					}
				}
			} catch (IOException e) {
				// Treat a broken pipe like end of input.
			}
			System.exit(0);
		}, "test window stdin");
		reader.setDaemon(true);
		reader.start();
	}

	private void renderSafely() {
		try {
			render();
		} catch (Throwable t) {
			// A lost or not yet ready buffer strategy, or worse: draw the next frame instead. Anything escaping here
			// would cancel the periodic task and freeze the counter.
			System.err.println("render: " + t);
		}
	}

	/** Draws one frame at the canvas's physical pixel size, one pattern pixel per device pixel. */
	private void render() {
		if (!canvas.isDisplayable() || canvas.getWidth() <= 0 || canvas.getHeight() <= 0
				|| (frame.getExtendedState() & Frame.ICONIFIED) != 0) {
			return; // nothing to draw while minimized (the counter pauses too)
		}
		BufferStrategy strategy = canvas.getBufferStrategy();
		do {
			do {
				Graphics2D g = (Graphics2D) strategy.getDrawGraphics();
				try {
					AffineTransform scale = g.getTransform();
					int width = (int) Math.round(canvas.getWidth() * scale.getScaleX());
					int height = (int) Math.round(canvas.getHeight() * scale.getScaleY());
					if (pattern == null || pattern.width() != width || pattern.height() != height) {
						pattern = new TestPattern(width, height);
						info(String.format(Locale.ROOT, "pattern %d x %d scale %.2f pipeline %s", width, height,
								scale.getScaleX(), canvas.getGraphicsConfiguration().getClass().getSimpleName()));
					}
					pattern.render(counter);
					g.setTransform(AffineTransform.getTranslateInstance(scale.getTranslateX(), scale.getTranslateY()));
					g.drawImage(pattern.image(), 0, 0, null);
				} finally {
					g.dispose();
				}
			} while (strategy.contentsRestored());
			strategy.show();
		} while (strategy.contentsLost());
		Toolkit.getDefaultToolkit().sync();
		counter++;
		if (!announced && frame.isShowing()) {
			announced = true;
			System.out.println(READY + " " + token);
			System.out.flush();
		}
	}

	private static void info(String message) {
		System.out.println(INFO + " " + message);
		System.out.flush();
	}

	/** A plain grey icon, so the title bar shows nothing that looks like a quadrant colour. */
	private static BufferedImage neutralIcon() {
		BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = icon.createGraphics();
		g.setColor(Color.GRAY);
		g.fillRect(0, 0, 16, 16);
		g.dispose();
		return icon;
	}
}
