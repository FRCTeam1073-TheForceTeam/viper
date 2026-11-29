package com.viperscout.viper;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.fileupload2.core.FileItemInput;
import org.apache.commons.fileupload2.core.FileItemInputIterator;
import org.apache.commons.fileupload2.core.FileUploadException;
import org.apache.commons.fileupload2.core.RequestContext;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A POST body with an upload size limit. read streams it to disk in chunks, one temporary file for each
 * part, so an upload is never held in memory as a whole. Closing deletes the files.
 *
 * A servlet that uses this must not also call getParameter or getParts, which would consume the body, and
 * must not have a MultipartConfig. Tomcat's maxPostSize does not apply here.
 *
 * pm/postbody.pm is the Perl copy: the limits, titles and help text must stay identical in both, and both
 * test suites should change together.
 */
final class PostBody implements AutoCloseable {
	/** The largest request body, 20 MB. script/www-htaccess gives Apache the same limits. */
	static final long MAX_BYTES = 20 * 1024 * 1024;
	/** The larger limit for import.cgi, 100 MB, as an event export with photos needs. */
	static final long MAX_IMPORT_BYTES = 100 * 1024 * 1024;
	/** The most parts of one upload. */
	static final int MAX_PARTS = 1000;
	/** The longest name of a urlencoded field, before decoding. */
	static final int MAX_NAME = 1024;
	/** The most of a refused body that is read and discarded. More than the largest limit. */
	static final long MAX_DISCARD = 200 * 1024 * 1024;
	private static final int CHUNK = 65536;
	private static final int MAX_PART_HEADER = 32 * 1024;
	private static final Pattern MULTIPART = Pattern.compile("^multipart/form-data\\s*(;.*)?$", Pattern.DOTALL);
	private static final Pattern URLENCODED = Pattern.compile(
		"^application/x-www-form-urlencoded\\s*(;.*)?$", Pattern.DOTALL);

	/** One part of the body. The file name and content type are null when not sent. */
	record Part(String name, String fileName, String contentType, Path path) {
		/** Whether this is an uploaded file, rather than a form field. */
		boolean isFile() {
			return fileName != null && !fileName.isEmpty();
		}

		/** The content as UTF-8 text. */
		String text() throws IOException {
			return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
		}

		/** The text of only the first bytes of the content. */
		String start(int length) throws IOException {
			try (InputStream in = Files.newInputStream(path)) {
				return new String(in.readNBytes(length), StandardCharsets.UTF_8);
			}
		}

		/** The content as a stream of UTF-8 text. */
		Reader reader() throws IOException {
			return new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8);
		}
	}

	private final List<Part> parts = new ArrayList<>();
	private final int maxParts;

	private PostBody(int maxParts) {
		this.maxParts = maxParts;
	}

	/** Refuses a body whose stated length is over the limit. An unstated length is -1. */
	static void checkSize(long contentLength, long maxBytes) throws ValidationException {
		if (contentLength > maxBytes) {
			throw tooLarge(maxBytes);
		}
	}

	static PostBody read(HttpServletRequest req, long maxBytes) throws IOException, ValidationException {
		return read(req.getContentType(), req.getContentLengthLong(), req.getInputStream(), maxBytes, MAX_PARTS);
	}

	/**
	 * Reads a multipart/form-data or urlencoded body. A body of any other content type has no parts.
	 * An unstated content length is -1.
	 */
	static PostBody read(String contentType, long contentLength, InputStream in, long maxBytes, int maxParts)
			throws IOException, ValidationException {
		checkSize(contentLength, maxBytes);
		String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
		CountingStream counted = new CountingStream(in, maxBytes);
		PostBody body = new PostBody(maxParts);
		boolean complete = false;
		try {
			if (MULTIPART.matcher(type).matches()) {
				body.readMultipart(contentType, contentLength, counted);
			} else if (URLENCODED.matcher(type).matches()) {
				body.readUrlencoded(counted);
				// The body ended before its content length.
				if (contentLength >= 0 && counted.count < contentLength) {
					throw malformed();
				}
			}
			complete = true;
			return body;
		} catch (IOException e) {
			if (counted.exceeded) {
				throw tooLarge(maxBytes);
			}
			if (e instanceof FileUploadException) {
				throw malformed();
			}
			throw e;
		} finally {
			if (!complete) {
				body.close();
			}
		}
	}

	/**
	 * Reads and discards what is left of a refused body. Apache reports its own error instead of the answer
	 * if the connection closes while it is still sending the body.
	 */
	static void discard(HttpServletRequest req) {
		try {
			discard(req.getInputStream(), MAX_DISCARD);
		} catch (IOException | IllegalStateException e) {
			// The sender has gone, or the body was already consumed as text.
		}
	}

	/** discard with another limit, for tests. */
	static void discard(InputStream in, long max) throws IOException {
		byte[] chunk = new byte[CHUNK];
		long remaining = max;
		int n;
		while (remaining > 0 && (n = in.read(chunk, 0, (int) Math.min(chunk.length, remaining))) >= 0) {
			remaining -= n;
		}
	}

	/** The parts in the order they were sent. */
	List<Part> parts() {
		return parts;
	}

	/** The first part with a name, or null. */
	Part part(String name) {
		return parts.stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
	}

	/** The first form field (not a file) with a name, or null. */
	Part field(String name) {
		return parts.stream().filter(p -> p.name().equals(name) && !p.isFile()).findFirst().orElse(null);
	}

	@Override
	public void close() throws IOException {
		for (Part p : parts) {
			Files.deleteIfExists(p.path());
		}
		parts.clear();
	}

	/** A number of bytes as text, in MB when it is a whole number of them. */
	private static String sizeText(long bytes) {
		long mb = 1024 * 1024;
		return bytes % mb == 0 ? bytes / mb + " MB" : bytes + " bytes";
	}

	private static ValidationException tooLarge(long maxBytes) {
		return new ValidationException("Upload too large", "The maximum upload size is " + sizeText(maxBytes), 413);
	}

	private static ValidationException malformed() {
		return new ValidationException("Malformed upload", "");
	}

	/** Adds a part and returns the stream to write its content to, which the caller closes. */
	private OutputStream addPart(String name, String fileName, String contentType)
			throws IOException, ValidationException {
		if (parts.size() >= maxParts) {
			throw new ValidationException("Upload too large",
				"An upload may have at most " + maxParts + " parts", 413);
		}
		Path path = Files.createTempFile("viperpost", ".upload");
		parts.add(new Part(name, fileName, contentType, path));
		return new BufferedOutputStream(Files.newOutputStream(path));
	}

	@SuppressWarnings("rawtypes")
	private void readMultipart(String contentType, long contentLength, CountingStream in)
			throws IOException, ValidationException {
		JakartaServletFileUpload upload = new JakartaServletFileUpload();
		upload.setHeaderCharset(StandardCharsets.UTF_8);
		upload.setMaxPartHeaderSize(MAX_PART_HEADER);
		RequestContext context = new RequestContext() {
			@Override
			public String getCharacterEncoding() {
				return StandardCharsets.UTF_8.name();
			}

			@Override
			public long getContentLength() {
				return contentLength;
			}

			@Override
			public String getContentType() {
				return contentType;
			}

			@Override
			public InputStream getInputStream() {
				return in;
			}

			@Override
			public boolean isMultipartRelated() {
				return false;
			}
		};
		FileItemInputIterator items = upload.getItemIterator(context);
		while (items.hasNext()) {
			FileItemInput item = items.next(); // a part without a name is skipped
			try (OutputStream out = addPart(item.getFieldName(), item.getName(), item.getContentType());
					InputStream content = item.getInputStream()) {
				content.transferTo(out);
			}
		}
		// The library accepts a body that is not multipart data, or that stops short. The Perl does not.
		in.transferTo(OutputStream.nullOutputStream());
		byte[] boundary = upload.getBoundary(contentType);
		if (!in.endsWith("--" + new String(boundary, StandardCharsets.ISO_8859_1) + "--\r\n")) {
			throw malformed();
		}
	}

	private void readUrlencoded(InputStream in) throws IOException, ValidationException {
		byte[] chunk = new byte[CHUNK];
		ByteArrayOutputStream name = new ByteArrayOutputStream(); // the current field's name, as sent
		UrlDecoder value = null; // set once the current field's = is read
		try {
			int length;
			while ((length = in.read(chunk)) >= 0) {
				for (int i = 0; i < length; i++) {
					int b = chunk[i] & 0xff;
					if (b == '&') {
						if (value == null && name.size() > 0) {
							value = startValue(name);
						}
						if (value != null) {
							value.close();
							value = null;
						}
						name.reset();
					} else if (value != null) {
						value.write(b);
					} else if (b == '=') {
						value = startValue(name);
					} else {
						name.write(b);
						if (name.size() > MAX_NAME) {
							throw malformed();
						}
					}
				}
			}
			if (value == null && name.size() > 0) {
				value = startValue(name);
			}
		} finally {
			if (value != null) {
				value.close();
			}
		}
	}

	private UrlDecoder startValue(ByteArrayOutputStream rawName) throws IOException, ValidationException {
		ByteArrayOutputStream name = new ByteArrayOutputStream();
		try (UrlDecoder decoder = new UrlDecoder(name)) {
			for (byte b : rawName.toByteArray()) {
				decoder.write(b & 0xff);
			}
		}
		return new UrlDecoder(addPart(name.toString(StandardCharsets.UTF_8), null, null));
	}

	/** Decodes percent escapes and +, one byte at a time, so that an escape may span chunks. */
	private static final class UrlDecoder implements AutoCloseable {
		private final OutputStream out;
		private final byte[] escape = new byte[3]; // the escape read so far
		private int held;

		UrlDecoder(OutputStream out) {
			this.out = out;
		}

		void write(int b) throws IOException {
			if (held > 0) {
				if (Character.digit(b, 16) >= 0) {
					escape[held++] = (byte) b;
					if (held == escape.length) {
						out.write(Character.digit(escape[1], 16) * 16 + Character.digit(escape[2], 16));
						held = 0;
					}
					return;
				}
				flushEscape(); // not an escape after all
			}
			if (b == '%') {
				escape[held++] = (byte) b;
			} else {
				out.write(b == '+' ? ' ' : b);
			}
		}

		private void flushEscape() throws IOException {
			out.write(escape, 0, held);
			held = 0;
		}

		@Override
		public void close() throws IOException {
			try (out) {
				flushEscape();
			}
		}
	}

	/**
	 * Counts the bytes read, and fails once they pass the limit, for bodies of unstated length. Also keeps
	 * the last bytes read.
	 */
	private static final class CountingStream extends FilterInputStream {
		/** Enough for the closing boundary, which is at most 70 characters and its dashes and line end. */
		private final byte[] tail = new byte[128];
		private final long max;
		long count;
		boolean exceeded;

		CountingStream(InputStream in, long max) {
			super(in);
			this.max = max;
		}

		@Override
		public int read() throws IOException {
			int b = super.read();
			if (b >= 0) {
				add(new byte[] {(byte) b}, 0, 1);
			}
			return b;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			int n = super.read(b, off, len);
			if (n > 0) {
				add(b, off, n);
			}
			return n;
		}

		private void add(byte[] b, int off, int n) throws IOException {
			count += n;
			if (count > max) {
				exceeded = true;
				throw new IOException("Request body over " + max + " bytes");
			}
			int kept = Math.min(n, tail.length);
			System.arraycopy(tail, kept, tail, 0, tail.length - kept);
			System.arraycopy(b, off + n - kept, tail, tail.length - kept, kept);
		}

		/** Whether the bytes read so far end with the text. */
		boolean endsWith(String text) {
			int length = (int) Math.min(count, tail.length);
			return new String(tail, tail.length - length, length, StandardCharsets.ISO_8859_1).endsWith(text);
		}
	}
}
