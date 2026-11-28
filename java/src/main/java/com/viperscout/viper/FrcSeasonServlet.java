package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/frc-api-season.cgi: fetch a season's season, events and districts from the FRC API. */
@MultipartConfig
@WebServlet("/admin/frc-api-season.cgi")
public class FrcSeasonServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		Config config = Backend.config();
		if (!FirstApi.configured("FRC", config)) {
			String missing = DbImport.falsy(config.get("FRC_API_USER")) ? "User" : "Token";
			WebUtil.error(req, resp, "Missing API " + missing, FrcEventServlet.CREDENTIALS_HELP, 500);
			return;
		}
		String year = param(req, "year");
		if (year == null) {
			year = param(req, "season");
		}
		if (year == null) {
			WebUtil.error(req, resp, "Missing year", null, 500);
			return;
		}
		if (!year.matches("^20[0-9]{2}$")) {
			WebUtil.error(req, resp, "Malformed year", year, 500);
			return;
		}

		Db db = db();
		String site = db.site(host(req));
		int written = 0;
		try (Connection c = db.connection()) {
			FirstApi api = new FirstApi("FRC", config, db, c, site);
			String[][] fetches = {
				{year, year + ".season"},
				{year + "/events", year + ".events"},
				{year + "/districts", year + ".districts"},
			};
			for (String[] f : fetches) {
				try {
					written += api.writeFileFromAPI(f[0], "../data/" + f[1] + ".json");
				} catch (FirstApi.FetchError e) {
					WebUtil.error(req, resp, "FRC API Error",
						e.getMessage() + "\n\n\n\nRefresh this page to try fetching from the API again.", 500);
					return;
				}
			}
		}
		if (written == 0) {
			WebUtil.error(req, resp, "API returned no data", null, 500);
			return;
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/api-events.html#" + year));
	}
}
