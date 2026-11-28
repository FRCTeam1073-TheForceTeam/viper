package com.viperscout.viper;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
	* Port of webutil::notfound: a 404 with a tiny HTML body. The body is written as bytes so
	* Tomcat does not add a charset parameter, which would differ from the Perl Content-Type.
	*/
final class NotFound {
	private NotFound() {
	}

	static void send(HttpServletResponse resp) throws IOException {
		resp.setStatus(404);
		resp.setContentType("text/html");
		resp.getOutputStream().write("<h1>404 Not Found</h1>".getBytes(StandardCharsets.UTF_8));
	}
}
