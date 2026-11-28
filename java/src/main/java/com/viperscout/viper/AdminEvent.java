package com.viperscout.viper;

import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Shared patterns and helpers for the admin event scripts (delete-event, edit, playoffs, add-event). */
final class AdminEvent {
	static final Pattern EVENT = Pattern.compile("^20[0-9]{2}[a-zA-Z0-9\\-]+$");
	static final Pattern CSV_FILE = Pattern.compile("^20[0-9]{2}[a-zA-Z0-9\\-]+\\.[a-z]+\\.csv$");
	static final Pattern ALLIANCES = Pattern.compile(
		"\\AAlliance,Captain,First Pick,Second Pick,(?:(?:Won Quarter-Finals,Won Semi-Finals)|"
			+ "(?:Won Playoffs Round 1,Won Playoffs Round 2,Won Playoffs Round 3,Won Playoffs Round 4,Won Playoffs Round 5))"
			+ ",Won Finals\\n(?:[0-9]+(?:,[0-9]+){3}(,[01]?){3,6}\\n){8}\\Z");
	static final Pattern PLAYOFF_SCHEDULE = Pattern.compile(
		"\\AMatch,R1,R2,R3,B1,B2,B3\\n(?:(?:f|sf|qf|1p|2p|3p|4p|5p)[0-9]+(?:,[0-9]+){6}\\n)+\\Z");
	static final Pattern FRC_SCHEDULE = Pattern.compile(
		"\\A(Match,R1,R2,R3,B1,B2,B3\\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){6}\\n)*)?\\Z");
	static final Pattern FTC_SCHEDULE = Pattern.compile(
		"\\A(Match,R1,R2,B1,B2\\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){4}\\n)*)?\\Z");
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
