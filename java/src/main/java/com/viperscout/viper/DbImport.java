package com.viperscout.viper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Port of pm/dbimport.pm: file-style operations (<event>.<type>.csv, images, sites) as DB operations. */
public final class DbImport {
	private static final Pattern EVENT_FILE = Pattern.compile(
		"^(?:.*/)?(20[0-9]+(?:-[0-9]{2})?)([^.]+)\\.(" + ParamaterValidator.CSV_TYPE + ")\\.csv$");
	private static final Pattern SEASON_TABLE_TYPE = Pattern.compile("^scouting|pit|subjective$");
	private static final Pattern IMAGE_FILE = Pattern.compile(
		"^(?:.*/)?(20[0-9]+(?:-[0-9]{2})?)/([0-9]+)(?:-([a-z]+))?\\.jpg$");

	private DbImport() {
	}

	/**
	 * Returns {event, table} for a file name such as "2026casf.scouting.csv". Throws
	 * IllegalArgumentException for any other type, so that a file name cannot select another table.
	 */
	static String[] eventAndTable(String file) {
		Matcher m = EVENT_FILE.matcher(file);
		if (!m.matches()) {
			throw new IllegalArgumentException("Unexpected csv file name " + file);
		}
		String season = m.group(1);
		String event = season + m.group(2);
		String table = m.group(3);
		String seasonTable = season.replace("-", "_");
		if (SEASON_TABLE_TYPE.matcher(table).find()) {
			table = seasonTable + table;
		}
		return new String[] {event, table};
	}

	/** db::deleteEventRows. Season tables only exist for seasons that were set up, so a missing table is a no-op. */
	static void deleteCsvFile(Connection c, String site, String file, boolean commit) throws SQLException {
		String[] et = eventAndTable(file);
		deleteEventRows(c, site, et[0], et[1]);
		if (commit) {
			c.commit();
		}
	}

	static void deleteEventRows(Connection c, String site, String event, String table) throws SQLException {
		try (PreparedStatement ps = c.prepareStatement(
			"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?")) {
			ps.setString(1, table);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				if (rs.getInt(1) == 0) {
					return;
				}
			}
		}
		try (PreparedStatement ps = c.prepareStatement(
			"DELETE FROM `" + table + "` WHERE `site`=? AND `event`=?")) {
			ps.setString(1, site);
			ps.setString(2, event);
			ps.executeUpdate();
		}
	}

	/**
	 * importCsvFile: optionally delete the event's rows first, then upsert every row. An empty
	 * modified/created value is dropped so the column default applies, as in the Perl.
	 */
	static void importCsvFile(Db db, Connection c, String site, String file, String contents, boolean shouldDelete)
			throws SQLException {
		String[] et = eventAndTable(file);
		String event = et[0];
		String table = et[1];
		if (shouldDelete) {
			deleteCsvFile(c, site, file, false);
		}
		Csv csv = Csv.parse(contents);
		for (int row = 1; row <= csv.getRowCount(); row++) {
			Map<String, Object> data = new HashMap<>(csv.getRowMap(row));
			data.put("event", event);
			for (String col : new String[] {"modified", "created"}) {
				if (data.containsKey(col) && falsy((String) data.get(col))) {
					data.remove(col);
				}
			}
			db.upsert(c, site, table, data);
		}
		c.commit();
	}

	/** Perl truthiness for a string: undef, "" and "0" are false. */
	static boolean falsy(String s) {
		return s == null || s.isEmpty() || s.equals("0");
	}

	static void importImageFile(Db db, Connection c, String site, String file, byte[] image) throws SQLException {
		Matcher m = IMAGE_FILE.matcher(file);
		String year = null;
		String team = null;
		String view = "";
		if (m.matches()) {
			year = m.group(1);
			team = m.group(2);
			view = m.group(3) == null ? "" : m.group(3);
		}
		Map<String, Object> data = new HashMap<>();
		data.put("year", year);
		data.put("team", team);
		data.put("view", view);
		data.put("image", image);
		db.upsert(c, site, "images", data);
		c.commit();
	}
}
