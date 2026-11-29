package com.viperscout.viper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.logging.Logger;

/**
 * Rejects every request that did not come through Apache. The servlets do no authorization of their own
 * and trust X-Remote-User, so Apache proves itself by sending BACKEND_SECRET from local.conf.
 * Without a configured secret, every request is rejected.
 */
@WebFilter("/*")
public class BackendSecretFilter extends HttpFilter {
	static final String HEADER = "X-Viper-Backend-Secret";
	private static final Logger LOG = Logger.getLogger(BackendSecretFilter.class.getName());

	@Override
	protected void doFilter(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
			throws IOException, ServletException {
		String expected = Backend.config().get("BACKEND_SECRET");
		if (expected == null) {
			LOG.severe("BACKEND_SECRET is not set in local.conf, so all requests are rejected");
		}
		if (!matches(expected, req.getHeader(HEADER))) {
			WebUtil.error(req, resp, "Forbidden", "", 403);
			return;
		}
		chain.doFilter(req, resp);
	}

	/** Whether the sent value is the configured secret. The comparison takes constant time. */
	static boolean matches(String expected, String sent) {
		if (expected == null || expected.isEmpty() || sent == null) {
			return false;
		}
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), sent.getBytes(StandardCharsets.UTF_8));
	}
}
