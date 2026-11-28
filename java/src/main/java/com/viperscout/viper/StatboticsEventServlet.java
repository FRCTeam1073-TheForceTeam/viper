package com.viperscout.viper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** /admin/statbotics-event.cgi: store an event's Statbotics EPA data as the epa apijson file. */
@MultipartConfig
@WebServlet("/admin/statbotics-event.cgi")
public class StatboticsEventServlet extends ViperServlet {
	static final String DEFAULT_BASE = "https://api.statbotics.io/v3";
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String event = param(req, "event");
		String sbevent = param(req, "sbevent");
		if (event == null) {
			WebUtil.error(req, resp, "Missing event ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Malformed event ID", event, 500);
			return;
		}
		if (sbevent == null) {
			WebUtil.error(req, resp, "Missing sbevent ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(sbevent).matches()) {
			WebUtil.error(req, resp, "Malformed sbevent ID", sbevent, 500);
			return;
		}
		sbevent = sbevent.toLowerCase();

		Config config = Backend.config();
		String base = config.getOrDefault("STATBOTICS_BASE", DEFAULT_BASE);
		String url = base + "/team_events?event=" + sbevent + "&limit=1000";

		HttpResponse<String> response;
		try {
			response = HTTP.send(HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", "Viper Scouting").GET().build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (java.io.IOException | InterruptedException e) {
			WebUtil.error(req, resp, "Statbotics API Error",
				"Error fetching " + url + ": " + e.getMessage() + "\n\nRefresh this page to try fetching from the API again.", 500);
			return;
		}
		if (response.statusCode() >= 400) {
			WebUtil.error(req, resp, "Statbotics API Error",
				"Error fetching " + url + ": " + FirstApi.reasonPhrase(response.statusCode())
					+ "\n\nRefresh this page to try fetching from the API again.", 500);
			return;
		}
		String content = response.body();

		JsonNode data = parse(content);
		if (data == null) {
			WebUtil.error(req, resp, "Statbotics API Error", "Invalid JSON response from Statbotics API", 500);
			return;
		}
		// Perl: undef, or an empty array, means no data. Any other value is accepted.
		if (data instanceof NullNode || (data.isArray() && data.size() == 0)) {
			WebUtil.error(req, resp, "Statbotics API Error",
				"No data returned for event " + sbevent + " from Statbotics API. Verify the event code is correct.", 500);
			return;
		}

		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			Map<String, Object> row = new HashMap<>();
			row.put("event", event);
			row.put("file", "epa");
			row.put("json", content);
			db.upsert(c, site, "apijson", row);
			c.commit();
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
	}

	/** Parses one JSON value that must consume the whole body, as decode_json does. Null when it is invalid. */
	static JsonNode parse(String text) {
		if (text.isEmpty()) {
			return null;
		}
		try {
			ObjectMapper m = new ObjectMapper();
			com.fasterxml.jackson.core.JsonParser p = m.getFactory().createParser(text);
			JsonNode node = m.readTree(p);
			if (p.nextToken() != null) {
				return null;
			}
			return node == null ? NullNode.getInstance() : node;
		} catch (Exception e) {
			return null;
		}
	}
}
