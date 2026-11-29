package com.viperscout.viper;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pm/csv.pm. Deliberately bug-compatible: no quote handling, and toString
 * has the same empty-leading-cell behavior as the Perl, so output matches byte for byte.
 * Null cells represent undef in Perl.
 */
public final class Csv {
	private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d+)");
	private static final Pattern MATCH_NAME = Pattern.compile("^([0-9]*)(pm|qm|p|qf|sf|f)([0-9]+)");
	private static final Map<String, Integer> ROUND_ORDER = Map.of(
		"pm", 0, "qm", 1, "p", 2, "qf", 3, "sf", 4, "f", 5);

	private final List<String> headers;
	private final Map<String, Integer> headerMap;
	private final List<List<String>> data;

	public Csv(List<String> headers, List<List<String>> data) {
		this.headers = new ArrayList<>(headers);
		this.headerMap = new HashMap<>();
		for (int i = 0; i < this.headers.size(); i++) {
			headerMap.put(this.headers.get(i), i); // later duplicates win, as in Perl
		}
		this.data = new ArrayList<>(data);
	}

	/**
	 * Perl: map { [ split(/,/, $_, -1) ] } split(/[\r\n]+/, $text). Trailing empty lines are dropped as
	 * Perl's split does. An empty line becomes an empty row.
	 */
	public static List<List<String>> splitRows(String text) {
		List<String> lines = new ArrayList<>(Arrays.asList(text.split("[\\r\\n]+", -1)));
		while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
			lines.remove(lines.size() - 1);
		}
		List<List<String>> rows = new ArrayList<>();
		for (String line : lines) {
			rows.add(line.isEmpty() ? new ArrayList<>() : Arrays.asList(line.split(",", -1)));
		}
		return rows;
	}

	/** csv->new($string): the first row is the header. */
	public static Csv parse(String text) {
		List<List<String>> rows = splitRows(text);
		if (rows.isEmpty()) {
			return new Csv(new ArrayList<>(), new ArrayList<>());
		}
		List<String> headers = new ArrayList<>(rows.remove(0));
		return new Csv(headers, rows);
	}

	public List<String> getHeaders() {
		return headers;
	}

	public int getRowCount() {
		return data.size();
	}

	/** Port of getRowMap(row) for a 1-based data row: every header mapped to its value ("" when missing). */
	public Map<String, String> getRowMap(int row) {
		List<String> r = data.get(row - 1);
		Map<String, String> out = new LinkedHashMap<>();
		for (String h : headers) {
			out.put(h, getByName(r, h));
		}
		return out;
	}

	/** Port of getByName for a data row. Missing columns and null cells come back as "". */
	String getByName(List<String> row, String colName) {
		Integer ind = headerMap.get(colName);
		if (ind == null || ind >= row.size()) {
			return "";
		}
		String v = row.get(ind);
		return v == null ? "" : v;
	}

	private List<String> getHeadersWithData(boolean includeEvent) {
		Map<String, Boolean> containsData = new LinkedHashMap<>();
		for (String h : headers) {
			containsData.put(h, false);
		}
		for (List<String> row : data) {
			for (int i = 0; i < row.size(); i++) {
				String field = row.get(i);
				if (i < headers.size() && field != null && !field.isEmpty()) {
					containsData.put(headers.get(i), true);
				}
			}
		}
		containsData.put("site", false);
		if (!includeEvent) {
			containsData.put("event", false);
		}
		List<String> withData = new ArrayList<>();
		for (Map.Entry<String, Boolean> e : containsData.entrySet()) {
			if (e.getValue()) {
				withData.add(e.getKey());
			}
		}
		return withData;
	}

	/** Port of columnSortKey: fixed prefixes pull the key columns to the front. */
	static String columnSortKey(String name) {
		return switch (name) {
			case "site" -> "!0-" + name;
			case "event" -> "!1-" + name;
			case "match" -> "!2-" + name;
			case "team" -> "!3-" + name;
			case "created" -> "!4-" + name;
			case "modified" -> "!5-" + name;
			case "scouter" -> "!6-" + name;
			case "Match" -> "!7-" + name;
			case "R1", "R2", "R3" -> "!8-" + name;
			case "Alliance" -> "!9-" + name;
			case "name" -> "!a-" + name;
			case "location" -> "!b-" + name;
			case "Won Finals" -> "~0-" + name;
			default -> name;
		};
	}

	private static BigInteger numOrZero(String s) {
		if (s == null || s.isEmpty()) {
			return BigInteger.ZERO;
		}
		return new BigInteger(s);
	}

	private int cmpRowsVals(List<String> a, List<String> b, String name) {
		String aval = getByName(a, name);
		String bval = getByName(b, name);

		if (name.equals("team") || name.equals("Alliance")) {
			Matcher am = FIRST_NUMBER.matcher(aval);
			Matcher bm = FIRST_NUMBER.matcher(bval);
			BigInteger an = am.find() ? numOrZero(am.group(1)) : BigInteger.ZERO;
			BigInteger bn = bm.find() ? numOrZero(bm.group(1)) : BigInteger.ZERO;
			return an.compareTo(bn);
		}

		if (name.equals("Match") || name.equals("match")) {
			Matcher am = MATCH_NAME.matcher(aval);
			Matcher bm = MATCH_NAME.matcher(bval);
			boolean aOk = am.find();
			boolean bOk = bm.find();
			String aname = aOk ? am.group(2) : "pm";
			String bname = bOk ? bm.group(2) : "pm";
			int cmp = Integer.compare(ROUND_ORDER.get(aname), ROUND_ORDER.get(bname));
			if (cmp != 0) {
				return cmp;
			}
			BigInteger around = aOk ? numOrZero(am.group(1)) : BigInteger.ZERO;
			BigInteger bround = bOk ? numOrZero(bm.group(1)) : BigInteger.ZERO;
			cmp = around.compareTo(bround);
			if (cmp != 0) {
				return cmp;
			}
			BigInteger anum = aOk ? numOrZero(am.group(3)) : BigInteger.ZERO;
			BigInteger bnum = bOk ? numOrZero(bm.group(3)) : BigInteger.ZERO;
			return anum.compareTo(bnum);
		}

		return aval.compareTo(bval);
	}

	/** Port of toString. Header line, then rows sorted by the key columns; empty rows are skipped. */
	public String toString(boolean includeEvent) {
		List<String> columns = new ArrayList<>(getHeadersWithData(includeEvent));
		columns.sort(Comparator.comparing(Csv::columnSortKey));

		StringBuilder s = new StringBuilder();
		s.append(String.join(",", columns)).append('\n');

		List<List<String>> rows = new ArrayList<>(data);
		rows.sort((a, b) -> {
			for (String column : columns) {
				int c = cmpRowsVals(a, b, column);
				if (c != 0) {
					return c;
				}
			}
			return 0;
		});

		for (List<String> row : rows) {
			// Perl: a comma is added only when the text so far is non-empty.
			// So an empty first cell shifts later cells left. Kept for parity.
			StringBuilder rowText = new StringBuilder();
			boolean hasData = false;
			for (String column : columns) {
				String val = getByName(row, column);
				if (!val.isEmpty()) {
					hasData = true;
				} else {
					val = "";
				}
				if (rowText.length() > 0) {
					rowText.append(',');
				}
				rowText.append(val);
			}
			if (hasData) {
				s.append(rowText).append('\n');
			}
		}
		return s.toString();
	}
}
