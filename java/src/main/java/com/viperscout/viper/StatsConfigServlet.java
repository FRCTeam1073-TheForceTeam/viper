package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;

/** /admin/stats-config.cgi: validate and store a season's stats, team, whiteboard or predictor configuration. */
@MultipartConfig(maxFileSize = PostBody.MAX_BYTES, maxRequestSize = PostBody.MAX_BYTES)
@WebServlet("/admin/stats-config.cgi")
public class StatsConfigServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String ret = param(req, "return");
		if (ret == null) {
			ret = "/";
		}
		ParamaterValidator.validateReturnPath(ret);
		String season = param(req, "season");
		ParamaterValidator.validateSeason(season);
		String type = param(req, "type");
		ParamaterValidator.validateStatsType(type);
		String conf = param(req, "conf");
		ParamaterValidator.validateStatsConf(type, conf);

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
}
