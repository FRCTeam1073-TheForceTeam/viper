package com.viperscout.viper;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Port of pm/db.pm: connection pooling, site scoping and generic upsert. */
public final class Db implements AutoCloseable {
	/** Same pattern as db.pm $fieldNamePattern. Field names become SQL identifiers. */
	static final Pattern FIELD_NAME = Pattern.compile("^[A-Za-z0-9_\\-](?:[A-Za-z0-9_ \\-]{0,62}[A-Za-z0-9_\\-])?$");
	static final Pattern SEASON_TABLE = Pattern.compile("^20[0-9]{2}(_[0-9]{2})?(pit|scouting|subjective)$");
	private static final Pattern UNKNOWN_COLUMN = Pattern.compile("Unknown column '([^']+)'", Pattern.CASE_INSENSITIVE);

	private final Config config;
	private final HikariDataSource pool;

	public Db(Config config) {
		this.config = config;
		HikariConfig hc = new HikariConfig();
		// Name the driver explicitly. DriverManager cannot see a driver bundled in a webapp's WEB-INF/lib.
		hc.setDriverClassName("com.mysql.cj.jdbc.Driver");
		String ssl = config.getOrDefault("MYSQL_SSL", "");
		hc.setJdbcUrl("jdbc:mysql://" + config.get("MYSQL_HOST") + ":" + config.get("MYSQL_PORT") + "/"
			+ config.get("MYSQL_DATABASE")
			+ "?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_unicode_ci"
			+ "&useSSL=" + (ssl.equals("1") ? "true" : "false")
			+ "&allowPublicKeyRetrieval=" + (ssl.equals("1") ? "false" : "true")
			);
		// Same session settings as db.pm dbConnection.
		hc.setConnectionInitSql("SET time_zone = '+00:00', sql_mode = 'NO_ZERO_DATE,NO_ZERO_IN_DATE'");
		hc.setUsername(config.get("MYSQL_USER"));
		hc.setPassword(config.get("MYSQL_PASSWORD"));
		hc.setAutoCommit(false);
		hc.setMaximumPoolSize(8);
		this.pool = new HikariDataSource(hc);
	}

	/**
		* Site for this request, as db.pm getSite. httpHost is the Host header (for DB_SITE_NAME="*").
		* Falls back to the VIPER_DB_SITE environment variable, like the CGI scripts.
		*/
	public String site(String httpHost) {
		return config.getSite(httpHost, System.getenv("VIPER_DB_SITE"));
	}

	public Config getConfig() {
		return config;
	}

	public Connection connection() throws SQLException {
		return pool.getConnection();
	}

	@Override
	public void close() {
		pool.close();
	}

	/**
		* Port of db::upsert. Runs INSERT ... ON DUPLICATE KEY UPDATE. If the row has a
		* "modified" field, other fields are only overwritten when the new modified >= old.
		* Unknown columns on season scouting/pit/subjective tables are added as VARCHAR(256).
		* The caller owns the transaction (AutoCommit is off) and must commit.
		*/
	public void upsert(Connection conn, String site, String table, Map<String, Object> input) throws SQLException {
		// Copy, drop the blank key, force site (apijson is shared across sites).
		java.util.LinkedHashMap<String, Object> data = new java.util.LinkedHashMap<>(input);
		data.remove("");
		for (String field : data.keySet()) {
			if (!FIELD_NAME.matcher(field).matches()) {
				throw new IllegalArgumentException("Invalid field name '" + field + "' for table " + table);
			}
		}
		data.put("site", table.equals("apijson") ? "" : site);

		while (true) {
			try {
				execUpsert(conn, table, data);
				return;
			} catch (SQLException e) {
				java.util.regex.Matcher m = UNKNOWN_COLUMN.matcher(String.valueOf(e.getMessage()));
				if (SEASON_TABLE.matcher(table).matches() && m.find()) {
					String column = m.group(1);
					if (!FIELD_NAME.matcher(column).matches()) {
						throw new IllegalArgumentException("Refusing to add column '" + column + "' to " + table);
					}
					try (Statement st = conn.createStatement()) {
						st.executeUpdate("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` VARCHAR(256)");
					}
				} else {
					throw e;
				}
			}
		}
	}

	private void execUpsert(Connection conn, String table, Map<String, Object> data) throws SQLException {
		List<String> fields = new ArrayList<>(data.keySet());
		String columns = String.join("`,`", fields);
		String placeholders = String.join(",", fields.stream().map(f -> "?").toList());
		boolean hasModified = data.containsKey("modified");

		List<String> updateParts = new ArrayList<>();
		for (String f : fields) {
			if (hasModified) {
				updateParts.add("`" + f + "`=IF(VALUES(`modified`) >= `modified`, VALUES(`" + f + "`), `" + f + "`)");
			} else {
				updateParts.add("`" + f + "`=?");
			}
		}

		String sql = "INSERT INTO `" + table + "` (`" + columns + "`) VALUES (" + placeholders
			+ ") ON DUPLICATE KEY UPDATE " + String.join(",", updateParts);
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			int i = 1;
			for (String f : fields) {
				ps.setObject(i++, data.get(f));
			}
			if (!hasModified) {
				for (String f : fields) {
					ps.setObject(i++, data.get(f));
				}
			}
			ps.executeUpdate();
		}
	}
}
