package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * /scout/upload.cgi (DB mode): scouting, pit and subjective CSV rows plus base64 JPEG photos.
 * Order matches the Perl: validate every CSV row first, then save photos, then write each type.
 * Keeps two Perl quirks: rows of an event all use the last header seen for that event, and the
 * redirect lists saved keys.
 */
@WebServlet("/scout/upload.cgi")
public class UploadServlet extends ViperServlet {
	/** Rows for one event, with the header row that was current when they were read (Perl: last one wins). */
	static final class Group {
		final List<List<String>> rows = new ArrayList<>();
		List<String> headers;
	}

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		// The body is on disk, one file for each field, so only the field being processed is held in memory.
		try (PostBody body = PostBody.read(req, maxUploadBytes())) {
			upload(req, resp, body);
		}
	}

	private void upload(HttpServletRequest req, HttpServletResponse resp, PostBody body) throws Exception {
		PostBody.Part csvPart = body.field("csv");
		String uCsv = csvPart == null ? "" : csvPart.text();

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
				ParamaterValidator.validateUploadHeaders(row);
			} else {
				ParamaterValidator.validateUploadRow(uHead, row);
				String event = cell(row, uHead.get("event"));
				ParamaterValidator.validateEvent(event);
				ParamaterValidator.validateTeam(cell(row, uHead.get("team")));
				Map<String, Group> target = pit;
				if (uHead.containsKey("match")) {
					ParamaterValidator.validateMatch(cell(row, uHead.get("match")));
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
		Set<String> seenFields = new HashSet<>();
		for (PostBody.Part part : body.parts()) {
			// The first field of each name, ignoring files
			if (part.isFile() || !seenFields.add(part.name())) {
				continue;
			}
			Matcher m = ParamaterValidator.uploadPhotoField(part.name());
			if (m == null) {
				continue;
			}
			String season = m.group(1);
			String photo = m.group(2);
			String data = part.text();
			ParamaterValidator.validatePhotoData(data);
			byte[] image = Base64Lenient.decode(data.substring(ParamaterValidator.PHOTO_DATA_PREFIX.length()));
			Matcher pt = ParamaterValidator.TEAM_VIEW.matcher(photo);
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
			Matcher sm = ParamaterValidator.SEASON_PREFIX.matcher(event);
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
}
