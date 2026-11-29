package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * /admin/import.cgi (DB mode): imports a JSON map of { "data/<file>": "<contents or data: URL>" }.
 * Streams an HTML progress page. The JSON is read from disk in 8192-character chunks and parsed by a small
 * state machine, the same as the Perl, so chunk boundaries behave the same way. Only the file being
 * imported is held in memory.
 */
@WebServlet("/admin/import.cgi")
public class ImportServlet extends ViperServlet {
	static final int CHUNK = 8192;
	/** The most text to hold while waiting for a key and the start of its value. */
	static final int MAX_KEY = 65536;
	/** The largest file in an import, as written in the JSON. */
	static final int MAX_FILE = 2 * 1024 * 1024;
	static final Pattern KEY = Pattern.compile("^\"([^\"]+)\"\\s*:\\s*");
	/** The event of a data/<event>.* path. A name followed by a slash is a season folder, such as data/2026-27/. */
	static final Pattern EVENT_IN_PATH = Pattern.compile("data/(20[0-9]{2}[a-z0-9\\-]++)(?!/)");
	static final Pattern DATA_URL = Pattern.compile("^data:[a-z]+/[a-z]+;base64,(.*)");

	@Override
	protected long maxUploadBytes() {
		return PostBody.MAX_IMPORT_BYTES;
	}

	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
		// The JSON is a file or a form field named json, and either way it is read from disk.
		try (PostBody body = PostBody.read(req, maxUploadBytes())) {
			PostBody.Part part = body.part("json");
			ParamaterValidator.validateImportJson(part != null && part.isFile(), part == null ? null : part.start(2));
			try (Reader source = part.reader()) {
				importJson(req, resp, source);
			}
		}
	}

	private void importJson(HttpServletRequest req, HttpServletResponse resp, Reader source) throws Exception {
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
	static class Importer {
		final Db db;
		final String site;
		final PrintWriter out;
		Connection conn;
		final StringBuilder buffer = new StringBuilder();
		/** How much of a pending value has been searched for its closing quote. */
		int scanned;
		String event = "";
		int errorCount;
		int fileCount;
		String pendingFileName = "";
		boolean pendingValue;
		/** Set while passing over the rest of a file that is over the limit. */
		boolean skipping;
		boolean isFinal;

		Importer(Db db, String site, PrintWriter out) {
			this.db = db;
			this.site = site;
			this.out = out;
		}

		void run(Reader source) throws Exception {
			char[] chunk = new char[CHUNK];
			boolean invalid = false;
			int length;
			while (!invalid && (length = fill(source, chunk)) > 0) {
				buffer.append(chunk, 0, length);
				isFinal = false;
				processKeyValuePairs();
				invalid = !pendingValue && buffer.length() > MAX_KEY;
			}
			if (invalid) {
				errorCount++;
				flushProgress("unknown", "error", "Invalid import data", null);
			} else if (!buffer.isEmpty()) {
				if (!pendingValue) {
					skipWhitespace();
					if (startsWithAny("{,}")) {
						buffer.deleteCharAt(0);
					}
					skipWhitespace();
				}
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

		/** Reads until the chunk is full or the source ends, and returns the length read. */
		private static int fill(Reader source, char[] chunk) throws IOException {
			int length = 0;
			int n;
			while (length < chunk.length && (n = source.read(chunk, length, chunk.length - length)) >= 0) {
				length += n;
			}
			return length;
		}

		private boolean startsWithAny(String chars) {
			return !buffer.isEmpty() && chars.indexOf(buffer.charAt(0)) >= 0;
		}

		/** Removes the leading characters that Java's \s matches, and also any of the given ones. */
		private void skip(String also) {
			int n = 0;
			while (n < buffer.length() && (" \t\n\u000B\f\r".indexOf(buffer.charAt(n)) >= 0
					|| also.indexOf(buffer.charAt(n)) >= 0)) {
				n++;
			}
			buffer.delete(0, n);
		}

		private void skipWhitespace() {
			skip("");
		}

		/** Port of processKeyValuePairs. */
		void processKeyValuePairs() throws Exception {
			while (true) {
				// Skip whitespace and structural characters. Inside a value they are part of the value.
				if (!pendingValue) {
					skip("{,}");
				}

				String fileName = null;
				if (!pendingFileName.isEmpty()) {
					fileName = pendingFileName;
				} else {
					Matcher km = KEY.matcher(buffer);
					if (km.lookingAt()) {
						fileName = km.group(1);
						buffer.delete(0, km.end());
					}
				}

				if (!DbImport.falsy(fileName)) {
					if (pendingValue) {
						// Resuming a value whose opening quote was already consumed.
					} else if (startsWithAny("\"")) {
						buffer.deleteCharAt(0);
						pendingValue = true;
					}

					if (pendingValue) {
						int valueEnd = closingQuote(buffer, scanned);
						if (valueEnd >= 0) {
							String value = buffer.substring(0, valueEnd);
							buffer.delete(0, valueEnd + 1);
							skipWhitespace();
							if (startsWithAny(",")) {
								buffer.deleteCharAt(0);
							}
							pendingFileName = "";
							pendingValue = false;
							scanned = 0;
							// A file that was passed over has already been reported.
							if (!skipping) {
								handleFile(fileName, value.length() > MAX_FILE ? null : value);
							}
							skipping = false;
							continue;
						}
						if (isFinal) {
							break;
						}
						// A file over the limit is reported once, and is not kept.
						if (!skipping && buffer.length() > MAX_FILE) {
							skipping = true;
							handleFile(fileName, null);
						}
						if (skipping) {
							keepEscape();
						}
						pendingFileName = fileName;
						pendingValue = true;
						scanned = buffer.length();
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

		/** Empties the buffer of a skipped value, keeping what decides whether the next character is escaped. */
		private void keepEscape() {
			int backslashes = 0;
			while (backslashes < buffer.length() && buffer.charAt(buffer.length() - 1 - backslashes) == '\\') {
				backslashes++;
			}
			buffer.setLength(0);
			if (backslashes % 2 == 1) {
				buffer.append('\\');
			}
		}

		/** Imports one file and shows the result. The value is null when the file is over the size limit. */
		private void handleFile(String fileName, String value) {
			fileCount++;
			if (!ParamaterValidator.isImportPath(fileName)) {
				errorCount++;
				flushProgress(fileName, "error", "Invalid file path", null);
				return;
			}
			Matcher em = EVENT_IN_PATH.matcher(fileName);
			if (em.find()) {
				event = em.group(1);
			}
			String error = value == null ? "File is larger than 2 MB" : processFile(fileName, unescape(value));
			if (error != null) {
				errorCount++;
				flushProgress(fileName, "error", error, null);
			} else {
				flushProgress(fileName, "success", "OK", null);
			}
		}

		/**
		 * Index of the first unescaped double quote in buffer at or after from, or -1. Escapes are counted by
		 * preceding backslashes.
		 */
		static int closingQuote(StringBuilder buffer, int from) {
			int search = from;
			while (search < buffer.length()) {
				int pos = buffer.indexOf("\"", search);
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
