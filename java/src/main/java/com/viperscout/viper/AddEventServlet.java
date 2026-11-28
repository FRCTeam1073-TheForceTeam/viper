package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** /admin/add-event.cgi: create or update an event, its schedule and its alliances. */
@MultipartConfig
@WebServlet("/admin/add-event.cgi")
public class AddEventServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String today = LocalDate.now().toString();
		String schedule = req.getParameter("csv");
		schedule = schedule == null ? "" : schedule;
		String event = param(req, "event");
		String name = event == null ? null : event.replaceFirst("^20[0-9]{2}(-[0-9]{2})?", "");
		String paramName = param(req, "name");
		name = paramName != null ? paramName : name;
		String location = param(req, "location");
		location = location == null ? "" : location;
		String start = param(req, "start");
		start = start == null ? today : start;
		String end = param(req, "end");
		end = end == null ? today : end;

		if (event == null) {
			WebUtil.error(req, resp, "Missing event ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Malformed event ID", event, 500);
			return;
		}
		if (!start.matches("^20[0-9]{2}-[0-9]{2}-[0-9]{2}$")) {
			WebUtil.error(req, resp, "Malformed start", start, 500);
			return;
		}
		if (!end.matches("^20[0-9]{2}-[0-9]{2}-[0-9]{2}$")) {
			WebUtil.error(req, resp, "Malformed end", end, 500);
			return;
		}
		name = AdminEvent.escapeCsv(name);
		location = AdminEvent.escapeCsv(location);
		schedule = AdminEvent.toLf(schedule);
		boolean ftc = event.matches("^20[0-9]{2}-[0-9]{2}.*");
		if (!ftc && !AdminEvent.FRC_SCHEDULE.matcher(schedule).matches()) {
			WebUtil.error(req, resp, "Malformed FRC CSV", schedule, 500);
			return;
		}
		if (ftc && !AdminEvent.FTC_SCHEDULE.matcher(schedule).matches()) {
			WebUtil.error(req, resp, "Malformed FTC CSV", schedule, 500);
			return;
		}

		String alliances = req.getParameter("alliancesCsv");
		if (!DbImport.falsy(alliances)) {
			alliances = AdminEvent.dropUndefined(AdminEvent.toLf(alliances));
			if (!AdminEvent.ALLIANCES.matcher(alliances).matches()) {
				WebUtil.error(req, resp, "Malformed alliances CSV", alliances, 500);
				return;
			}
		} else {
			alliances = null;
		}

		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection()) {
			if (alliances != null) {
				AdminEvent.upsertRows(db, c, site, "alliances", alliances, event);
			}
			// Keep the existing alliance and FIRST ids when the event already has them.
			String blue = event;
			String orange = event;
			String firstInspires = event.replaceFirst("^([0-9]{4})", "$1/");
			try (PreparedStatement ps = c.prepareStatement(
				"SELECT `blue_alliance_id`, `first_inspires_id`, `orange_alliance_id` FROM `event` WHERE `site`=? AND `event`=?")) {
				ps.setString(1, site);
				ps.setString(2, event);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						blue = DbImport.falsy(rs.getString(1)) ? blue : rs.getString(1);
						firstInspires = DbImport.falsy(rs.getString(2)) ? firstInspires : rs.getString(2);
						orange = DbImport.falsy(rs.getString(3)) ? orange : rs.getString(3);
					}
				}
			}
			if (!schedule.isEmpty()) {
				// Replace the rounds present in the new schedule. Final ("f") rows are not deleted, as in the Perl.
				if (AdminEvent.PRACTICE.matcher(schedule).find()) {
					deleteRounds(c, site, event, "`match` like 'pm%'");
				}
				if (AdminEvent.QUALS.matcher(schedule).find()) {
					deleteRounds(c, site, event, "`match` like 'qm%'");
				}
				if (AdminEvent.PLAYOFF_ROUNDS.matcher(schedule).find()) {
					deleteRounds(c, site, event, "(`match` like 'qf%' OR `match` like 'sf%' OR `match` like '1p%' OR "
						+ "`match` like '2p%' OR `match` like '3p%' OR `match` like '4p%' OR `match` like '5p%')");
				}
				AdminEvent.upsertRows(db, c, site, "schedule", schedule, event);
			}
			Map<String, Object> row = new HashMap<>();
			row.put("event", event);
			row.put("name", name);
			row.put("location", location);
			row.put("start", start);
			row.put("end", end);
			row.put("blue_alliance_id", blue);
			row.put("orange_alliance_id", orange);
			row.put("first_inspires_id", firstInspires);
			db.upsert(c, site, "event", row);
			c.commit();
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/event.html#" + event));
	}

	private static void deleteRounds(Connection c, String site, String event, String condition) throws Exception {
		try (PreparedStatement ps = c.prepareStatement(
			"DELETE FROM `schedule` WHERE `site`=? AND `event`=? AND " + condition)) {
			ps.setString(1, site);
			ps.setString(2, event);
			ps.executeUpdate();
		}
	}
}
