package com.viperscout.viper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;

/** /admin/stats-config.cgi: validate and store a season's stats, team, whiteboard or predictor configuration. */
@MultipartConfig
@WebServlet("/admin/stats-config.cgi")
public class StatsConfigServlet extends ViperServlet {
	static final Pattern RETURN = Pattern.compile("^/([a-z]+\\.html([#?][#?a-zA-Z0-9\\-_=&]+)?)?$");
	static final Pattern SEASON = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?$");
	static final Pattern TYPE = Pattern.compile("^(team|stats|whiteboard|predictor)$");
	static final Pattern FIELD = Pattern.compile("^[a-zA-Z0-9_\\-]+$");
	static final Pattern GRAPH = Pattern.compile("^(bar|boxplot|heatmap|stacked|stacked_percent|timeline)$");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String ret = param(req, "return");
		if (ret == null) {
			ret = "/";
		}
		if (!RETURN.matcher(ret).matches()) {
			WebUtil.error(req, resp, "Malformed return", ret, 500);
			return;
		}
		String season = param(req, "season");
		if (season == null) {
			WebUtil.error(req, resp, "Missing season", null, 500);
			return;
		}
		if (!SEASON.matcher(season).matches()) {
			WebUtil.error(req, resp, "Malformed season", season, 500);
			return;
		}
		String type = param(req, "type");
		if (type == null) {
			WebUtil.error(req, resp, "Missing type", null, 500);
			return;
		}
		if (!TYPE.matcher(type).matches()) {
			WebUtil.error(req, resp, "Type should be team or stats", null, 500);
			return;
		}
		String conf = param(req, "conf");
		if (conf == null) {
			WebUtil.error(req, resp, "Missing conf", null, 500);
			return;
		}
		JsonNode parsed = parse(conf);
		if (parsed == null) {
			WebUtil.error(req, resp, "conf not in json format", null, 500);
			return;
		}

		String[] problem = type.equals("whiteboard") ? checkWhiteboard(parsed)
			: type.equals("predictor") ? checkPredictor(parsed) : checkGraphs(parsed);
		if (problem != null) {
			WebUtil.error(req, resp, problem[0], problem[1], 500);
			return;
		}

		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			Map<String, Object> row = new HashMap<>();
			row.put("season", season);
			row.put("type", type);
			row.put("conf", conf);
			db.upsert(c, site, "siteconf", row);
			c.commit();
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/stat-config-return.html#" + ret));
	}

	/** A failed check: {title, details}. Returned, not stored, so concurrent requests cannot mix them up. */
	private static String[] fail(String title, String details) {
		return new String[] {title, details};
	}

	private static JsonNode parse(String text) {
		try {
			ObjectMapper m = new ObjectMapper();
			com.fasterxml.jackson.core.JsonParser p = m.getFactory().createParser(text);
			JsonNode node = m.readTree(p);
			if (p.nextToken() != null) {
				return null; // trailing content after the JSON value
			}
			return node == null ? com.fasterxml.jackson.databind.node.NullNode.getInstance() : node;
		} catch (Exception e) {
			return null;
		}
	}

	static String text(JsonNode n) {
		if (n == null || n.isNull() || n.isMissingNode()) {
			return "";
		}
		return n.isTextual() ? n.asText() : n.toString();
	}

	private static String[] checkWhiteboard(JsonNode parsed) {
		if (!parsed.isArray()) {
			return fail("Expected outer array", null);
		}
		for (JsonNode field : parsed) {
			if (!FIELD.matcher(text(field)).matches()) {
				return fail("Unexpected stat", text(field));
			}
		}
		return null;
	}

	private static String[] checkPredictor(JsonNode parsed) {
		if (!parsed.isObject()) {
			return fail("Expected outer map", null);
		}
		for (Iterator<Map.Entry<String, JsonNode>> it = parsed.fields(); it.hasNext();) {
			Map.Entry<String, JsonNode> e = it.next();
			JsonNode section = e.getValue();
			if (!section.isObject()) {
				return fail("Expected :{ following '" + e.getKey() + "'", null);
			}
			JsonNode data = section.get("data");
			if (data == null || !data.isArray()) {
				return fail("Expected [ following data:", null);
			}
			if (data.size() == 0) {
				return fail("Empty data array", null);
			}
			if (section.size() != 1) {
				return fail("Expected only data field", null);
			}
			for (JsonNode field : data) {
				if (!FIELD.matcher(text(field)).matches()) {
					return fail("Unexpected stat", text(field));
				}
			}
		}
		return null;
	}

	private static String[] checkGraphs(JsonNode parsed) {
		if (!parsed.isObject()) {
			return fail("Expected outer map", null);
		}
		for (Iterator<Map.Entry<String, JsonNode>> it = parsed.fields(); it.hasNext();) {
			Map.Entry<String, JsonNode> e = it.next();
			String graph = e.getKey();
			JsonNode graphConf = e.getValue();
			if (graph.isEmpty()) {
				return fail("Empty graph name", null);
			}
			if (!graphConf.isObject()) {
				return fail("Expected :{ following '" + graph + "'", null);
			}
			if (graphConf.size() != 2) {
				return fail("Expected only graph and data fields", graph);
			}
			String kind = text(graphConf.get("graph"));
			if (!GRAPH.matcher(kind).matches()) {
				return fail(graph + ".graph should be one of bar|boxplot|heatmap|stacked|stacked_percent|timeline", kind);
			}
			JsonNode data = graphConf.get("data");
			if (data == null || !data.isArray()) {
				return fail("Expected [ following data:", null);
			}
			if (data.size() == 0) {
				return fail("Empty data array", null);
			}
			for (JsonNode field : data) {
				if (!FIELD.matcher(text(field)).matches()) {
					return fail("Unexpected graph field", text(field));
				}
			}
		}
		return null;
	}
}
