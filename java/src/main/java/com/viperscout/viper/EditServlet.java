package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/edit.cgi: replace one <event>.<type>.csv, or delete it. */
@MultipartConfig(maxFileSize = PostBody.MAX_BYTES, maxRequestSize = PostBody.MAX_BYTES)
@WebServlet("/admin/edit.cgi")
public class EditServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String file = param(req, "file");
		String csv = req.getParameter("csv");
		String delete = req.getParameter("delete");
		ParamaterValidator.validateCsvFileName(file);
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
		ParamaterValidator.validateCsv(csv);
		try (Connection c = db.connection()) {
			DbImport.importCsvFile(db, c, site, file, csv, true);
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
	}
}
