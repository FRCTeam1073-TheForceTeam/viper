package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/delete-event.cgi: POST only. Deletes every CSV for one event, then redirects home. */
@MultipartConfig
@WebServlet("/admin/delete-event.cgi")
public class DeleteEventServlet extends ViperServlet {
	private static final String[] TYPES = {"event", "schedule", "alliances", "pit", "subjective", "scouting"};

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		if (!"POST".equals(req.getMethod())) {
			WebUtil.error(req, resp, "Deleting an event requires POST", null, 500);
			return;
		}
		String event = param(req, "event");
		if (event == null) {
			WebUtil.error(req, resp, "Missing event ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Malformed event ID", event, 500);
			return;
		}
		String confirm = req.getParameter("confirm");
		if (!event.equals(confirm == null ? "" : confirm)) {
			WebUtil.error(req, resp, "Confirmation must match the event ID", null, 500);
			return;
		}
		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			for (String type : TYPES) {
				DbImport.deleteCsvFile(c, site, event + "." + type + ".csv", false);
			}
			c.commit();
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/"));
	}
}
