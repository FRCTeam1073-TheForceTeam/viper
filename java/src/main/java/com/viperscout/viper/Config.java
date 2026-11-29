package com.viperscout.viper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads local.conf the same way pm/db.pm getConfig does:
 * lines of the form KEY="value" or KEY=value (uppercase keys).
 */
public final class Config {
	private static final Pattern LINE = Pattern.compile("^([A-Z_]+)\\s*=\\s*\"?([^\"\\r\\n]+)\"?$", Pattern.MULTILINE);
	private static final String DEFAULT_PATH = "/etc/viper/local.conf";

	private final Map<String, String> values;

	public Config(Map<String, String> values) {
		this.values = Map.copyOf(values);
	}

	/** Parse config text. Later duplicates win, as in Perl. */
	public static Config parse(String text) {
		Map<String, String> map = new HashMap<>();
		Matcher m = LINE.matcher(text);
		while (m.find()) {
			map.put(m.group(1), m.group(2));
		}
		return new Config(map);
	}

	/** Load from VIPER_CONF env var, a JVM property, or /etc/viper/local.conf. */
	public static Config load() throws IOException {
		String path = System.getProperty("viper.conf", System.getenv().getOrDefault("VIPER_CONF", DEFAULT_PATH));
		return parse(Files.readString(Path.of(path)));
	}

	public String get(String key) {
		return values.get(key);
	}

	public String getOrDefault(String key, String fallback) {
		String v = values.get(key);
		return v == null ? fallback : v;
	}

	/** True when all five MYSQL_* keys are set (same rule as db.pm dbConnection). */
	public boolean hasMysql() {
		return notEmpty("MYSQL_HOST") && notEmpty("MYSQL_PORT") && notEmpty("MYSQL_DATABASE")
			&& notEmpty("MYSQL_USER") && notEmpty("MYSQL_PASSWORD");
	}

	private boolean notEmpty(String key) {
		String v = values.get(key);
		return v != null && !v.isEmpty();
	}

	/** Port of db.pm getSite. httpHost is the request Host header (may be null). */
	public String getSite(String httpHost, String viperDbSiteEnv) {
		String site = get("DB_SITE_NAME");
		if (site == null || site.isEmpty()) {
			site = get("APACHE_SITE_NAME");
		}
		if (site == null || site.isEmpty()) {
			site = "webscout";
		}
		if (site.equals("*")) {
			if (httpHost != null) {
				String host = httpHost.replaceAll("(?i)^www\\.", "");
				Matcher m = Pattern.compile("^([A-Za-z0-9\\-]+)\\.").matcher(host);
				if (m.find()) {
					site = m.group(1).toLowerCase();
				}
			} else if (viperDbSiteEnv != null) {
				site = viperDbSiteEnv.toLowerCase();
			}
		}
		if (site.equals("*")) {
			throw new IllegalStateException(
				"Could not determine viper site for db upload.  Consider setting the VIPER_DB_SITE environment variable.");
		}
		return site;
	}
}
