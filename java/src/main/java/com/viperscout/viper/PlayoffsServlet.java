package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/playoffs.cgi: replace the alliances and, when given, the playoff schedule rows. */
@MultipartConfig(maxFileSize = PostBody.MAX_BYTES, maxRequestSize = PostBody.MAX_BYTES)
@WebServlet("/admin/playoffs.cgi")
public class PlayoffsServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String event = param(req, "event");
		ParamaterValidator.validateEvent(event);
		String alliances = req.getParameter("alliancesCsv");
		if (!DbImport.falsy(alliances)) {
			alliances = AdminEvent.dropUndefined(AdminEvent.toLf(alliances));
		}
		ParamaterValidator.validateAlliancesCsv(alliances);

		String schedule = req.getParameter("scheduleCsv");
		if (!DbImport.falsy(schedule)) {
			schedule = AdminEvent.toLf(schedule);
			ParamaterValidator.validatePlayoffScheduleCsv(schedule);
		} else {
			schedule = null;
		}

		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			AdminEvent.upsertRows(db, c, site, "alliances", alliances, event);
			if (schedule != null) {
				AdminEvent.upsertRows(db, c, site, "schedule", schedule, event);
			}
			c.commit();
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
	}
}
