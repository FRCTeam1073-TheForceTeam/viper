package com.viperscout.viper;

import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Shared patterns and helpers for the admin event scripts (delete-event, edit, playoffs, add-event). */
final class AdminEvent {
	static final Pattern PRACTICE = Pattern.compile("(?m)^pm.*\\n");
	static final Pattern QUALS = Pattern.compile("(?m)^qm.*\\n");
	static final Pattern PLAYOFF_ROUNDS = Pattern.compile("(?m)^(?:qf|sf|(?:[1-5]p)).*\\n");

	private AdminEvent() {
	}

	/** Perl: s/\r\n|\r/\n/g */
	static String toLf(String s) {
		return s.replaceAll("\\r\\n|\\r", "\n");
	}

	/** Perl: s/,undefined/,/g */
	static String dropUndefined(String s) {
		return s.replace(",undefined", ",");
	}

	static String escapeCsv(String s) {
		return s.replaceAll("\\r\\n|\\r|\\n", "⏎").replace("\"", "״").replace(",", "،");
	}

	/** Upserts each row of a CSV into a table, with the event set on every row. */
	static void upsertRows(Db db, Connection c, String site, String table, String csv, String event) throws Exception {
		Csv parsed = Csv.parse(csv);
		for (int row = 1; row <= parsed.getRowCount(); row++) {
			Map<String, Object> data = new HashMap<>(parsed.getRowMap(row));
			data.put("event", event);
			db.upsert(c, site, table, data);
		}
	}
}
