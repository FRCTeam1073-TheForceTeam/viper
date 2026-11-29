package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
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

/**
 * /scout/photos.cgi (DB mode): team photos as multipart file fields named <team> or <team>-top.
 * Each image is resized with ImageMagick (convert), like the Perl, and saved in the images table.
 */
@WebServlet("/scout/photos.cgi")
public class PhotosServlet extends ViperServlet {

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		try (PostBody body = PostBody.read(req, maxUploadBytes())) {
			save(req, resp, body);
		}
	}

	private void save(HttpServletRequest req, HttpServletResponse resp, PostBody body) throws Exception {
		PostBody.Part seasonPart = body.field("season");
		String season = seasonPart == null ? null : seasonPart.text();
		ParamaterValidator.validateSeason(season);

		Db db = db();
		String site = db.site(host(req));

		// Team fields in the order they were posted, once each.
		Set<String> names = new LinkedHashSet<>();
		for (PostBody.Part p : body.parts()) {
			names.add(p.name());
		}

		List<String> teams = new ArrayList<>();
		for (String team : names) {
			if (!ParamaterValidator.isTeam(team)) {
				continue;
			}
			boolean success = false;
			for (String suffix : new String[] {"", "-top"}) {
				String param = team + suffix;
				PostBody.Part part = body.part(param);
				if (part == null || !part.isFile()) {
					continue; // not a file upload
				}
				String type = part.contentType();
				ParamaterValidator.validateImageType(type);
				byte[] image = resize(part);
				Matcher m = ParamaterValidator.TEAM_VIEW.matcher(param);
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
	static byte[] resize(PostBody.Part part) throws IOException, InterruptedException {
		Path out = Files.createTempFile("viperout", ".jpg");
		try {
			Files.delete(out); // convert creates the output; the Perl only names it
			Process p = new ProcessBuilder("convert", part.path().toString(), "-auto-orient", "-resize", "1000x1000",
				out.toString()).redirectErrorStream(true).start();
			p.getInputStream().readAllBytes();
			p.waitFor();
			if (!Files.exists(out)) {
				// The Perl dies in read_file here, which is a 500.
				throw new IOException("convert produced no image for " + part.fileName());
			}
			return Files.readAllBytes(out);
		} finally {
			Files.deleteIfExists(out);
		}
	}
}
