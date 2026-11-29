package com.viperscout.viper;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Request parameter validation for all servlets. The validate methods throw ValidationException,
 * which becomes a 400 response. pm/validate.pm is the Perl copy: titles and help text must stay
 * identical in both, and both test suites should change together.
 */
final class ParamaterValidator {
	/** A season: 2000-2099, optionally followed by a -NN suffix (e.g. 2026 or 2026-01). */
	static final Pattern SEASON = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?$");
	/** An FTC season, which always has the -NN suffix. */
	static final Pattern FTC_SEASON = Pattern.compile("^20[0-9]{2}-[0-9]{2}$");
	/** The season at the start of an event ID. */
	static final Pattern SEASON_PREFIX = Pattern.compile("^(20[0-9]{2}(?:-[0-9]{2})?)");
	/** A year: 2000-2099. */
	static final Pattern YEAR = Pattern.compile("^20[0-9]{2}$");
	/** A date: YYYY-MM-DD. */
	static final Pattern DATE = Pattern.compile("^20[0-9]{2}-[0-9]{2}-[0-9]{2}$");

	/** An event ID: a year followed by more letters, digits or dashes. */
	static final Pattern EVENT = Pattern.compile("^20[0-9]{2}[a-zA-Z0-9\\-]+$");
	/** An FTC event ID: an FTC season followed by the event. */
	static final Pattern FTC_EVENT = Pattern.compile("^20[0-9]{2}-[0-9]{2}[a-zA-Z0-9\\-]+$");
	/** A FIRST event ID such as 2026casj or 2026/casj. Groups: year, event code. */
	static final Pattern FIRST_ID = Pattern.compile("^(20[0-9]{2})/?([a-zA-Z0-9\\-]+)$");

	/** A team number: one or more digits. */
	static final Pattern TEAM = Pattern.compile("^[0-9]+$");
	/** A team with an optional photo view, such as 1234-top. Groups: team, view. */
	static final Pattern TEAM_VIEW = Pattern.compile("^([0-9]+)(?:-([a-z]+))?$");
	/** A match name such as qm12 or 1p3. */
	static final Pattern MATCH = Pattern.compile("^[0-9]*[a-z]+[0-9]+$");
	/** A CSV heading or statistic name. */
	static final Pattern NAME = Pattern.compile("^[a-zA-Z0-9_\\-]+$");

	/** The data file types. A CSV file name selects a database table, so no other type may be accepted. */
	static final String CSV_TYPE = "(?:scouting|pit|subjective|event|schedule|alliances)";
	/** An <event>.<type>.csv file name. */
	static final Pattern CSV_FILE = Pattern.compile("^20[0-9]{2}[a-zA-Z0-9\\-]+\\." + CSV_TYPE + "\\.csv$");
	/** A CSV file served from /data/. Groups: season, event without the season, type. */
	static final Pattern DATA_CSV_FILE = Pattern.compile(
		"^(20[0-9]{2}(?:-[0-9]{2})?)([a-zA-Z0-9\\-]+)\\.(" + CSV_TYPE + ")\\.csv$");
	/** A team photo, <season>/<team>[-<view>].jpg. Groups: season, team, view. */
	static final Pattern PHOTO_FILE = Pattern.compile(
		"^(20[0-9]{2}(?:-[0-9]{2})?)/([0-9]+)(?:-([a-z]+))?\\.jpg$");
	/** A site configuration file, <season>/<type>.json. Groups: season, type. */
	static final Pattern SITE_CONF_FILE = Pattern.compile("^(20[0-9]{2}(?:-[0-9]{2})?)/([a-z\\-]+)\\.json$");
	/** An API data file, <event>.<name>.json. Groups: event, name. */
	static final Pattern API_FILE = Pattern.compile("^(20[0-9]{2}[a-zA-Z0-9\\-]*)\\.([a-z0-9.]+)\\.json$");
	/** A file path inside an import upload. A CSV file must be named <event>.<type>.csv. */
	static final Pattern IMPORT_PATH = Pattern.compile(
		"^/?data(?:/20[0-9]{2}(?:-[0-9]{2})?)?/(?:[.a-zA-Z0-9\\-]+\\.(?:json|jpg|webp)"
			+ "|20[0-9]{2}[a-zA-Z0-9\\-]+\\." + CSV_TYPE + "\\.csv)$");
	/** A photo field of upload.cgi, <season>/<team>[-top]. Groups: season, team with view. */
	static final Pattern UPLOAD_PHOTO_FIELD = Pattern.compile("^([0-9]+(?:-[0-9]{2})?)/([0-9]+(?:-top)?)$");
	/** The required start of an uploaded photo's data. */
	static final String PHOTO_DATA_PREFIX = "data:image/jpeg;base64,";

	static final Pattern ALLIANCES_CSV = Pattern.compile(
		"\\AAlliance,Captain,First Pick,Second Pick,(?:(?:Won Quarter-Finals,Won Semi-Finals)|"
			+ "(?:Won Playoffs Round 1,Won Playoffs Round 2,Won Playoffs Round 3,Won Playoffs Round 4,Won Playoffs Round 5))"
			+ ",Won Finals\\n(?:[0-9]+(?:,[0-9]+){3}(,[01]?){3,6}\\n){8}\\Z");
	static final Pattern PLAYOFF_SCHEDULE_CSV = Pattern.compile(
		"\\AMatch,R1,R2,R3,B1,B2,B3\\n(?:(?:f|sf|qf|1p|2p|3p|4p|5p)[0-9]+(?:,[0-9]+){6}\\n)+\\Z");
	static final Pattern FRC_SCHEDULE_CSV = Pattern.compile(
		"\\A(Match,R1,R2,R3,B1,B2,B3\\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){6}\\n)*)?\\Z");
	static final Pattern FTC_SCHEDULE_CSV = Pattern.compile(
		"\\A(Match,R1,R2,B1,B2\\n(?:(?:pm|qm|qf|sf|([1-5]p)|f)[0-9]+(?:,[0-9]+){4}\\n)*)?\\Z");

	/** A page on this site to return to: / or /page.html with an optional query or fragment. */
	static final Pattern RETURN_PATH = Pattern.compile("^/([a-z]+\\.html([#?][#?a-zA-Z0-9\\-_=&]+)?)?$");
	static final Pattern STATS_TYPE = Pattern.compile("^(team|stats|whiteboard|predictor)$");
	static final Pattern GRAPH_KIND = Pattern.compile("^(bar|boxplot|heatmap|stacked|stacked_percent|timeline)$");
	/** A transfer host: a host name or address, optionally with a scheme, port and trailing slash. */
	static final Pattern HOST = Pattern.compile("^((https?://)?)([a-zA-Z0-9\\-.:]+)(/?)$");
	private static final BigInteger MAX_TEAM = BigInteger.valueOf(99999);

	private ParamaterValidator() {
	}

	/**
	 * The common check: the value was given and matches the pattern. The name completes the title,
	 * as in "Missing season" or "Malformed season". Returns the successful matcher for its groups.
	 */
	private static Matcher require(String value, Pattern pattern, String name) throws ValidationException {
		if (value == null || value.isEmpty()) {
			throw new ValidationException("Missing " + name, null);
		}
		Matcher m = pattern.matcher(value);
		if (!m.matches()) {
			throw new ValidationException("Malformed " + name, value);
		}
		return m;
	}

	// Seasons, years and dates

	/** Checks that a season was given and is well formed. Throws ValidationException otherwise. */
	static void validateSeason(String season) throws ValidationException {
		require(season, SEASON, "season");
	}

	static void validateFtcSeason(String season) throws ValidationException {
		require(season, FTC_SEASON, "season");
	}

	static void validateYear(String year) throws ValidationException {
		require(year, YEAR, "year");
	}

	/** The name is the parameter being checked: start or end. */
	static void validateDate(String date, String name) throws ValidationException {
		require(date, DATE, name);
	}

	// Events, teams and matches

	static void validateEvent(String event) throws ValidationException {
		require(event, EVENT, "event ID");
	}

	static void validateFtcEvent(String event) throws ValidationException {
		require(event, FTC_EVENT, "event ID");
	}

	static void validateSbEvent(String sbevent) throws ValidationException {
		require(sbevent, EVENT, "sbevent ID");
	}

	/** Returns the match, with groups year and event code. */
	static Matcher validateFirstEvent(String first) throws ValidationException {
		return require(first, FIRST_ID, "first event ID");
	}

	/** The confirm parameter must repeat the event ID. */
	static void validateConfirmation(String event, String confirm) throws ValidationException {
		if (!event.equals(confirm)) {
			throw new ValidationException("Confirmation must match the event ID", null);
		}
	}

	static boolean isTeam(String team) {
		return team != null && TEAM.matcher(team).matches();
	}

	static void validateTeam(String team) throws ValidationException {
		require(team, TEAM, "team");
	}

	/** The site's own team is optional, and limited to five digits. */
	static void validateOurTeam(String team) throws ValidationException {
		if (team == null || team.isEmpty()) {
			return;
		}
		validateTeam(team);
		if (new BigInteger(team).compareTo(MAX_TEAM) > 0) {
			throw new ValidationException("ourTeam must be 0-99999", null);
		}
	}

	static void validateMatch(String match) throws ValidationException {
		require(match, MATCH, "match name");
	}

	// File names

	/** Only checks that a file name was given. The format depends on what kind of file it is. */
	static void validateFileName(String file) throws ValidationException {
		if (file == null || file.isEmpty()) {
			throw new ValidationException("Missing file name", null);
		}
	}

	static void validateCsvFileName(String file) throws ValidationException {
		require(file, CSV_FILE, "file name");
	}

	/** Returns the match, with groups season, event without the season, and type. */
	static Matcher validateDataCsvFileName(String file) throws ValidationException {
		return require(file, DATA_CSV_FILE, "file name");
	}

	/** Returns the match, with groups season, team and view (null when there is none). */
	static Matcher validatePhotoFileName(String file) throws ValidationException {
		return require(file, PHOTO_FILE, "file name");
	}

	/** Returns the match, with groups season and type. */
	static Matcher validateSiteConfFileName(String file) throws ValidationException {
		return require(file, SITE_CONF_FILE, "file name");
	}

	/** Returns the match, with groups event and name. */
	static Matcher validateApiFileName(String file) throws ValidationException {
		return require(file, API_FILE, "file name");
	}

	static boolean isImportPath(String path) {
		return path != null && IMPORT_PATH.matcher(path).matches();
	}

	// CSV content

	static void validateCsv(String csv) throws ValidationException {
		if (DbImport.falsy(csv)) {
			throw new ValidationException("Missing CSV", null);
		}
	}

	/** Expects line endings already converted to \n. */
	static void validateAlliancesCsv(String csv) throws ValidationException {
		if (DbImport.falsy(csv)) {
			throw new ValidationException("Missing alliances CSV", null);
		}
		require(csv, ALLIANCES_CSV, "alliances CSV");
	}

	/** Expects line endings already converted to \n. */
	static void validatePlayoffScheduleCsv(String csv) throws ValidationException {
		require(csv, PLAYOFF_SCHEDULE_CSV, "playoffs CSV");
	}

	/** A match schedule, which may be empty. Expects line endings already converted to \n. */
	static void validateScheduleCsv(String csv, boolean ftc) throws ValidationException {
		Pattern pattern = ftc ? FTC_SCHEDULE_CSV : FRC_SCHEDULE_CSV;
		if (!pattern.matcher(csv).matches()) {
			throw new ValidationException(ftc ? "Malformed FTC CSV" : "Malformed FRC CSV", csv);
		}
	}

	// Uploads

	/** A header row of upload.cgi, which starts with "event". */
	static void validateUploadHeaders(List<String> headers) throws ValidationException {
		for (String key : new String[] {"event", "team"}) {
			if (!headers.contains(key)) {
				throw new ValidationException("Missing column", "Expected " + key + " CSV heading");
			}
		}
		for (String name : headers) {
			if (!NAME.matcher(name).matches()) {
				throw new ValidationException("Unexpected CSV heading", name);
			}
		}
	}

	/**
	 * A data row of upload.cgi must follow a header row and be the same size.
	 * The columns are the header names mapped to their index, or null before any header row.
	 */
	static void validateUploadRow(Map<String, Integer> columns, List<String> row) throws ValidationException {
		if (columns == null) {
			throw new ValidationException("Didn't find a header row starting with 'event' before other data", null);
		}
		if (columns.size() != row.size()) {
			throw new ValidationException("Bad row size",
				"CSV row size (" + row.size() + ") doesn't match heading row size(" + columns.size() + ")\n"
					+ String.join(",", columns.keySet()) + "\n" + String.join(",", row));
		}
	}

	/** The match for a photo field name, with groups season and team with view, or null for other fields. */
	static Matcher uploadPhotoField(String name) {
		Matcher m = UPLOAD_PHOTO_FIELD.matcher(name);
		return m.matches() ? m : null;
	}

	static void validatePhotoData(String data) throws ValidationException {
		if (data == null || !data.startsWith(PHOTO_DATA_PREFIX)) {
			throw new ValidationException("Photo is not '" + PHOTO_DATA_PREFIX + "'", data);
		}
	}

	static void validateImageType(String contentType) throws ValidationException {
		if (contentType == null || !contentType.startsWith("image/")) {
			throw new ValidationException("Expected image photo upload", contentType);
		}
	}

	/** An import needs its JSON, either as an uploaded file or as a parameter. */
	static void validateImportJson(boolean uploaded, String json) throws ValidationException {
		if (!uploaded && DbImport.falsy(json)) {
			throw new ValidationException("Missing json", null);
		}
	}

	// Requests and site configuration

	static void validatePost(String method) throws ValidationException {
		if (!"POST".equals(method)) {
			throw new ValidationException("POST method required", null);
		}
	}

	static void validateReturnPath(String path) throws ValidationException {
		require(path, RETURN_PATH, "return");
	}

	/** The optional JSON array of transfer hosts. Returns the hosts, or an empty list when there are none. */
	static List<String> validateTransferHosts(String json) throws ValidationException {
		List<String> hosts = new ArrayList<>();
		if (DbImport.falsy(json)) {
			return hosts;
		}
		JsonNode parsed = parseJson(json);
		if (parsed == null) {
			throw new ValidationException("Invalid transfer hosts format", null);
		}
		if (!parsed.isArray()) {
			throw new ValidationException("transferHosts must be an array", null);
		}
		for (JsonNode h : parsed) {
			String host = h.isTextual() ? h.asText() : h.toString();
			if (!HOST.matcher(host).matches()) {
				throw new ValidationException("Invalid hostname in transferHosts: '" + host + "'", null);
			}
			hosts.add(host);
		}
		return hosts;
	}

	static void validateStatsType(String type) throws ValidationException {
		require(type, STATS_TYPE, "type");
	}

	/** The JSON configuration for stats-config.cgi. Its expected shape depends on the type. */
	static void validateStatsConf(String type, String conf) throws ValidationException {
		if (conf == null || conf.isEmpty()) {
			throw new ValidationException("Missing conf", null);
		}
		JsonNode parsed = parseJson(conf);
		if (parsed == null) {
			throw new ValidationException("conf not in json format", null);
		}
		switch (type) {
			case "whiteboard" -> checkWhiteboard(parsed);
			case "predictor" -> checkPredictor(parsed);
			default -> checkGraphs(parsed);
		}
	}

	/** Parses one JSON value that must consume the whole text, as decode_json does. Null when it is invalid. */
	private static JsonNode parseJson(String text) {
		try (JsonParser p = new ObjectMapper().getFactory().createParser(text)) {
			JsonNode node = new ObjectMapper().readTree(p);
			if (p.nextToken() != null) {
				return null; // trailing content after the JSON value
			}
			return node;
		} catch (Exception e) {
			return null;
		}
	}

	private static String text(JsonNode n) {
		if (n == null || n.isNull() || n.isMissingNode()) {
			return "";
		}
		return n.isTextual() ? n.asText() : n.toString();
	}

	private static void checkStatNames(JsonNode fields, String title) throws ValidationException {
		for (JsonNode field : fields) {
			if (!NAME.matcher(text(field)).matches()) {
				throw new ValidationException(title, text(field));
			}
		}
	}

	private static void checkDataArray(JsonNode data) throws ValidationException {
		if (data == null || !data.isArray()) {
			throw new ValidationException("Expected [ following data:", null);
		}
		if (data.size() == 0) {
			throw new ValidationException("Empty data array", null);
		}
	}

	private static void checkWhiteboard(JsonNode parsed) throws ValidationException {
		if (!parsed.isArray()) {
			throw new ValidationException("Expected outer array", null);
		}
		checkStatNames(parsed, "Unexpected stat");
	}

	private static void checkPredictor(JsonNode parsed) throws ValidationException {
		if (!parsed.isObject()) {
			throw new ValidationException("Expected outer map", null);
		}
		for (Iterator<Map.Entry<String, JsonNode>> it = parsed.fields(); it.hasNext();) {
			Map.Entry<String, JsonNode> e = it.next();
			JsonNode section = e.getValue();
			if (!section.isObject()) {
				throw new ValidationException("Expected :{ following '" + e.getKey() + "'", null);
			}
			JsonNode data = section.get("data");
			checkDataArray(data);
			if (section.size() != 1) {
				throw new ValidationException("Expected only data field", null);
			}
			checkStatNames(data, "Unexpected stat");
		}
	}

	private static void checkGraphs(JsonNode parsed) throws ValidationException {
		if (!parsed.isObject()) {
			throw new ValidationException("Expected outer map", null);
		}
		for (Iterator<Map.Entry<String, JsonNode>> it = parsed.fields(); it.hasNext();) {
			Map.Entry<String, JsonNode> e = it.next();
			String graph = e.getKey();
			JsonNode graphConf = e.getValue();
			if (graph.isEmpty()) {
				throw new ValidationException("Empty graph name", null);
			}
			if (!graphConf.isObject()) {
				throw new ValidationException("Expected :{ following '" + graph + "'", null);
			}
			if (graphConf.size() != 2) {
				throw new ValidationException("Expected only graph and data fields", graph);
			}
			String kind = text(graphConf.get("graph"));
			if (!GRAPH_KIND.matcher(kind).matches()) {
				throw new ValidationException(
					graph + ".graph should be one of bar|boxplot|heatmap|stacked|stacked_percent|timeline", kind);
			}
			JsonNode data = graphConf.get("data");
			checkDataArray(data);
			checkStatNames(data, "Unexpected graph field");
		}
	}
}
