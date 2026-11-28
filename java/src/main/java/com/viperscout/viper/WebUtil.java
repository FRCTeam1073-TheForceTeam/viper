package com.viperscout.viper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;

/** Port of pm/webutil.pm error/badRequest/redirect. */
public final class WebUtil {
	private WebUtil() {
	}

	/** Matches webutil.pm error(): JSON if Accept mentions application/json, else HTML. */
	public static void error(HttpServletRequest req, HttpServletResponse resp, String title, String help, int status)
			throws IOException {
		resp.setStatus(status);
		String accept = req.getHeader("Accept");
		if (accept != null && accept.contains("application/json")) {
			resp.setContentType("application/json; charset=UTF-8");
			PrintWriter out = resp.getWriter();
			out.print("{\"details\":" + jsonString(help == null ? "" : help) + ",\"error\":" + jsonString(title) + "}\n");
		} else {
			resp.setContentType("text/html; charset=UTF-8");
			PrintWriter out = resp.getWriter();
			out.print("<!DOCTYPE html>\n<html>\n<head>\n<meta charset=UTF-8>\n<title>" + htmlEscape(title)
				+ "</title>\n</head>\n<body>\n<h1 style=color:red>" + htmlEscape(title) + "</h1>\n<pre>"
				+ htmlEscape(help == null ? "" : help) + "</pre>\n</body>\n</html>\n");
		}
	}

	public static void badRequest(HttpServletRequest req, HttpServletResponse resp, String title, String help)
			throws IOException {
		error(req, resp, title, help, 400);
	}

	/** Matches the "Status: 302" + Location redirects used throughout the CGIs. */
	public static void redirect(HttpServletResponse resp, String location) throws IOException {
		resp.setStatus(302);
		resp.setHeader("Location", location);
	}

	public static String htmlEscape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
			.replace("\"", "&quot;").replace("'", "&#39;");
	}

	static String jsonString(String s) {
		StringBuilder b = new StringBuilder("\"");
		for (char c : s.toCharArray()) {
			switch (c) {
				case '"' -> b.append("\\\"");
				case '\\' -> b.append("\\\\");
				case '\n' -> b.append("\\n");
				case '\r' -> b.append("\\r");
				case '\t' -> b.append("\\t");
				default -> {
					if (c < 0x20) {
						b.append(String.format("\\u%04x", (int) c));
					} else {
						b.append(c);
					}
				}
			}
		}
		return b.append('"').toString();
	}
}
