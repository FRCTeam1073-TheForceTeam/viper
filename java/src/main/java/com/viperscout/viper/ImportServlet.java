package com.viperscout.viper;

import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
	* /admin/import.cgi (DB mode): imports a JSON map of { "data/<file>": "<contents or data: URL>" }.
	* Streams an HTML progress page. The JSON is read in 8192-character chunks and parsed by a small
	* state machine, the same as the Perl, so chunk boundaries behave the same way.
	*/
@MultipartConfig
@WebServlet("/admin/import.cgi")
public class ImportServlet extends ViperServlet {
	static final int CHUNK = 8192;
	static final Pattern KEY = Pattern.compile("^\"([^\"]+)\"\\s*:\\s*");
	static final Pattern VALID_PATH = Pattern.compile(
		"^/?data(/20[0-9]{2})?/([.a-zA-Z0-9\\-]+)\\.(json|csv|jpg|webp)$");
	static final Pattern EVENT_IN_PATH = Pattern.compile("data/(20[0-9]{2}[a-z0-9\\-]+)");
	static final Pattern DATA_URL = Pattern.compile("^data:[a-z]+/[a-z]+;base64,(.*)");

	static boolean isMultipart(HttpServletRequest req) {
		String type = req.getContentType();
		return type != null && type.toLowerCase().startsWith("multipart/");
	}

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		String json = req.getParameter("json");
		// getPart fails on non-multipart requests, so only look for a part when the body is multipart.
		Part part = isMultipart(req) ? req.getPart("json") : null;
		boolean upload = part != null && part.getSubmittedFileName() != null;
		if (!upload && DbImport.falsy(json)) {
			WebUtil.error(req, resp, "Missing data parameter: json", null, 500);
			return;
		}
		String source;
		if (upload) {
			try (java.io.InputStream in = part.getInputStream()) {
				source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
		} else {
			source = json;
		}

		resp.setContentType("text/html; charset=utf-8");
		PrintWriter out = resp.getWriter();
		out.print("<!DOCTYPE html>\n<html>\n<head>\n<title>Import Progress</title>\n<meta charset=\"UTF-8\">\n"
			+ "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n"
			+ "<link rel=stylesheet href=/main-new.css>\n<link rel=stylesheet href=/local.css>\n"
			+ "<link rel=\"stylesheet\" href=\"/import.css\">\n<script src=/jquery.min.js></script>\n"
			+ "<script src=/main.js></script>\n</head><body><main>\n<h1>Import Progress</h1>\n");

		Db db = db();
		String site = db.site(host(req));
		Importer imp = new Importer(db, site, out);
		try (Connection c = db.connection()) {
			imp.conn = c;
			imp.run(source);
		}
		out.flush();
	}

	/** Parser state, as in the Perl script's file-level variables. */
	static final class Importer {
		final Db db;
		final String site;
		final PrintWriter out;
		Connection conn;
		String buffer = "";
		String event = "";
		int errorCount;
		int fileCount;
		String pendingFileName = "";
		boolean pendingValue;
		boolean isFinal;

		Importer(Db db, String site, PrintWriter out) {
			this.db = db;
			this.site = site;
			this.out = out;
		}

		void run(String source) throws Exception {
			int pos = 0;
			while (pos < source.length()) {
				int end = Math.min(source.length(), pos + CHUNK);
				buffer += source.substring(pos, end);
				pos = end;
				isFinal = false;
				processKeyValuePairs();
			}
			if (!buffer.isEmpty()) {
				buffer = buffer.replaceFirst("^\\s*", "");
				buffer = buffer.replaceFirst("^[{,}]", "");
				buffer = buffer.replaceFirst("^\\s*", "");
				isFinal = true;
				processKeyValuePairs();
			}

			if (event.isEmpty()) {
				errorCount++;
				flushProgress("unknown", "error", "No files imported have an event name", null);
			}
			out.print("\n<p class=\"summary\">");
			String errorInfo = errorCount == 0 ? "No errors" : errorCount + " error(s)";
			String eventInfo = event.isEmpty() ? "Event: Not found" : "Event: " + event;
			out.print(WebUtil.htmlEscape(fileCount + " file(s) processed. " + errorInfo + ". " + eventInfo));
			out.print("</p>\n");
			scrollToBottom();
			if (!event.isEmpty()) {
				String link = WebUtil.htmlEscape("/event.html#" + event);
				out.print("<p class=\"event-link\"><a href=\"" + link + "\">Go to Event: " + event + "</a></p>\n");
				if (errorCount == 0) {
					out.print("<script>setTimeout(function() { window.location.href = '/event.html#" + event
						+ "'; }, 2000);</script>\n");
				}
			}
			out.print("</main></body></html>\n");
		}

		void flushProgress(String fileName, String status, String message, String contents) {
			String display = fileName.replaceFirst("^.*/", "");
			out.print("<h2>" + WebUtil.htmlEscape(display) + "</h2>\n");
			out.print("<p class=\"" + status + "\">" + WebUtil.htmlEscape(message) + "</p>\n");
			if (!DbImport.falsy(contents)) {
				out.print("<textarea readonly>" + WebUtil.htmlEscape(contents) + "</textarea>\n");
			}
			scrollToBottom();
			out.flush();
		}

		void scrollToBottom() {
			out.print("<script>window.scrollTo(0, document.body.scrollHeight);</script>\n");
		}

		/** Port of processKeyValuePairs. */
		void processKeyValuePairs() throws Exception {
			while (true) {
				buffer = buffer.replaceFirst("^\\s*", "");
				if (!buffer.isEmpty() && "{,}".indexOf(buffer.charAt(0)) >= 0) {
					buffer = buffer.substring(1).replaceFirst("^\\s*", "");
					continue;
				}

				String fileName = null;
				if (!pendingFileName.isEmpty()) {
					fileName = pendingFileName;
				} else {
					Matcher km = KEY.matcher(buffer);
					if (km.find()) {
						fileName = km.group(1);
						buffer = buffer.substring(km.end());
					}
				}

				if (!DbImport.falsy(fileName)) {
					if (pendingValue) {
						// Resuming a value whose opening quote was already consumed.
					} else if (buffer.startsWith("\"")) {
						buffer = buffer.substring(1);
						pendingValue = true;
					}

					if (pendingValue) {
						int valueEnd = closingQuote(buffer);
						if (valueEnd >= 0) {
							String value = buffer.substring(0, valueEnd);
							buffer = buffer.substring(valueEnd + 1).replaceFirst("^\\s*", "");
							if (buffer.startsWith(",")) {
								buffer = buffer.substring(1);
							}
							pendingFileName = "";
							pendingValue = false;
							value = unescape(value);
							fileCount++;
							handleFile(fileName, value);
							continue;
						}
						if (isFinal) {
							break;
						}
						pendingFileName = fileName;
						pendingValue = true;
						break;
					}
					if (isFinal) {
						break;
					}
					pendingFileName = fileName;
					pendingValue = false;
					break;
				}
				break;
			}
		}

		private void handleFile(String fileName, String value) {
			if (!VALID_PATH.matcher(fileName).matches()) {
				errorCount++;
				flushProgress(fileName, "error", "Invalid file path", null);
				return;
			}
			Matcher em = EVENT_IN_PATH.matcher(fileName);
			if (em.find()) {
				event = em.group(1);
			}
			String error = processFile(fileName, value);
			if (error != null) {
				errorCount++;
				flushProgress(fileName, "error", error, null);
			} else {
				flushProgress(fileName, "success", "OK", null);
			}
		}

		/** Index of the first unescaped double quote in buffer, or -1. Escapes are counted by preceding backslashes. */
		static int closingQuote(String buffer) {
			int search = 0;
			while (search < buffer.length()) {
				int pos = buffer.indexOf('"', search);
				if (pos < 0) {
					break;
				}
				int backslashes = 0;
				for (int j = pos - 1; j >= 0 && buffer.charAt(j) == '\\'; j--) {
					backslashes++;
				}
				if (backslashes % 2 == 0) {
					return pos;
				}
				search = pos + 1;
			}
			return -1;
		}

		/** The same ordered replacements as the Perl script. */
		static String unescape(String v) {
			v = v.replace("\\\\", "\0");
			v = v.replace("\\\"", "\"");
			v = v.replace("\\n", "\n");
			v = v.replace("\\r", "\r");
			v = v.replace("\\t", "\t");
			v = v.replace("\\b", "\b");
			v = v.replace("\\f", "\f");
			v = v.replace("\\/", "/");
			v = v.replace("\0", "\\");
			return v;
		}

		/** Returns an error message, or null on success. Only CSV and image files are stored. */
		String processFile(String fileName, String contents) {
			byte[] bytes = null;
			String text = contents;
			Matcher dm = DATA_URL.matcher(contents);
			if (dm.find()) {
				bytes = Base64Lenient.decode(dm.group(1));
			}
			try {
				if (fileName.endsWith(".csv")) {
					String csvText = bytes == null ? contents : new String(bytes, StandardCharsets.UTF_8);
					DbImport.importCsvFile(db, conn, site, fileName, csvText, false);
				} else if (fileName.endsWith(".jpg")) {
					byte[] image = bytes != null ? bytes : text.getBytes(StandardCharsets.UTF_8);
					DbImport.importImageFile(db, conn, site, fileName, image);
				}
				return null;
			} catch (Exception e) {
				return e.getMessage() == null ? e.toString() : e.getMessage();
			}
		}
	}
}
