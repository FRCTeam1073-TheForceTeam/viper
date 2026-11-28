package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/** /event-list.cgi: all events for this site as CSV, including the event column. */
@WebServlet("/event-list.cgi")
public class EventListServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		resp.setContentType("text/csv; charset=UTF-8");
		Db db = db();
		String site = db.site(host(req));
		try (Connection c = db.connection();
				PreparedStatement ps = c.prepareStatement("SELECT * FROM `event` WHERE `site`=?")) {
			ps.setString(1, site);
			try (ResultSet rs = ps.executeQuery()) {
				String csv = DbRows.toCsv(rs, true);
				if (csv != null) {
					resp.getWriter().print(csv);
				}
			}
		}
	}
}
