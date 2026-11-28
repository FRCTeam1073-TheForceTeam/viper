package com.viperscout.viper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
	* Port of pm/frcapi.pm and pm/ftcapi.pm: fetches FIRST API resources and stores each one as an apijson row.
	* The prefix ("FRC" or "FTC") selects the local.conf keys: <PREFIX>_API_USER, _API_TOKEN, _API_BASE, _API_DELAY.
	*/
final class FirstApi {
	static final String FRC_DEFAULT_BASE = "https://frc-api.firstinspires.org/v3.0";
	static final String FTC_DEFAULT_BASE = "https://ftc-api.firstinspires.org/v2.0";
	static final Pattern EMPTY = Pattern.compile("^\\{\"[A-Za-z0-9]+\":\\[\\]\\}\n?$");
	static final Pattern PAGE_TOTAL = Pattern.compile("\"pageTotal\":\\s*([0-9]+),");
	static final Pattern API_FILE = Pattern.compile("^.*/?(20[0-9]{2}[a-zA-Z0-9\\-]*)\\.([^/]*)\\.json$");

	/** A failed fetch. The message matches the Perl die/error text. */
	static final class FetchError extends Exception {
		FetchError(String message) {
			super(message);
		}
	}

	/** The reason phrase LWP reports for a status, used in error messages. */
	static String reasonPhrase(int status) {
		return REASONS.getOrDefault(status, "");
	}

	/** Whether the credentials for this API are in local.conf. */
	static boolean configured(String prefix, Config config) {
		return !DbImport.falsy(config.get(prefix + "_API_USER")) && !DbImport.falsy(config.get(prefix + "_API_TOKEN"));
	}

	/** The Perl error: "Missing API Token" when the user is present, otherwise "Missing API User". */
	static String missingTitle(String prefix, Config config) {
		return "Missing API " + (DbImport.falsy(config.get(prefix + "_API_USER")) ? "User" : "Token");
	}

	private static final Map<Integer, String> REASONS = new HashMap<>();
	static {
		REASONS.put(400, "Bad Request");
		REASONS.put(401, "Unauthorized");
		REASONS.put(403, "Forbidden");
		REASONS.put(404, "Not Found");
		REASONS.put(500, "Internal Server Error");
		REASONS.put(502, "Bad Gateway");
		REASONS.put(503, "Service Unavailable");
	}

	private final String prefix;
	private final Config config;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
	private final Db db;
	private final Connection conn;
	private final String site;

	FirstApi(String prefix, Config config, Db db, Connection conn, String site) {
		this.prefix = prefix;
		this.config = config;
		this.db = db;
		this.conn = conn;
		this.site = site;
	}

	private String base() {
		return config.getOrDefault(prefix + "_API_BASE", prefix.equals("FTC") ? FTC_DEFAULT_BASE : FRC_DEFAULT_BASE);
	}

	private int delaySeconds() {
		String d = config.get(prefix + "_API_DELAY");
		return d == null ? 1 : Integer.parseInt(d);
	}

	/** fetchFromAPI: GET with basic auth, then a pause (rate limiting, as the Perl sleeps). */
	String fetch(String path) throws Exception {
		String url = base() + "/" + path;
		String auth = config.get(prefix + "_API_USER") + ":" + config.get(prefix + "_API_TOKEN");
		HttpRequest req = HttpRequest.newBuilder(URI.create(url))
			.header("If-Modified-Since", "")
			.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8)))
			.GET().build();
		HttpResponse<String> resp;
		try {
			resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (IOException | InterruptedException e) {
			throw new FetchError("Error fetching " + url + ": " + e.getMessage());
		}
		if (resp.statusCode() >= 400) {
			String reason = reasonPhrase(resp.statusCode());
			throw new FetchError("Error fetching " + url + ": " + reason);
		}
		int delay = delaySeconds();
		if (delay > 0) {
			Thread.sleep(delay * 1000L);
		}
		return resp.body();
	}

	/** writeFileFromAPI: writes one file, or numbered page files when the response is paginated. Returns files written. */
	int writeFileFromAPI(String path, String file) throws Exception {
		String content = fetch(path);
		int pages = 1;
		int written = 0;
		if (EMPTY.matcher(content).find()) {
			return written;
		}
		Matcher pm = PAGE_TOTAL.matcher(content);
		if (pm.find()) {
			pages = Integer.parseInt(pm.group(1));
		}
		if (pages > 1) {
			writeSingle(file, "{\"pageTotal\":" + pages + "}\n");
			written++;
			String pageFile = file.replaceAll("(\\.[0-9]+)?\\.json", ".1.json");
			writeSingle(pageFile, content);
			written++;
			for (int i = 2; i <= pages; i++) {
				String pagePath = path + (path.contains("?") ? "&" : "?") + "page=" + i;
				content = fetch(pagePath);
				writeSingle(file.replaceAll("(\\.[0-9]+)?\\.json", "." + i + ".json"), content);
				written++;
			}
		} else {
			writeSingle(file, content);
			written++;
		}
		return written;
	}

	/** writeSingle (DB mode): one apijson row per file, keyed by the event and file part of the name. */
	void writeSingle(String fileName, String contents) throws Exception {
		Matcher m = API_FILE.matcher(fileName);
		if (!m.matches()) {
			throw new IllegalStateException("Unexpected api file name " + fileName);
		}
		Map<String, Object> row = new HashMap<>();
		row.put("event", m.group(1));
		row.put("file", m.group(2));
		row.put("json", contents);
		db.upsert(conn, site, "apijson", row);
		conn.commit();
	}

}
