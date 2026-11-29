package com.viperscout.viper;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Base for the CGI-compatible servlets. Mirrors the CGI conventions: webutil errors are
 * returned with their status, and an unexpected failure (a Perl die) becomes a 500.
 */
public abstract class ViperServlet extends HttpServlet {
	private static final Logger LOG = Logger.getLogger(ViperServlet.class.getName());

	/** The largest request body this servlet accepts. */
	protected long maxUploadBytes() {
		return PostBody.MAX_BYTES;
	}

	/** Request body for one CGI. Throwing a DB or config error gives a 500 response. */
	protected abstract void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception;

	@Override
	protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		try {
			// Servlets that read parameters themselves also limit chunked bodies with MultipartConfig.
			PostBody.checkSize(req.getContentLengthLong(), maxUploadBytes());
			handle(req, resp);
		} catch (ValidationException e) {
			PostBody.discard(req);
			if (!resp.isCommitted()) {
				resp.reset();
				WebUtil.error(req, resp, e.getMessage(), e.getHelp(), e.getStatus());
			}
		} catch (SQLException | IllegalStateException | IOException e) {
			LOG.log(Level.SEVERE, "Request failed: " + req.getRequestURI(), e);
			if (!resp.isCommitted()) {
				resp.reset();
				WebUtil.error(req, resp, "Internal Server Error", "", 500);
			}
		} catch (Exception e) {
			LOG.log(Level.SEVERE, "Request failed: " + req.getRequestURI(), e);
			if (!resp.isCommitted()) {
				resp.reset();
				WebUtil.error(req, resp, "Internal Server Error", "", 500);
			}
		}
	}

	/**
	 * The host the browser asked for. Apache sends it as X-Forwarded-Host, because a proxied request
	 * carries the backend's host instead. Apache sets that header itself, so a client cannot forge it.
	 */
	protected static String host(HttpServletRequest req) {
		String forwarded = req.getHeader("X-Forwarded-Host");
		if (forwarded == null || forwarded.isEmpty()) {
			return req.getHeader("Host");
		}
		// mod_proxy appends its own copy of the host, so the header can read "a, a". The first is the client's.
		return forwarded.split(",")[0].trim();
	}

	/** http or https, as Apache sends it in X-Forwarded-Proto. */
	protected static String scheme(HttpServletRequest req) {
		return "https".equalsIgnoreCase(req.getHeader("X-Forwarded-Proto")) ? "https" : "http";
	}

	protected Db db() {
		return Backend.db();
	}

	/** Parameter value, or null when absent or empty (CGI.pm returns "" which Perl treats as false). */
	protected static String param(HttpServletRequest req, String name) {
		String v = req.getParameter(name);
		return v == null || v.isEmpty() ? null : v;
	}
}
