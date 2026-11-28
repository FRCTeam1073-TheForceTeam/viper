package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;

/** /admin/ftc-api-season.cgi: fetch an FTC season (for example 2026-27) from the FTC API. */
@MultipartConfig
@WebServlet("/admin/ftc-api-season.cgi")
public class FtcSeasonServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		Config config = Backend.config();
		if (!FirstApi.configured("FTC", config)) {
			WebUtil.error(req, resp, FirstApi.missingTitle("FTC", config), FtcEventServlet.CREDENTIALS_HELP, 500);
			return;
		}
		String season = param(req, "season");
		if (season == null) {
			WebUtil.error(req, resp, "Missing year", null, 500);
			return;
		}
		if (!season.matches("^20[0-9]{2}-[0-9]{2}$")) {
			WebUtil.error(req, resp, "Malformed year", season, 500);
			return;
		}
		String year = season.substring(0, 4);

		Db db = db();
		String site = db.site(host(req));
		int written = 0;
		try (Connection c = db.connection()) {
			FirstApi api = new FirstApi("FTC", config, db, c, site);
			String[][] fetches = {
				{year, season + ".season"},
				{year + "/events", season + ".events"},
			};
			for (String[] f : fetches) {
				try {
					written += api.writeFileFromAPI(f[0], "../data/" + f[1] + ".json");
				} catch (FirstApi.FetchError e) {
					WebUtil.error(req, resp, "FTC API Error",
						e.getMessage() + "\n\n\n\nRefresh this page to try fetching from the API again.", 500);
					return;
				}
			}
		}
		if (written == 0) {
			WebUtil.error(req, resp, "API returned no data", null, 500);
			return;
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/api-events.html#" + season));
	}
}
