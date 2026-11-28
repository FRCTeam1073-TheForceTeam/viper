package com.viperscout.viper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
	* Decodes base64 the way MIME::Base64::decode_base64 does: characters outside the alphabet are ignored,
	* and a trailing partial group is handled without error.
	*/
final class Base64Lenient {
	private Base64Lenient() {
	}

	static byte[] decode(String s) {
		StringBuilder clean = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/') {
				clean.append(c);
			}
		}
		if (clean.length() % 4 == 1) {
			clean.setLength(clean.length() - 1);
		}
		while (clean.length() % 4 != 0) {
			clean.append('=');
		}
		return Base64.getDecoder().decode(clean.toString().getBytes(StandardCharsets.US_ASCII));
	}
}
