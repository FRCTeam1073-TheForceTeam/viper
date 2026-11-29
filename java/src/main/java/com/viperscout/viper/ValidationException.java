package com.viperscout.viper;

/**
 * Thrown when a request parameter fails validation. ViperServlet turns it into a 400 Bad Request
 * response (or the given status), with the message as the title and the help text as the details.
 */
class ValidationException extends Exception {
	private static final long serialVersionUID = 1L;

	private final String help;
	private final int status;

	ValidationException(String title, String help) {
		this(title, help, 400);
	}

	ValidationException(String title, String help, int status) {
		super(title);
		this.help = help;
		this.status = status;
	}

	int getStatus() {
		return status;
	}

	String getHelp() {
		return help;
	}
}
