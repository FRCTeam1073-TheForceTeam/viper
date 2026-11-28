package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Pattern;

/**
	* /season-scouting.cgi?season= (or year=): all scouting rows for a season as one CSV.
	* The Perl version merges files, which only exists in file mode. The DB version queries the
	* season's scouting table, which holds the same rows as the file.cgi combined.scouting path.
	*/
@WebServlet("/season-scouting.cgi")
public class SeasonScoutingServlet extends ViperServlet {
	static final Pattern SEASON = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?$");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String season = param(req, "season");
		if (season == null) {
			season = param(req, "year");
		}
		if (season == null) {
			WebUtil.error(req, resp, "Missing season", null, 500);
			return;
		}
		if (!SEASON.matcher(season).matches()) {
			WebUtil.error(req, resp, "Malformed season", season, 500);
			return;
		}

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
