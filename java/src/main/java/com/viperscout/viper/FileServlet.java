package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
	* /file.cgi?file=: the DB-mode file server. Apache rewrites /data/*.csv|json|jpg and the
	* local.* / background.png / logo.png files here. Dispatch order matches file.cgi.
	*/
@WebServlet("/file.cgi")
public class FileServlet extends ViperServlet {
	static final Pattern LOCAL_JS = Pattern.compile("local\\.js$");
	static final Pattern LOCAL_CSS = Pattern.compile("local\\.css$");
	static final Pattern BACKGROUND_PNG = Pattern.compile("(local|background|local\\.background)\\.png$");
	static final Pattern LOGO_PNG = Pattern.compile("logo\\.png$");
	static final Pattern CSV = Pattern.compile("\\.csv$");
	static final Pattern JSON = Pattern.compile("\\.json$");
	static final Pattern JPG = Pattern.compile("\\.jpg$");

	static final Pattern SITE_CONF_PREFIX = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?/");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String file = param(req, "file");
		ParamaterValidator.validateFileName(file);
		String site = db().site(host(req));

		if (LOCAL_JS.matcher(file).find()) {
			siteText(resp, site, "local_js", "text/javascript; charset=UTF-8");
		} else if (LOCAL_CSS.matcher(file).find()) {
			siteText(resp, site, "local_css", "text/css; charset=UTF-8");
		} else if (BACKGROUND_PNG.matcher(file).find()) {
			sitePng(resp, site, "background_image", "background.png");
		} else if (LOGO_PNG.matcher(file).find()) {
			sitePng(resp, site, "logo_image", "logo.png");
		} else if (CSV.matcher(file).find()) {
			csv(resp, site, file);
		} else if (JSON.matcher(file).find()) {
			if (SITE_CONF_PREFIX.matcher(file).find()) {
				siteConf(resp, site, file);
			} else {
				apiJson(resp, file);
			}
		} else if (JPG.matcher(file).find()) {
			image(resp, site, file);
		} else {
			NotFound.send(resp);
		}
	}

	private void siteText(HttpServletResponse resp, String site, String column, String type) throws Exception {
		String value = null;
		try (Connection c = db().connection();
				PreparedStatement ps = c.prepareStatement("SELECT `" + column + "` FROM `sites` WHERE `site`=?")) {
			ps.setString(1, site);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					value = rs.getString(1);
				}
			}
		}
		resp.setContentType(type);
		if (value != null) {
			resp.getOutputStream().write(value.getBytes(StandardCharsets.UTF_8));
		}
	}

	/** DB image for the site if present and truthy (non-empty, not "0"), else www/<diskName>. */
	private void sitePng(HttpServletResponse resp, String site, String column, String diskName) throws Exception {
		byte[] data = null;
		try (Connection c = db().connection();
				PreparedStatement ps = c.prepareStatement("SELECT `" + column + "` FROM `sites` WHERE `site`=?")) {
			ps.setString(1, site);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					data = rs.getBytes(1);
				}
			}
		}
		if (data == null || data.length == 0 || (data.length == 1 && data[0] == '0')) {
			// Perl reads the file from disk here. A missing file dies, which becomes a 500.
			Path path = Path.of(Backend.config().getOrDefault("WWW_DIR", "."), diskName);
			data = Files.readAllBytes(path);
		}
		resp.setContentType("image/png");
		writeBytes(resp, data);
	}

	private void siteConf(HttpServletResponse resp, String site, String file) throws Exception {
		Matcher m = ParamaterValidator.validateSiteConfFileName(file);
		String season = m.group(1);
		String type = m.group(2);
		String conf = null;
		boolean found = false;
		try (Connection c = db().connection();
				PreparedStatement ps = c.prepareStatement(
					"SELECT `conf` FROM `siteconf` WHERE `site`=? AND `season`=? AND `type`=?")) {
			ps.setString(1, site);
			ps.setString(2, season);
			ps.setString(3, type);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					found = true;
					conf = rs.getString(1);
				}
			}
		}
		if (!found) {
			NotFound.send(resp);
			return;
		}
		resp.setContentType("text/json; charset=UTF-8");
		if (conf != null) {
			resp.getWriter().print(conf);
		}
	}

	private void apiJson(HttpServletResponse resp, String file) throws Exception {
		Matcher m = ParamaterValidator.validateApiFileName(file);
		String event = m.group(1);
		String name = m.group(2);
		String json = null;
		boolean found = false;
		try (Connection c = db().connection();
				PreparedStatement ps = c.prepareStatement(
					"SELECT `json` FROM `apijson` WHERE `site`='' AND `event`=? AND `file`=?")) {
			ps.setString(1, event);
			ps.setString(2, name);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					found = true;
					json = rs.getString(1);
				}
			}
		}
		if (!found) {
			NotFound.send(resp);
			return;
		}
		resp.setContentType("text/json; charset=UTF-8");
		resp.setHeader("Content-Disposition", "attachment");
		if (json != null) {
			resp.getWriter().print(json);
		}
	}

	private void image(HttpServletResponse resp, String site, String file) throws Exception {
		Matcher m = ParamaterValidator.validatePhotoFileName(file);
		String year = m.group(1);
		String team = m.group(2);
		String view = m.group(3) == null ? "" : m.group(3);
		byte[] data = null;
		boolean found = false;
		try (Connection c = db().connection();
				PreparedStatement ps = c.prepareStatement(
					"SELECT `image` FROM `images` WHERE `site`=? AND `year`=? AND `team`=? AND `view`=?")) {
			ps.setString(1, site);
			ps.setString(2, year);
			ps.setString(3, team);
			ps.setString(4, view);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					found = true;
					data = rs.getBytes(1);
				}
			}
		}
		if (!found) {
			NotFound.send(resp);
			return;
		}
		resp.setContentType("image/jpeg");
		writeBytes(resp, data);
	}

	private void csv(HttpServletResponse resp, String site, String file) throws Exception {
		Matcher m = ParamaterValidator.validateDataCsvFileName(file);
		String season = m.group(1);
		String event = m.group(2);
		String type = m.group(3);
		String seasonTable = season.replace("-", "_");
		boolean combined = event.equals("combined") && type.equals("scouting");
		String table = (type.equals("scouting") || type.equals("pit") || type.equals("subjective"))
			? seasonTable + type : type;
		String fullEvent = season + event;

		String sql = combined
			? "SELECT * FROM `" + table + "` WHERE `site`=? AND `event` LIKE ?"
			: "SELECT * FROM `" + table + "` WHERE `site`=? AND `event`=?";
		String csv;
		try (Connection c = db().connection(); PreparedStatement ps = c.prepareStatement(sql)) {
			ps.setString(1, site);
			ps.setString(2, combined ? season + "%" : fullEvent);
			try (ResultSet rs = ps.executeQuery()) {
				csv = DbRows.toCsv(rs, false);
			}
		}
		if (csv == null) {
			NotFound.send(resp);
			return;
		}
		resp.setContentType("text/plain; charset=UTF-8");
		resp.setHeader("Content-Disposition", "attachment");
		resp.getWriter().print(csv);
	}

	private static void writeBytes(HttpServletResponse resp, byte[] data) throws IOException {
		if (data == null) {
			return;
		}
		OutputStream out = resp.getOutputStream();
		out.write(data);
	}
}
