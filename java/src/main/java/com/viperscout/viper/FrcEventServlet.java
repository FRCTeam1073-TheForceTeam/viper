package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /admin/frc-api-event.cgi: fetch one event's FRC API data into apijson, then redirect. */
@MultipartConfig
@WebServlet("/admin/frc-api-event.cgi")
public class FrcEventServlet extends ViperServlet {
	static final Pattern FIRST = Pattern.compile("^20[0-9]{2}/?[a-zA-Z0-9\\-]+$");
	static final Pattern FIRST_PARTS = Pattern.compile("^(20[0-9]{2})/?([a-zA-Z0-9\\-]+)$");
	static final String CREDENTIALS_HELP = "FRC_API_USER=\"myusername\"\nFRC_API_TOKEN=\"myapitoken\"\n\n"
		+ "needs to be added to local.conf after registering at\n\n"
		+ "https://frc-events.firstinspires.org/services/api/register";

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		Config config = Backend.config();
		if (!FirstApi.configured("FRC", config)) {
			String missing = DbImport.falsy(config.get("FRC_API_USER")) ? "User" : "Token";
			WebUtil.error(req, resp, "Missing API " + missing, CREDENTIALS_HELP, 500);
			return;
		}
		String event = param(req, "event");
		String first = param(req, "first");
		if (event == null) {
			WebUtil.error(req, resp, "Missing event ID", null, 500);
			return;
		}
		if (!AdminEvent.EVENT.matcher(event).matches()) {
			WebUtil.error(req, resp, "Malformed event ID", event, 500);
			return;
		}
		if (first == null) {
			first = event;
		}
		if (!FIRST.matcher(first).matches()) {
			WebUtil.error(req, resp, "Malformed first event ID", first, 500);
			return;
		}
		event = event.toLowerCase();
		first = first.toLowerCase();
		Matcher fm = FIRST_PARTS.matcher(first);
		fm.matches();
		String year = fm.group(1);
		String eventId = fm.group(2);

		Db db = db();
		String site = db.site(host(req));
		int written = 0;
		try (Connection c = db.connection()) {
			FirstApi api = new FirstApi("FRC", config, db, c, site);
			try {
				written += api.writeFileFromAPI(year + "/events?eventCode=" + eventId, "../data/" + event + ".info.json");
			} catch (FirstApi.FetchError e) {
				WebUtil.error(req, resp, "FRC API Error",
					e.getMessage() + "\n\n\n\nRefresh this page to try fetching from the API again.", 500);
				return;
			}
			// Each of these is wrapped in eval in the Perl: a failure is logged and the next one runs.
			String[][] fetches = {
				{year + "/schedule/" + eventId + "?tournamentLevel=practice", "schedule.practice"},
				{year + "/schedule/" + eventId + "?tournamentLevel=qualification", "schedule.qualification"},
				{year + "/schedule/" + eventId + "?tournamentLevel=playoff", "schedule.playoff"},
				{year + "/scores/" + eventId + "/qualification", "scores.qualification"},
				{year + "/scores/" + eventId + "/playoff", "scores.playoff"},
				{year + "/teams?eventCode=" + eventId, "teams"},
				{year + "/alliances/" + eventId, "alliances"},
			};
			for (String[] f : fetches) {
				try {
					written += api.writeFileFromAPI(f[0], "../data/" + event + "." + f[1] + ".json");
				} catch (Exception e) {
					System.err.println(e.getMessage());
				}
			}
		}

		if (written == 0) {
			WebUtil.error(req, resp, "API returned no data", null, 500);
			return;
		}

		boolean scheduleExists;
		try (Connection c = db.connection();
				PreparedStatement ps = c.prepareStatement("SELECT * FROM `schedule` WHERE `site`=? AND `event`=?")) {
			ps.setString(1, site);
			ps.setString(2, event);
			try (ResultSet rs = ps.executeQuery()) {
				scheduleExists = rs.next();
			}
		}
		String target = scheduleExists
			? "/event-downloaded.html#event=" + event
			: "/import-api-event.html#event=" + event;
		WebUtil.redirect(resp, UploadServlet.location(req, target));
	}
}
