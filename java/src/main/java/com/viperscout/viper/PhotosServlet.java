package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
	* /scout/photos.cgi (DB mode): team photos as multipart file fields named <team> or <team>-top.
	* Each image is resized with ImageMagick (convert), like the Perl, and saved in the images table.
	*/
@WebServlet("/scout/photos.cgi")
@MultipartConfig
public class PhotosServlet extends ViperServlet {
	static final Pattern SEASON = Pattern.compile("^20[0-9]{2}(-[0-9]{2})?$");
	static final Pattern TEAM_FIELD = Pattern.compile("^[0-9]+$");

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String season = param(req, "season");
		if (season == null) {
			WebUtil.error(req, resp, "Missing season", null, 500);
			return;
		}
		if (!SEASON.matcher(season).matches()) {
			WebUtil.error(req, resp, "Unexpected season", season, 500);
			return;
		}

		Db db = db();
		String site = db.site(host(req));

		// Team fields in the order they were posted, once each.
		Set<String> names = new LinkedHashSet<>();
		for (Part p : req.getParts()) {
			names.add(p.getName());
		}

		List<String> teams = new ArrayList<>();
		for (String team : names) {
			if (!TEAM_FIELD.matcher(team).matches()) {
				continue;
			}
			boolean success = false;
			for (String suffix : new String[] {"", "-top"}) {
				String param = team + suffix;
				Part part = req.getPart(param);
				if (part == null || part.getSubmittedFileName() == null) {
					continue; // not a file upload
				}
				String type = part.getContentType();
				if (type == null || !type.startsWith("image/")) {
					WebUtil.error(req, resp, "Expected image photo upload", type, 500);
					return;
				}
				byte[] image = resize(part);
				Matcher m = Pattern.compile("^([0-9]+)(?:-([a-z]+))?$").matcher(param);
				m.matches();
				Map<String, Object> row = new HashMap<>();
				row.put("year", season);
				row.put("team", m.group(1));
				row.put("view", m.group(2) == null ? "" : m.group(2));
				row.put("image", image);
				try (Connection c = db.connection()) {
					db.upsert(c, site, "images", row);
					c.commit();
				}
				success = true;
			}
			if (success) {
				teams.add(team);
			}
		}

		WebUtil.redirect(resp, UploadServlet.location(req,
			"/bot-photos.html#season=" + season + "&teams=" + String.join(",", teams)));
	}

	/** convert "in" -auto-orient -resize 1000x1000 "out", then return the output bytes. */
	static byte[] resize(Part part) throws IOException, InterruptedException {
		Path in = Files.createTempFile("viperin", ".img");
		Path out = Files.createTempFile("viperout", ".jpg");
		try {
			try (InputStream src = part.getInputStream()) {
				Files.copy(src, in, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			Files.delete(out); // convert creates the output; the Perl only names it
			Process p = new ProcessBuilder("convert", in.toString(), "-auto-orient", "-resize", "1000x1000", out.toString())
				.redirectErrorStream(true).start();
			p.getInputStream().readAllBytes();
			p.waitFor();
			if (!Files.exists(out)) {
				// The Perl dies in read_file here, which is a 500.
				throw new IOException("convert produced no image for " + part.getSubmittedFileName());
			}
			return Files.readAllBytes(out);
		} finally {
			Files.deleteIfExists(in);
			Files.deleteIfExists(out);
		}
	}
}
