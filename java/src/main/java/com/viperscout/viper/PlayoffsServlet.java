package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/playoffs.cgi: replace the alliances and, when given, the playoff schedule rows. */
@MultipartConfig
@WebServlet("/admin/playoffs.cgi")
public class PlayoffsServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String event = param(req, "event");
		if (event == null) {
			WebUtil.error(req, resp, "Missing event ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Malformed event ID", event, 500);
			return;
		}
		String alliances = req.getParameter("alliancesCsv");
		if (DbImport.falsy(alliances)) {
			WebUtil.error(req, resp, "Missing alliances CSV", null, 500);
			return;
		}
		alliances = AdminEvent.dropUndefined(AdminEvent.toLf(alliances));
		if (!AdminEvent.ALLIANCES.matcher(alliances).matches()) {
			WebUtil.error(req, resp, "Malformed alliances CSV", alliances, 500);
			return;
		}

		String schedule = req.getParameter("scheduleCsv");
		if (!DbImport.falsy(schedule)) {
			schedule = AdminEvent.toLf(schedule);
			if (!AdminEvent.PLAYOFF_SCHEDULE.matcher(schedule).matches()) {
				WebUtil.error(req, resp, "Malformed playoffs CSV", schedule, 500);
				return;
			}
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
