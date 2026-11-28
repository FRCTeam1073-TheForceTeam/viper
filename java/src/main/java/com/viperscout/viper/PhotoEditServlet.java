package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /admin/photo-edit.cgi: rotate or delete one team photo (DB mode). Rotation uses jpegtran, as the Perl does. */
@MultipartConfig
@WebServlet("/admin/photo-edit.cgi")
public class PhotoEditServlet extends ViperServlet {
	static final Pattern PHOTO = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?/[0-9]+(\\-[a-z]+)?\\.jpg$");
	static final Pattern PHOTO_PARTS = Pattern.compile("^(20[0-9]{2}(?:-[0-9]{2})?)/([0-9]+)(?:\\-([a-z]+))?");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String file = param(req, "file");
		String rotateCw = req.getParameter("rotate-clockwise");
		String rotateCcw = req.getParameter("rotate-counter-clockwise");
		String delete = req.getParameter("delete");
		if (file == null) {
			WebUtil.error(req, resp, "Missing file name", null, 500);
			return;
		}
		if (!PHOTO.matcher(file).matches()) {
			WebUtil.error(req, resp, "Malformed file name", file, 500);
			return;
		}
		Matcher m = PHOTO_PARTS.matcher(file);
		m.find();
		String year = m.group(1);
		String team = m.group(2);
		String view = m.group(3) == null ? "" : m.group(3);

		Db db = db();
		String site = db.site(host(req));
		if (!DbImport.falsy(delete)) {
			try (Connection c = db.connection();
					PreparedStatement ps = c.prepareStatement(
						"DELETE FROM `images` WHERE `site`=? AND `year`=? AND `team`=? and `view`=?")) {
				ps.setString(1, site);
				ps.setString(2, year);
				ps.setString(3, team);
				ps.setString(4, view);
				ps.executeUpdate();
				c.commit();
			}
			WebUtil.redirect(resp, UploadServlet.location(req, "/photo-edit.html?"));
			return;
		}

		byte[] data;
		try (Connection c = db.connection();
				PreparedStatement ps = c.prepareStatement(
					"SELECT `image` FROM `images` WHERE `site`=? AND `year`=? AND `team`=? AND `view`=?")) {
			ps.setString(1, site);
			ps.setString(2, year);
			ps.setString(3, team);
			ps.setString(4, view);
			try (ResultSet rs = ps.executeQuery()) {
				if (!rs.next()) {
					NotFound.send(resp);
					return;
				}
				data = rs.getBytes(1);
			}
		}

		Path tmp = Files.createTempFile("viperphoto", ".jpg");
		try {
			Files.write(tmp, data == null ? new byte[0] : data);
			// The Perl ignores jpegtran's exit status, so this does too.
			if (!DbImport.falsy(rotateCw)) {
				runJpegtran("90", tmp);
			}
			if (!DbImport.falsy(rotateCcw)) {
				runJpegtran("270", tmp);
			}
			byte[] image = Files.readAllBytes(tmp);
			try (Connection c = db.connection()) {
				DbImport.importImageFile(db, c, site, file, image);
			}
		} finally {
			Files.deleteIfExists(tmp);
		}
		WebUtil.redirect(resp, UploadServlet.location(req, "/photo-edit.html#" + file));
	}

	private static void runJpegtran(String degrees, Path file) throws Exception {
		Process p = new ProcessBuilder("jpegtran", "-rotate", degrees, "-trim", "-outfile",
			file.toString(), file.toString()).redirectErrorStream(true).start();
		p.getInputStream().readAllBytes();
		p.waitFor();
	}
}
