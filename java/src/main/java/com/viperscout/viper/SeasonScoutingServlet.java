package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * /season-scouting.cgi?season= (or year=): all scouting rows for a season as one CSV.
 * The Perl version merges files, which only exists in file mode. The DB version queries the
 * season's scouting table, which holds the same rows as the file.cgi combined.scouting path.
 */
@WebServlet("/season-scouting.cgi")
public class SeasonScoutingServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String season = param(req, "season");
		if (season == null) {
			season = param(req, "year");
		}
		ParamaterValidator.validateSeason(season);

		Db db = db();
		String site = db.site(host(req));
		String table = season.replace("-", "_") + "scouting";

		resp.setContentType("text/plain; charset=utf-8");
		try (Connection c = db.connection();
				PreparedStatement ps = c.prepareStatement(
					"SELECT * FROM `" + table + "` WHERE `site`=? AND `event` LIKE ?")) {
			ps.setString(1, site);
			ps.setString(2, season + "%");
			try (ResultSet rs = ps.executeQuery()) {
				String csv = DbRows.toCsv(rs, false);
				if (csv == null) {
					WebUtil.error(req, resp, "No scouting CSV files for season", season, 500);
					return;
				}
				resp.getWriter().print(csv);
			}
		}
	}
}
