package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

/**
 * /admin/local-config.cgi (POST): rewrites the var lines of the site's local.js. Like the Perl, it does not
 * write analyticsOptOut, and each var line has no semicolon.
 */
@MultipartConfig(maxFileSize = PostBody.MAX_BYTES, maxRequestSize = PostBody.MAX_BYTES)
@WebServlet("/admin/local-config.cgi")
public class LocalConfigServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		ParamaterValidator.validatePost(req.getMethod());
		String ourTeam = req.getParameter("ourTeam");
		boolean showComments = !DbImport.falsy(req.getParameter("showScoutingComments"));
		boolean showReview = !DbImport.falsy(req.getParameter("showReviewRequest"));
		ParamaterValidator.validateOurTeam(ourTeam);
		List<String> hosts = ParamaterValidator.validateTransferHosts(req.getParameter("transferHosts"));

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

	/** Port of updateLocalJs: drop each old var line, then append the new ones at the end. */
	static String updateLocalJs(String js, String ourTeam, boolean showComments, boolean showReview, List<String> hosts) {
		StringBuilder updates = new StringBuilder();
		js = js.replaceFirst("(?m)^var\\s+ourTeam\\s*=\\s*.*?\\n", "");
		// A missing or empty team gets no line, because "var ourTeam = " alone is a JavaScript syntax error.
		if (ourTeam != null && !ourTeam.isEmpty()) {
			updates.append("var ourTeam = ").append(ourTeam).append('\n');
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
