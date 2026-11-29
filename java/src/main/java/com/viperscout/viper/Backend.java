package com.viperscout.viper;

import java.io.IOException;

/** Process-wide config and DB pool. Created once per Tomcat webapp, on first use. */
public final class Backend {
	private static Config config;
	private static Db db;

	private Backend() {
	}

	/** The DB pool, or IllegalStateException when local.conf has no MYSQL_* settings. */
	public static synchronized Db db() {
		if (db == null) {
			if (!config().hasMysql()) {
				throw new IllegalStateException("The Java backend requires MYSQL_* settings in local.conf");
			}
			db = new Db(config());
		}
		return db;
	}

	/** The settings from local.conf, or IllegalStateException when it cannot be read. */
	public static synchronized Config config() {
		if (config == null) {
			try {
				config = Config.load();
			} catch (IOException e) {
				throw new IllegalStateException("Cannot read viper config: " + e.getMessage(), e);
			}
		}
		return config;
	}
}
