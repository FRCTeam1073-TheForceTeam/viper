package com.viperscout.viper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
	* /admin/local-config.cgi (POST): rewrites the var lines of the site's local.js. Like the Perl, it does not
	* write analyticsOptOut, and each var line has no semicolon.
	*/
@MultipartConfig
@WebServlet("/admin/local-config.cgi")
public class LocalConfigServlet extends ViperServlet {
	static final Pattern HOST = Pattern.compile("^((https?://)?)([a-zA-Z0-9\\-.:]+)(/?)$");
	static final Pattern TEAM = Pattern.compile("^\\d+$");
	static final BigInteger MAX_TEAM = BigInteger.valueOf(99999);

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		if (!"POST".equals(req.getMethod())) {
			WebUtil.error(req, resp, "POST method required", null, 500);
			return;
		}
		// ourTeam is always a key in the Perl config, even when the parameter is missing.
		String ourTeam = req.getParameter("ourTeam");
		boolean showComments = !DbImport.falsy(req.getParameter("showScoutingComments"));
		boolean showReview = !DbImport.falsy(req.getParameter("showReviewRequest"));
		List<String> hosts = new ArrayList<>();
		JsonNode hostsNode = null;
		String hostsJson = req.getParameter("transferHosts");
		if (!DbImport.falsy(hostsJson)) {
			JsonNode parsed = parseJson(hostsJson);
			if (parsed == null) {
				WebUtil.error(req, resp, "Invalid transfer hosts format", null, 500);
				return;
			}
			hostsNode = parsed;
		}

		if (ourTeam != null && !ourTeam.isEmpty()) {
			if (!TEAM.matcher(ourTeam).matches()) {
				WebUtil.error(req, resp, "ourTeam must be numeric", null, 500);
				return;
			}
			if (new BigInteger(ourTeam).compareTo(MAX_TEAM) > 0) {
				WebUtil.error(req, resp, "ourTeam must be 0-99999", null, 500);
				return;
			}
		}
		if (hostsNode != null) {
			if (!hostsNode.isArray()) {
				WebUtil.error(req, resp, "transferHosts must be an array", null, 500);
				return;
			}
			for (JsonNode h : hostsNode) {
				hosts.add(h.isTextual() ? h.asText() : h.toString());
			}
		}
		for (String host : hosts) {
			if (!HOST.matcher(host).matches()) {
				WebUtil.error(req, resp, "Invalid hostname in transferHosts: '" + host + "'", null, 500);
				return;
			}
		}

		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			String current = "";
			try (PreparedStatement ps = c.prepareStatement("SELECT `local_js` FROM `sites` WHERE `site`=?")) {
				ps.setString(1, site);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next() && rs.getString(1) != null) {
						current = rs.getString(1);
					}
				}
			}
			String updated = updateLocalJs(current, ourTeam, showComments, showReview, hosts);
			java.util.Map<String, Object> row = new java.util.HashMap<>();
			row.put("site", site);
			row.put("local_js", updated);
			db.upsert(c, site, "sites", row);
			c.commit();
		}
		resp.setStatus(302);
		resp.setHeader("Location", "../local-config.html#saved");
	}

	private static JsonNode parseJson(String text) {
		try {
			ObjectMapper m = new ObjectMapper();
			return m.readTree(text);
		} catch (Exception e) {
			return null;
		}
	}

	/** Port of updateLocalJs: drop each old var line, then append the new ones at the end. */
	static String updateLocalJs(String js, String ourTeam, boolean showComments, boolean showReview, List<String> hosts) {
		StringBuilder updates = new StringBuilder();
		js = js.replaceFirst("(?m)^var\\s+ourTeam\\s*=\\s*.*?\\n", "");
		// Perl: undef ne '' is true, so a missing ourTeam still appends "var ourTeam = ".
		if (ourTeam == null || !ourTeam.isEmpty()) {
			updates.append("var ourTeam = ").append(ourTeam == null ? "" : ourTeam).append('\n');
		}
		js = js.replaceFirst("(?m)^var\\s+showScoutingComments\\s*=\\s*.*?\\n", "");
		updates.append("var showScoutingComments = ").append(showComments ? "true" : "false").append('\n');
		js = js.replaceFirst("(?m)^var\\s+showReviewRequest\\s*=\\s*.*?\\n", "");
		updates.append("var showReviewRequest = ").append(showReview ? "true" : "false").append('\n');

		js = js.replaceFirst("(?m)^var\\s+transferHosts\\s*=\\s*\\[[\\s\\S]*?\\]\\n", "");
		updates.append("var transferHosts = [\n");
		if (!hosts.isEmpty()) {
			for (String host : hosts) {
				updates.append("\t\"").append(host).append("\",\n");
			}
			// Perl: s/,\n$/\n/ removes the last trailing comma.
			updates.setLength(updates.length() - 2);
			updates.append('\n');
		}
		updates.append("]\n");
		return js + updates;
	}
}
