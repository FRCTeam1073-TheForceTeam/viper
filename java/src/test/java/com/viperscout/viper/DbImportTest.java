package com.viperscout.viper;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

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
		importer.run("{\"data/2026casj.sites.csv\": \"event,local_js\\n2026casj,x\\n\"}");
		assertEquals(1, importer.fileCount);
		assertTrue(page.toString().contains("<h2>2026casj.sites.csv</h2>\n<p class=\"error\">Invalid file path</p>"),
			page.toString());
	}

	/** A season folder such as data/2026-27/ is not the event that was imported. JSON files are not stored. */
	@Test
	void importServletDoesNotTakeASeasonFolderAsTheEvent() throws Exception {
		StringWriter page = new StringWriter();
		ImportServlet.Importer importer = new ImportServlet.Importer(null, "demo", new PrintWriter(page, true));
		importer.run("{\"data/2026-27usca.epa.json\": \"{}\", \"/data/2026-27/teams.json\": \"{}\"}");
		assertEquals(0, importer.errorCount, page.toString());
		assertEquals("2026-27usca", importer.event);
	}
}
