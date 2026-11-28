package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
	* /scout/upload.cgi (DB mode): scouting, pit and subjective CSV rows plus base64 JPEG photos.
	* Order matches the Perl: validate every CSV row first, then save photos, then write each type.
	* Keeps two Perl quirks: rows of an event all use the last header seen for that event, and the
	* redirect lists saved keys.
	*/
@WebServlet("/scout/upload.cgi")
@MultipartConfig
public class UploadServlet extends ViperServlet {
	static final Pattern PHOTO_PARAM = Pattern.compile("^([0-9]+(?:-[0-9]{2})?)/([0-9]+(?:-top)?)$");
	static final Pattern PHOTO_TEAM = Pattern.compile("^([0-9]+)(?:-([a-z]+))?$");
	static final Pattern EVENT_NAME = Pattern.compile("^20\\d\\d[a-zA-Z0-9\\-]+$");
	static final Pattern TEAM = Pattern.compile("^[0-9]+$");
	static final Pattern MATCH = Pattern.compile("^[0-9]*[a-z]+[0-9]+$");
	static final Pattern HEADER = Pattern.compile("^[a-zA-Z0-9_\\-]+$");
	static final Pattern SEASON_OF_EVENT = Pattern.compile("^(20[0-9]{2}(?:-[0-9]{2})?)");
	static final String PHOTO_PREFIX = "data:image/jpeg;base64,";

	/** Rows for one event, with the header row that was current when they were read (Perl: last one wins). */
	static final class Group {
		final List<List<String>> rows = new ArrayList<>();
		List<String> headers;
	}

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String uCsv = req.getParameter("csv");
		if (uCsv == null) {
			uCsv = "";
		}

		// Pass 1: validate and group every CSV row. Nothing is written until this succeeds.
		Map<String, Group> scouting = new LinkedHashMap<>();
		Map<String, Group> pit = new LinkedHashMap<>();
		Map<String, Group> subjective = new LinkedHashMap<>();
		List<String> csvHeaders = null;
		Map<String, Integer> uHead = null;

		for (List<String> row : Csv.splitRows(uCsv)) {
			String first = row.isEmpty() ? null : row.get(0);
			if ("event".equals(first)) {
				csvHeaders = row;
				uHead = indexOf(row);
				for (String key : new String[] {"event", "team"}) {
					if (!uHead.containsKey(key)) {
						WebUtil.badRequest(req, resp, "Missing column", "Expected " + key + " CSV heading");
						return;
					}
				}
				for (String name : csvHeaders) {
					if (!HEADER.matcher(name).matches()) {
						WebUtil.badRequest(req, resp, "Unexpected CSV heading", name);
						return;
					}
				}
			} else {
				if (csvHeaders == null) {
					WebUtil.badRequest(req, resp, "Didn't find a header row starting with 'event' before other data", null);
					return;
				}
				if (uHead.size() != row.size()) {
					WebUtil.badRequest(req, resp, "Bad row size",
						"CSV row size (" + row.size() + ") doesn't match heading row size(" + uHead.size() + ")\n"
							+ String.join(",", uHead.keySet()) + "\n" + String.join(",", row));
					return;
				}
				String event = cell(row, uHead.get("event"));
				if (!matches(EVENT_NAME, event)) {
					WebUtil.badRequest(req, resp, "Unexpected event name", event);
					return;
				}
				String team = cell(row, uHead.get("team"));
				if (!matches(TEAM, team)) {
					WebUtil.badRequest(req, resp, "Unexpected team name", team);
					return;
				}
				Map<String, Group> target = pit;
				if (uHead.containsKey("match")) {
					String match = cell(row, uHead.get("match"));
					if (!matches(MATCH, match)) {
						WebUtil.badRequest(req, resp, "Unexpected match name", match);
						return;
					}
					target = scouting;
				} else if (uHead.containsKey("defense_tips")) {
					target = subjective;
				}
				Group g = target.computeIfAbsent(event, k -> new Group());
				g.headers = csvHeaders;
				g.rows.add(row);
			}
		}

		Db db = db();
		String site = db.site(host(req));
		List<String> savedKeys = new ArrayList<>();

		// Pass 2: photos. Each one is a multipart/form field named <season>/<team>[-top].
		Enumeration<String> names = req.getParameterNames();
		while (names.hasMoreElements()) {
			String param = names.nextElement();
			Matcher m = PHOTO_PARAM.matcher(param);
			if (!m.matches()) {
				continue;
			}
			String season = m.group(1);
			String photo = m.group(2);
			String data = req.getParameter(param);
			if (data == null || !data.startsWith(PHOTO_PREFIX)) {
				WebUtil.badRequest(req, resp, "Photo is not 'data:image/jpeg;base64,'", data);
				return;
			}
			byte[] image = Base64Lenient.decode(data.substring(PHOTO_PREFIX.length()));
			Matcher pt = PHOTO_TEAM.matcher(photo);
			pt.matches();
			Map<String, Object> row = new HashMap<>();
			row.put("year", season);
			row.put("team", pt.group(1));
			row.put("view", pt.group(2) == null ? "" : pt.group(2));
			row.put("image", image);
			try (Connection c = db.connection()) {
				db.upsert(c, site, "images", row);
				c.commit();
			}
			savedKeys.add(season + "_photo_" + photo);
		}

		// Pass 3: write each type, in the same order as the Perl.
		writeType(db, site, scouting, "scouting", savedKeys);
		writeType(db, site, pit, "pit", savedKeys);
		writeType(db, site, subjective, "subjective", savedKeys);

		WebUtil.redirect(resp, location(req, "/upload-done.html#" + String.join(",", savedKeys)));
	}

	private static void writeType(Db db, String site, Map<String, Group> groups, String type, List<String> savedKeys)
			throws Exception {
		for (Map.Entry<String, Group> e : groups.entrySet()) {
			String event = e.getKey();
			Group g = e.getValue();
			Matcher sm = SEASON_OF_EVENT.matcher(event);
			sm.find();
			String table = sm.group(1).replace("-", "_") + type;
			try (Connection c = db.connection()) {
				for (List<String> row : g.rows) {
					// Perl: @$data{@$csvHeaders} = @$row. A missing cell is undef (null), and a repeated header keeps the last value.
					Map<String, Object> data = new LinkedHashMap<>();
					for (int i = 0; i < g.headers.size(); i++) {
						data.put(g.headers.get(i), i < row.size() ? row.get(i) : null);
					}
					db.upsert(c, site, table, data);
					appendSavedKey(savedKeys, type, event, (String) data.get("match"), (String) data.get("team"));
				}
				c.commit();
			}
		}
	}

	private static void appendSavedKey(List<String> keys, String type, String event, String match, String team) {
		String m = match == null ? "" : match;
		String t = team == null ? "" : team;
		switch (type) {
			case "scouting" -> keys.add(event + "_" + m + "_" + t);
			case "pit" -> keys.add(event + "_" + t);
			case "subjective" -> keys.add(event + "_subjective_" + t);
			default -> {
			}
		}
	}

	/** Absolute URL for a redirect, as webutil.pm redirect builds it. */
	static String location(HttpServletRequest req, String path) {
		return scheme(req) + "://" + host(req) + path;
	}

	private static Map<String, Integer> indexOf(List<String> headers) {
		Map<String, Integer> map = new LinkedHashMap<>();
		for (int i = 0; i < headers.size(); i++) {
			map.put(headers.get(i), i); // later duplicates win, as in Perl
		}
		return map;
	}

	private static String cell(List<String> row, int index) {
		return index < row.size() ? row.get(index) : null;
	}

	private static boolean matches(Pattern p, String value) {
		return value != null && p.matcher(value).matches();
	}
}
