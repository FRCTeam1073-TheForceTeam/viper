package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.regex.Pattern;

/**
	* /season-files.cgi?season=: lists files under www/<season>/. Those are on disk and not in
	* the database. In DB mode the Perl version finds nothing, so this returns an empty list too.
	*/
@WebServlet("/season-files.cgi")
public class SeasonFilesServlet extends ViperServlet {
	static final Pattern SEASON = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?$");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String season = param(req, "season");
		if (season == null) {
			WebUtil.error(req, resp, "No season specified", null, 500);
			return;
		}
		if (!SEASON.matcher(season).matches()) {
			WebUtil.error(req, resp, "Bad season format", null, 500);
			return;
		}
		resp.setContentType("text/csv; charset=UTF-8");
	}
}
