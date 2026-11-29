package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * /season-files.cgi?season=: lists files under www/<season>/. Those are on disk and not in
 * the database. In DB mode the Perl version finds nothing, so this returns an empty list too.
 */
@WebServlet("/season-files.cgi")
public class SeasonFilesServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String season = param(req, "season");
		ParamaterValidator.validateSeason(season);
		resp.setContentType("text/csv; charset=UTF-8");
	}
}
