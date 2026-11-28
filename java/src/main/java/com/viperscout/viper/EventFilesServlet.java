package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /event-files.cgi?event=: the files that exist for one event, as /data/... paths (DB mode). */
@WebServlet("/event-files.cgi")
public class EventFilesServlet extends ViperServlet {
	static final Pattern EVENT = Pattern.compile("^20[0-9]{2}[a-zA-Z0-9\\-]+$");
	static final Pattern SEASON_PREFIX = Pattern.compile("^(20[0-9]{2}(?:-[0-9]{2})?)");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String event = param(req, "event");
		if (event == null) {
			WebUtil.error(req, resp, "No event specified", null, 500);
			return;
		}
		if (!EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Bad event format", null, 500);
			return;
		}
		Matcher sm = SEASON_PREFIX.matcher(event);
		sm.find();
		String season = sm.group(1);
		String seasonTable = season.replace("-", "_");

		resp.setContentType("text/csv; charset=UTF-8");
		Db db = db();
		String site = db.site(host(req));

		// event and season are validated above, so they are safe to place in the SQL text.
		// site is bound as a parameter. Table names come only from the validated season.
		String sql = "SELECT '/data/" + event + ".event.csv' AS `file` FROM `event` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT '/data/" + event + ".schedule.csv' AS `file` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT '/data/" + event + ".alliances.csv' AS `file` FROM `alliances` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT '/data/" + event + ".pit.csv' AS `file` FROM `" + seasonTable + "pit` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT '/data/" + event + ".subjective.csv' AS `file` FROM `" + seasonTable + "subjective` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT '/data/" + event + ".scouting.csv' AS `file` FROM `" + seasonTable + "scouting` WHERE `site`=? AND `event`=?"
			+ " UNION SELECT CONCAT('/data/" + event + ".',file,'.json') FROM `apijson` WHERE `site`='' AND `event`=?"
			+ " UNION SELECT CONCAT('/data/" + season + "/',`img`,'.jpg') AS `file` FROM ("
			+ "   SELECT DISTINCT CONCAT(`team`,'-',`view`) AS img FROM ("
			+ "     SELECT DISTINCT `R1` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "     UNION SELECT DISTINCT `R2` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "     UNION SELECT DISTINCT `R3` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "     UNION SELECT DISTINCT `B1` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "     UNION SELECT DISTINCT `B2` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "     UNION SELECT DISTINCT `B3` AS `t` FROM `schedule` WHERE `site`=? AND `event`=?"
			+ "   ) AS teams"
			+ "   JOIN `images` ON teams.t=images.team"
			+ "   WHERE images.`site`=? AND images.`year`=?"
			+ " ) AS imgs"
			+ " ORDER BY `file`";

		try (Connection c = db.connection(); PreparedStatement ps = c.prepareStatement(sql)) {
			int i = 1;
			// event-table pairs: event, schedule, alliances, pit, subjective, scouting (6 pairs)
			for (int k = 0; k < 6; k++) {
				ps.setString(i++, site);
				ps.setString(i++, event);
			}
			ps.setString(i++, event); // apijson (site is the literal '')
			for (int k = 0; k < 6; k++) { // schedule R1..B3 team lists
				ps.setString(i++, site);
				ps.setString(i++, event);
			}
			ps.setString(i++, site);
			ps.setString(i, season);
			try (ResultSet rs = ps.executeQuery()) {
				StringBuilder out = new StringBuilder();
				while (rs.next()) {
					String file = rs.getString(1);
					if (file != null) {
						out.append(file.replace("-.", ".")).append('\n');
					}
				}
				resp.getWriter().print(out);
			}
		}
	}
}
