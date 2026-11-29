package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/delete-event.cgi: POST only. Deletes every CSV for one event, then redirects home. */
@MultipartConfig(maxFileSize = PostBody.MAX_BYTES, maxRequestSize = PostBody.MAX_BYTES)
@WebServlet("/admin/delete-event.cgi")
public class DeleteEventServlet extends ViperServlet {
	private static final String[] TYPES = {"event", "schedule", "alliances", "pit", "subjective", "scouting"};

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		ParamaterValidator.validatePost(req.getMethod());
		String event = param(req, "event");
		ParamaterValidator.validateEvent(event);
		ParamaterValidator.validateConfirmation(event, req.getParameter("confirm"));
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
