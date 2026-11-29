package com.viperscout.viper;

/**
 * Thrown when a request parameter fails validation. ViperServlet turns it into a 400 Bad Request
 * response, with the message as the title and the help text as the details.
 */
class ValidationException extends Exception {
	private static final long serialVersionUID = 1L;

	private final String help;

	ValidationException(String title, String help) {
		super(title);
		this.help = help;
	}

	String getHelp() {
		return help;
	}
}
