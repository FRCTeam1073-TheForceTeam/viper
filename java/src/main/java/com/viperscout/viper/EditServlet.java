package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/edit.cgi: replace one <event>.<type>.csv, or delete it. */
@MultipartConfig
@WebServlet("/admin/edit.cgi")
public class EditServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String file = param(req, "file");
		String csv = req.getParameter("csv");
		String delete = req.getParameter("delete");
		if (file == null) {
			WebUtil.error(req, resp, "Missing file name", null, 500);
			return;
		}
		if (!AdminEvent.CSV_FILE.matcher(file).matches()) {
			WebUtil.error(req, resp, "Malformed file name", file, 500);
			return;
		}
		String event = file.replaceAll("\\.[a-z]+\\.csv$", "");
		Db db = db();
		String site = db.site(host(req));

		if (!DbImport.falsy(delete)) {
			try (Connection c = db.connection()) {
				DbImport.deleteCsvFile(c, site, file, true);
			}
			if (file.contains(".schedule.")) {
				WebUtil.redirect(resp, UploadServlet.location(req, "/"));
			} else {
				WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
			}
			return;
		}

		csv = (csv == null ? "" : csv).replaceAll("(\\r|\\n|\\r\\n)+", "\n");
		if (DbImport.falsy(csv)) {
			WebUtil.error(req, resp, "Missing CSV", null, 500);
			return;
		}
		try (Connection c = db.connection()) {
			DbImport.importCsvFile(db, c, site, file, csv, true);
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
	}
}
