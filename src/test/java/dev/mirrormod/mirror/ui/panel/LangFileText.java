package dev.mirrormod.mirror.ui.panel;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.IllegalFormatException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

/**
 * {@link UiText} for tests and {@link PaintBenchmark}: reads {@code assets/mirror/lang/en_us.json} from the
 * classpath and formats like {@code I18n.get} ({@code String.format(Locale.ROOT, value, args)}, the key itself when
 * missing, "Format error: " plus the value when the arguments do not fit).
 */
public final class LangFileText implements UiText {
	public static final String RESOURCE = "/assets/mirror/lang/en_us.json";

	private final Map<String, String> values;

	private LangFileText(Map<String, String> values) {
		this.values = values;
	}

	public static LangFileText load() {
		try (InputStream in = LangFileText.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				throw new IllegalStateException("Missing " + RESOURCE);
			}
			try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				Map<String, String> map = new Gson().fromJson(r, new TypeToken<LinkedHashMap<String, String>>() {
				}.getType());
				return new LangFileText(Map.copyOf(map));
			}
		} catch (IOException e) {
			throw new IllegalStateException("Cannot read " + RESOURCE, e);
		}
	}

	/** Every key and its raw (unformatted) value. */
	public Map<String, String> values() {
		return values;
	}

	@Override
	public String get(String key, Object... args) {
		String value = values.getOrDefault(key, key);
		try {
			return String.format(Locale.ROOT, value, args);
		} catch (IllegalFormatException e) {
			return "Format error: " + value;
		}
	}
}
