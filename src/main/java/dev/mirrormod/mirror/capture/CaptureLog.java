package dev.mirrormod.mirror.capture;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The mod's "Mirror" SLF4J logger (the game provides SLF4J) for the Minecraft-free capture code, plus once-per-kind
 * warnings so a failure repeating at 30 Hz is logged a single time. Never log window titles above debug level.
 */
public final class CaptureLog {
	public static final Logger LOG = LoggerFactory.getLogger("Mirror");

	private final Set<String> seen = ConcurrentHashMap.newKeySet();

	/** Logs at WARN the first time {@code kind} is reported to this instance; later reports of it are dropped. */
	public void warnOnce(String kind, String message, Throwable error) {
		if (seen.add(kind)) {
			if (error != null) {
				LOG.warn(message, error);
			} else {
				LOG.warn(message);
			}
		}
	}
}
