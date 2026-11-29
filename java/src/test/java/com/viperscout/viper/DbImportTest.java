package com.viperscout.viper;

import org.junit.jupiter.api.Test;

import java.io.FilterReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tables that a CSV file name may select. test/perl/dbimport.t checks the same names against the
 * Perl copy. Change both together. No database is used.
 */
class DbImportTest {
	@Test
	void seasonTypesSelectTheSeasonTable() {
		for (String type : new String[] {"scouting", "pit", "subjective"}) {
			assertArrayEquals(new String[] {"2026casj", "2026" + type},
				DbImport.eventAndTable("2026casj." + type + ".csv"));
			assertArrayEquals(new String[] {"2026-27usca", "2026_27" + type},
				DbImport.eventAndTable("../data/2026-27usca." + type + ".csv"));
		}
	}

	@Test
	void otherTypesSelectTheSharedTable() {
		for (String type : new String[] {"event", "schedule", "alliances"}) {
			assertArrayEquals(new String[] {"2026casj", type},
				DbImport.eventAndTable("data/2026casj." + type + ".csv"));
		}
	}

	@Test
	void rejectsEveryOtherName() {
		for (String file : new String[] {"2026casj.sites.csv", "2026casj.images.csv", "2026casj.siteconf.csv",
				"2026casj.apijson.csv", "data/2026casj.pitx.csv", "data/2026casj.xpit.csv", "data/2026casj.PIT.csv",
				"data/2026casj.x.pit.csv", "data/2026/lovat.csv", "2026casj.csv"}) {
			IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> DbImport.eventAndTable(file), file);
			assertEquals("Unexpected csv file name " + file, e.getMessage());
		}
	}

	/** The name is checked before the connection is used, so none is needed. */
	@Test
	void deleteAndImportRejectBeforeUsingTheDatabase() {
		String file = "2026casj.sites.csv";
		assertThrows(IllegalArgumentException.class, () -> DbImport.deleteCsvFile(null, "demo", file, true));
		for (boolean delete : new boolean[] {true, false}) {
			assertThrows(IllegalArgumentException.class,
				() -> DbImport.importCsvFile(null, null, "demo", file, "event,local_js\n2026casj,x\n", delete));
		}
	}

	/** import.cgi reports the file as invalid without importing it, so no database is needed. */
	@Test
	void importServletRejectsOtherTypes() throws Exception {
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true));
		importer.run(new StringReader("{\"data/2026casj.sites.csv\": \"event,local_js\\n2026casj,x\\n\"}"));
		assertEquals(1, importer.fileCount);
		assertTrue(page.toString().contains("<h2>2026casj.sites.csv</h2>\n<p class=\"error\">Invalid file path</p>"),
			page.toString());
	}

	/** A season folder such as data/2026-27/ is not the event that was imported. JSON files are not stored. */
	@Test
	void importServletDoesNotTakeASeasonFolderAsTheEvent() throws Exception {
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true));
		importer.run(new StringReader("{\"data/2026-27usca.epa.json\": \"{}\", \"/data/2026-27/teams.json\": \"{}\"}"));
		assertEquals(0, importer.errorCount, page.toString());
		assertEquals("2026-27usca", importer.event);
	}

	/**
	 * A value much longer than the chunks, which starts with characters that are skipped between values and
	 * has escaped quotes throughout, arrives intact.
	 */
	@Test
	void importServletKeepsALongValueIntact() throws Exception {
		String stored = "{ \"a\": " + "\"b\" ".repeat(5000) + "}";
		Map<String, String> values = new LinkedHashMap<>();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(new StringWriter())) {
			@Override
			String processFile(String fileName, String contents) {
				values.put(fileName, contents);
				return null;
			}
		};
		String json = "{\"data/2026casj.long.json\": \"" + stored.replace("\"", "\\\"")
			+ "\", \"data/2026casj.after.json\": \"{}\"}";
		// A reader that returns a few characters at a time still fills whole chunks.
		importer.run(new FilterReader(new StringReader(json)) {
			@Override
			public int read(char[] chars, int offset, int length) throws IOException {
				return super.read(chars, offset, Math.min(length, 7));
			}
		});
		assertEquals(List.of("data/2026casj.long.json", "data/2026casj.after.json"), List.copyOf(values.keySet()));
		assertEquals(stored, values.get("data/2026casj.long.json"));
		assertEquals("{}", values.get("data/2026casj.after.json"));
	}

	/**
	 * A file over 2 MB is skipped, and the files around it are imported. Its escaped quotes and backslashes,
	 * split by chunks, must not be taken for its end.
	 */
	@Test
	void importServletSkipsALargeFile() throws Exception {
		int limit = ImportServlet.MAX_FILE;
		assertEquals(2 * 1024 * 1024, limit);
		Map<String, Integer> sizes = new LinkedHashMap<>();
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true)) {
			@Override
			String processFile(String fileName, String contents) {
				sizes.put(fileName, contents.length());
				return null;
			}
		};
		importer.run(new StringReader("{\"data/2026casj.big.json\": \"" + "\\\"\\\\".repeat(limit / 4 + 5000)
			+ "\", \"data/2026casj.max.json\": \"" + "m".repeat(limit)
			+ "\", \"data/2026casj.over.json\": \"" + "o".repeat(limit + 1)
			+ "\", \"data/2026casj.after.json\": \"{}\"}"));
		assertEquals(Map.of("data/2026casj.max.json", limit, "data/2026casj.after.json", 2), sizes);
		assertEquals(4, importer.fileCount);
		assertEquals(2, importer.errorCount);
		for (String name : new String[] {"big", "over"}) {
			assertTrue(page.toString().contains(
				"<h2>2026casj." + name + ".json</h2>\n<p class=\"error\">File is larger than 2 MB</p>"), name);
		}
	}

	@Test
	void importServletReportsALargeFileThatIsCutOff() throws Exception {
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true));
		importer.run(new StringReader("{\"data/2026casj.cut.json\": \"" + "c".repeat(ImportServlet.MAX_FILE + 20000)));
		assertEquals(1, importer.fileCount);
		assertEquals(1, importer.errorCount);
		assertTrue(page.toString().contains("File is larger than 2 MB"));
	}

	@Test
	void importServletStopsAtDataWithoutAKey() throws Exception {
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true));
		importer.run(new StringReader("{" + "x".repeat(100000)));
		assertEquals(0, importer.fileCount);
		assertTrue(page.toString().contains("<p class=\"error\">Invalid import data</p>"), page.toString());
	}
}
