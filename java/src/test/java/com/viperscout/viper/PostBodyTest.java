package com.viperscout.viper;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The upload reader. test/perl/postbody.t checks the same bodies against the Perl copy. Change both together.
 */
class PostBodyTest {
	private static final String URLENCODED = "application/x-www-form-urlencoded";
	private static final String MULTIPART = "multipart/form-data; boundary=XyZ";
	/** Read sizes that split escapes and boundaries in different places. */
	private static final int[] CHUNKS = {1, 2, 3, 5, 7, 13, 65536};

	/** A stream that returns at most a few bytes at a time. */
	private static InputStream chunked(byte[] body, int chunk) {
		return new FilterInputStream(new ByteArrayInputStream(body)) {
			@Override
			public int read(byte[] b, int off, int len) throws IOException {
				return super.read(b, off, Math.min(len, chunk));
			}
		};
	}

	/** Bytes as a string with one character per byte, so binary content can be written in a test. */
	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.ISO_8859_1);
	}

	/** Each part as [name, file name, content type, content]. */
	private static List<List<String>> summary(PostBody body) throws IOException {
		List<List<String>> parts = new ArrayList<>();
		for (PostBody.Part p : body.parts()) {
			parts.add(Arrays.asList(p.name(), p.fileName(), p.contentType(),
				new String(Files.readAllBytes(p.path()), StandardCharsets.ISO_8859_1)));
		}
		return parts;
	}

	private static List<String> field(String name, String content) {
		return Arrays.asList(name, null, null, content);
	}

	private static PostBody read(String type, long length, InputStream in) throws Exception {
		return PostBody.read(type, length, in, PostBody.MAX_BYTES, PostBody.MAX_PARTS);
	}

	private static void parses(List<List<String>> expected, String type, String body) throws Exception {
		for (int chunk : CHUNKS) {
			byte[] sent = bytes(body);
			// Both a stated content length and an unstated one, as with a chunked request.
			for (long length : new long[] {sent.length, -1}) {
				try (PostBody parsed = read(type, length, chunked(sent, chunk))) {
					assertEquals(expected, summary(parsed), "in chunks of " + chunk);
				}
			}
		}
	}

	private static void fails(int status, String title, String help, String type, String body, long length,
			long maxBytes, int maxParts) {
		for (int chunk : CHUNKS) {
			ValidationException e = assertThrows(ValidationException.class,
				() -> PostBody.read(type, length, chunked(bytes(body), chunk), maxBytes, maxParts).close(),
				"in chunks of " + chunk);
			assertEquals(status, e.getStatus());
			assertEquals(title, e.getMessage());
			assertEquals(help, e.getHelp());
		}
	}

	private static void malformed(String type, String body, long length) {
		fails(400, "Malformed upload", "", type, body, length, PostBody.MAX_BYTES, PostBody.MAX_PARTS);
	}

	@Test
	void urlencodedFields() throws Exception {
		parses(List.of(field("csv", "event,team\n1 2"), field("2026/1678", "data:image"), field("empty", ""),
			field("bare", ""), field("x", "a=b"), field("p", "100%"), field("q", "%zz%4"), field("r", "%A")),
			URLENCODED, "csv=event%2Cteam%0A1+2&2026%2F1678=data%3Aimage&empty=&bare&&x=a=b&p=100%&q=%zz%4&r=%%41&");
		parses(List.of(field("a", "Ã©")), URLENCODED + "; charset=UTF-8", "a=%C3%A9");
		parses(List.of(), URLENCODED, "");
	}

	@Test
	void multipartFieldsAndFiles() throws Exception {
		StringBuilder all = new StringBuilder();
		for (int i = 0; i < 256; i++) {
			all.append((char) i);
		}
		String binary = all + "\r\n--Xy\r\n--";
		parses(List.of(field("season", "2026"), field("empty", ""),
			List.of("1678", "a; name=c.jpg", "image/jpeg", binary), Arrays.asList("json", "", null, "x")),
			MULTIPART,
			"--XyZ\r\nContent-Disposition: form-data; name=\"season\"\r\n\r\n2026\r\n"
				+ "--XyZ\r\nContent-Disposition: form-data; name=\"empty\"\r\n\r\n\r\n"
				+ "--XyZ\r\nContent-Disposition: form-data; name=\"1678\"; filename=\"a; name=c.jpg\"\r\n"
				+ "Content-Type: image/jpeg\r\n\r\n" + binary + "\r\n"
				+ "--XyZ\r\nContent-Disposition: form-data; name=\"json\"; filename=\"\"\r\n\r\nx\r\n"
				+ "--XyZ--\r\n");
		parses(List.of(field("a", "1")), "multipart/form-data; boundary=\"XyZ\"",
			"--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--XyZ--\r\n");
		parses(List.of(), MULTIPART, "--XyZ--\r\n");
		// A part without a name is skipped.
		parses(List.of(field("a", "2")), MULTIPART, "--XyZ\r\nContent-Type: text/plain\r\n\r\n1\r\n"
			+ "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n2\r\n--XyZ--\r\n");
		parses(List.of(), "text/plain", "a=1");
	}

	@Test
	void formFieldsAndFiles() throws Exception {
		byte[] sent = bytes("--XyZ\r\nContent-Disposition: form-data; name=\"a\"; filename=\"f\"\r\n\r\nfile\r\n"
			+ "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nfirst\r\n"
			+ "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nsecond\r\n--XyZ--\r\n");
		List<Path> paths;
		try (PostBody body = read(MULTIPART, sent.length, new ByteArrayInputStream(sent))) {
			assertTrue(body.parts().get(0).isFile());
			assertFalse(body.parts().get(1).isFile());
			assertEquals("first", body.field("a").text());
			assertEquals("file", body.part("a").text());
			assertEquals("sec", body.parts().get(2).start(3));
			assertNull(body.field("b"));
			assertNull(body.part("b"));
			paths = body.parts().stream().map(PostBody.Part::path).toList();
		}
		for (Path path : paths) {
			assertFalse(Files.exists(path), "the temporary files are deleted");
		}
	}

	@Test
	void malformedBodies() {
		malformed(URLENCODED, "a=1", 4); // shorter than its length
		malformed(URLENCODED, "n".repeat(1025) + "=1", -1);
		malformed("multipart/form-data", "x", 1);
		malformed(MULTIPART, "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1", -1);
		malformed(MULTIPART, "", 0);
		malformed(MULTIPART, "garbage", -1);
		malformed(MULTIPART, "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--XyZ", -1);
	}

	@Test
	void sizeLimit() throws Exception {
		assertEquals(20 * 1024 * 1024, PostBody.MAX_BYTES);
		assertEquals(100 * 1024 * 1024, PostBody.MAX_IMPORT_BYTES);
		assertTrue(PostBody.MAX_DISCARD > PostBody.MAX_IMPORT_BYTES);
		PostBody.checkSize(PostBody.MAX_BYTES, PostBody.MAX_BYTES);
		PostBody.checkSize(-1, PostBody.MAX_BYTES);
		for (long max : new long[] {PostBody.MAX_BYTES, PostBody.MAX_IMPORT_BYTES}) {
			ValidationException e = assertThrows(ValidationException.class, () -> PostBody.checkSize(max + 1, max));
			assertEquals(413, e.getStatus());
			assertEquals("The maximum upload size is " + max / 1024 / 1024 + " MB", e.getHelp());
		}

		try (PostBody body = PostBody.read(URLENCODED, 10, new ByteArrayInputStream(bytes("a=12345678")), 10, 10)) {
			assertEquals("12345678", body.field("a").text());
		}
		String help = "The maximum upload size is 10 bytes";
		// Refused by the stated length, and also while reading when no length is stated.
		for (long length : new long[] {11, -1}) {
			fails(413, "Upload too large", help, URLENCODED, "a=123456789", length, 10, 10);
			fails(413, "Upload too large", help, MULTIPART,
				"--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--XyZ--\r\n", length < 0 ? -1 : 60, 10, 10);
		}
	}

	@Test
	void discardReadsARefusedBodyUpToALimit() throws Exception {
		InputStream in = chunked(new byte[100], 7);
		PostBody.discard(in, 40);
		assertEquals(60, in.available());
		PostBody.discard(in, 1000);
		assertEquals(0, in.available());
	}

	@Test
	void partLimit() throws Exception {
		try (PostBody body = PostBody.read(URLENCODED, 3, new ByteArrayInputStream(bytes("a&b")), 100, 2)) {
			assertEquals(2, body.parts().size());
		}
		fails(413, "Upload too large", "An upload may have at most 2 parts", URLENCODED, "a&b&c", -1, 100, 2);
		String part = "--XyZ\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n";
		fails(413, "Upload too large", "An upload may have at most 2 parts", MULTIPART,
			part.repeat(3) + "--XyZ--\r\n", -1, 1000, 2);
	}
}
