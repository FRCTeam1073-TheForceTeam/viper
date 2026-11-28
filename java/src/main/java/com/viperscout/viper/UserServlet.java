package com.viperscout.viper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** /user.cgi: echoes the authenticated user, or "-". Apache passes it in X-Remote-User. */
@WebServlet("/user.cgi")
public class UserServlet extends ViperServlet {
	@Override
	protected void handle(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		resp.setContentType("text/plain;charset=UTF-8");
		String user = req.getHeader("X-Remote-User");
		resp.getWriter().print(user == null || user.isEmpty() ? "-" : user);
	}
}
