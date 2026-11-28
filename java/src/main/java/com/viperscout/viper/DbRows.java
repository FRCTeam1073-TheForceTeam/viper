package com.viperscout.viper;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Port of db::writeCsv: turn a result set into the CSV text the CGIs print. */
public final class DbRows {
	private DbRows() {
	}

	/** Returns the CSV, or null when there are no rows (Perl prints nothing in that case). */
	public static String toCsv(ResultSet rs, boolean includeEvent) throws SQLException {
		ResultSetMetaData md = rs.getMetaData();
		int n = md.getColumnCount();
		List<String> headers = new ArrayList<>();
		for (int i = 1; i <= n; i++) {
			headers.add(md.getColumnLabel(i));
		}
		List<List<String>> rows = new ArrayList<>();
		while (rs.next()) {
			List<String> row = new ArrayList<>(n);
			for (int i = 1; i <= n; i++) {
				row.add(rs.getString(i));
			}
			rows.add(row);
		}
		if (rows.isEmpty()) {
			return null;
		}
		return new Csv(headers, rows).toString(includeEvent);
	}
}
