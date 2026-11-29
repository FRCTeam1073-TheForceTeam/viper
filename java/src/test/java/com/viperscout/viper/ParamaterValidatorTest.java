package com.viperscout.viper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

import static com.viperscout.viper.ParamaterValidator.*;
import static org.junit.jupiter.api.Assertions.*;

/** test/perl/validate.t checks the same inputs, titles and help against pm/validate.pm. Change both together. */
class ParamaterValidatorTest {
	private static final String PHOTO_TITLE = "Photo is not 'data:image/jpeg;base64,'";
	private static final String ALLIANCES = alliances(
		"Alliance,Captain,First Pick,Second Pick,Won Quarter-Finals,Won Semi-Finals,Won Finals");

	private interface Check {
		void validate(String value) throws ValidationException;
	}

	private static void fails(String title, String help, Executable check) {
		ValidationException e = assertThrows(ValidationException.class, check, title);
		assertEquals(title, e.getMessage());
		assertEquals(help, e.getHelp(), title);
	}

	private static void passes(Check check, String... values) {
		for (String value : values) {
			assertDoesNotThrow(() -> check.validate(value), "should accept: " + value);
		}
	}

	private static void malformed(Check check, String title, String... values) {
		for (String value : values) {
			fails(title, value, () -> check.validate(value));
		}
	}

	/** A required value: null and "" are missing, anything else that does not match is malformed. */
	private static void required(Check check, String name, String... bad) {
		fails("Missing " + name, null, () -> check.validate(null));
		fails("Missing " + name, null, () -> check.validate(""));
		malformed(check, "Malformed " + name, bad);
	}

	private static String alliances(String header) {
		StringBuilder csv = new StringBuilder(header).append('\n');
		for (int i = 1; i <= 8; i++) {
			csv.append(i).append(",101,201,301,1,0,0\n");
		}
		return csv.toString();
	}

	private static void groups(Matcher m, String... expected) {
		for (int i = 0; i < expected.length; i++) {
			assertEquals(expected[i], m.group(i + 1));
		}
	}

	@Test
	void season() {
		passes(ParamaterValidator::validateSeason, "2026", "2026-27");
		required(ParamaterValidator::validateSeason, "season", "0", "26", "1999", "2026-1", "2026x", "2026\n");
	}

	@Test
	void ftcSeason() {
		passes(ParamaterValidator::validateFtcSeason, "2026-27");
		required(ParamaterValidator::validateFtcSeason, "season", "0", "2026", "2026-2", "2026-27\n");
	}

	@Test
	void year() {
		passes(ParamaterValidator::validateYear, "2026");
		required(ParamaterValidator::validateYear, "year", "0", "26", "2026-27", "2026\n");
	}

	@Test
	void date() {
		passes(v -> validateDate(v, "start"), "2026-03-01");
		required(v -> validateDate(v, "start"), "start", "0", "2026-3-1", "03/01/2026", "2026-03-01\n");
		required(v -> validateDate(v, "end"), "end", "tomorrow");
	}

	@Test
	void event() {
		passes(ParamaterValidator::validateEvent, "2026casj", "2026-27usca-cmp");
		required(ParamaterValidator::validateEvent, "event ID", "0", "2026", "casj", "2026ca_sj", "2026casj\n");
	}

	@Test
	void ftcEvent() {
		passes(ParamaterValidator::validateFtcEvent, "2026-27usca");
		required(ParamaterValidator::validateFtcEvent, "event ID", "0", "2026casj", "2026-27", "2026-27usca\n");
	}

	@Test
	void sbEvent() {
		passes(ParamaterValidator::validateSbEvent, "2026casj");
		required(ParamaterValidator::validateSbEvent, "sbevent ID", "0", "casj", "2026casj\n");
	}

	@Test
	void firstEvent() throws Exception {
		groups(validateFirstEvent("2026casj"), "2026", "casj");
		groups(validateFirstEvent("2026/CASJ"), "2026", "CASJ");
		required(ParamaterValidator::validateFirstEvent, "first event ID", "0", "2026", "2026//casj", "2026casj\n");
	}

	@Test
	void confirmation() {
		assertDoesNotThrow(() -> validateConfirmation("2026casj", "2026casj"));
		for (String confirm : new String[] {null, "", "2026other"}) {
			fails("Confirmation must match the event ID", null, () -> validateConfirmation("2026casj", confirm));
		}
	}

	@Test
	void team() {
		assertTrue(isTeam("1678"));
		assertTrue(isTeam("0"));
		for (String bad : new String[] {null, "", "a", "1678-top", "1678\n"}) {
			assertFalse(isTeam(bad), "not a team: " + bad);
		}
		passes(ParamaterValidator::validateTeam, "0", "1678");
		required(ParamaterValidator::validateTeam, "team", "a", "-1", "1678\n");
	}

	@Test
	void ourTeam() {
		passes(ParamaterValidator::validateOurTeam, null, "", "0", "99999");
		malformed(ParamaterValidator::validateOurTeam, "Malformed team", "abc", "1\n");
		for (String big : new String[] {"100000", "99999999999999999999"}) {
			fails("ourTeam must be 0-99999", null, () -> validateOurTeam(big));
		}
	}

	@Test
	void match() {
		passes(ParamaterValidator::validateMatch, "qm1", "1p3", "pm12");
		required(ParamaterValidator::validateMatch, "match name", "0", "qm", "12", "QM1", "qm1\n");
	}

	@Test
	void fileName() {
		passes(ParamaterValidator::validateFileName, "0", "anything");
		fails("Missing file name", null, () -> validateFileName(null));
		fails("Missing file name", null, () -> validateFileName(""));
	}

	@Test
	void csvFileName() {
		for (String type : new String[] {"scouting", "pit", "subjective", "event", "schedule", "alliances"}) {
			passes(ParamaterValidator::validateCsvFileName, "2026casj." + type + ".csv");
		}
		passes(ParamaterValidator::validateCsvFileName, "2026-27usca.scouting.csv");
		required(ParamaterValidator::validateCsvFileName, "file name",
			"0", "2026casj.csv", "../2026casj.pit.csv", "2026casj.pit.csv\n");
		// Only the data file types, so that a file name cannot select any other table.
		for (String type : new String[] {"sites", "images", "siteconf", "apijson", "other", "pitx", "xpit", "PIT"}) {
			String file = "2026casj." + type + ".csv";
			fails("Malformed file name", file, () -> validateCsvFileName(file));
		}
	}

	@Test
	void dataCsvFileName() throws Exception {
		groups(validateDataCsvFileName("2026casj.pit.csv"), "2026", "casj", "pit");
		groups(validateDataCsvFileName("2026-27usca.scouting.csv"), "2026-27", "usca", "scouting");
		groups(validateDataCsvFileName("2026combined.scouting.csv"), "2026", "combined", "scouting");
		required(ParamaterValidator::validateDataCsvFileName, "file name",
			"0", "2026casj.other.csv", "2026.pit.csv", "2026casj.pit.csv\n");
	}

	@Test
	void photoFileName() throws Exception {
		groups(validatePhotoFileName("2026/1678.jpg"), "2026", "1678", null);
		groups(validatePhotoFileName("2026-27/1678-top.jpg"), "2026-27", "1678", "top");
		required(ParamaterValidator::validatePhotoFileName, "file name",
			"0", "2026/team.jpg", "1678.jpg", "2026/1678.png", "2026/1678.jpg\n");
	}

	@Test
	void siteConfFileName() throws Exception {
		groups(validateSiteConfFileName("2026/stats.json"), "2026", "stats");
		required(ParamaterValidator::validateSiteConfFileName, "file name",
			"0", "2026/Stats.json", "2026/a/b.json", "2026/stats.json\n");
	}

	@Test
	void apiFileName() throws Exception {
		groups(validateApiFileName("2026casj.schedule.qualification.json"), "2026casj", "schedule.qualification");
		groups(validateApiFileName("2026.events.json"), "2026", "events");
		required(ParamaterValidator::validateApiFileName, "file name",
			"0", "2026casj.json", "casj.teams.json", "2026casj.teams.json\n");
	}

	@Test
	void importPath() {
		for (String good : new String[] {"data/2026casj.pit.csv", "/data/2026/1678.jpg", "data/a.json",
				"/data/2026/2026-27usca.scouting.csv", "data/2026-27/1678.jpg", "/data/2026-27/1678-top.jpg",
				"data/2026casj.scouting.csv", "data/2026casj.subjective.csv",
				"data/2026casj.event.csv", "data/2026casj.schedule.csv", "data/2026casj.alliances.csv"}) {
			assertTrue(isImportPath(good), good);
		}
		for (String bad : new String[] {null, "", "data/../x.csv", "data/2026casj.pit.exe", "x/a.csv", "data/a.json\n",
				"data/2026casj.sites.csv", "data/2026casj.images.csv", "data/2026casj.pitx.csv", "data/2026casj.x.pit.csv",
				"data/sites.csv", "data/2026/lovat.csv", "data/casj.pit.csv", "data/2026casj.pit.csv\n",
				"data/2026-/1678.jpg", "data/2026-2/1678.jpg", "data/2026-277/1678.jpg", "data/2026-27-28/1678.jpg"}) {
			assertFalse(isImportPath(bad), "not an import path: " + bad);
		}
	}

	@Test
	void csv() {
		passes(ParamaterValidator::validateCsv, "a,b\n");
		for (String missing : new String[] {null, "", "0"}) {
			fails("Missing CSV", null, () -> validateCsv(missing));
		}
	}

	@Test
	void alliancesCsv() {
		passes(ParamaterValidator::validateAlliancesCsv, ALLIANCES, alliances(
			"Alliance,Captain,First Pick,Second Pick,Won Playoffs Round 1,Won Playoffs Round 2,"
				+ "Won Playoffs Round 3,Won Playoffs Round 4,Won Playoffs Round 5,Won Finals"));
		for (String missing : new String[] {null, "", "0"}) {
			fails("Missing alliances CSV", null, () -> validateAlliancesCsv(missing));
		}
		malformed(ParamaterValidator::validateAlliancesCsv, "Malformed alliances CSV",
			"Alliance\n", ALLIANCES + "\n", ALLIANCES.replace("\n", "\r\n"));
	}

	@Test
	void playoffScheduleCsv() {
		String header = "Match,R1,R2,R3,B1,B2,B3\n";
		String csv = header + "qf1,1,2,3,4,5,6\n";
		passes(ParamaterValidator::validatePlayoffScheduleCsv, csv);
		required(ParamaterValidator::validatePlayoffScheduleCsv, "playoffs CSV",
			"0", header, header + "qm1,1,2,3,4,5,6\n", csv + "\n");
	}

	@Test
	void scheduleCsv() {
		String frc = "Match,R1,R2,R3,B1,B2,B3\nqm1,1,2,3,4,5,6\n";
		String ftc = "Match,R1,R2,B1,B2\nqm1,1,2,3,4\n";
		passes(v -> validateScheduleCsv(v, false), "", frc);
		passes(v -> validateScheduleCsv(v, true), "", ftc);
		malformed(v -> validateScheduleCsv(v, false), "Malformed FRC CSV", "0", ftc, frc + "\n");
		malformed(v -> validateScheduleCsv(v, true), "Malformed FTC CSV", "0", frc, ftc + "\n");
	}

	@Test
	void uploadHeaders() {
		assertDoesNotThrow(() -> validateUploadHeaders(List.of("event", "team", "auto_score")));
		fails("Missing column", "Expected event CSV heading", () -> validateUploadHeaders(List.of("team")));
		fails("Missing column", "Expected team CSV heading", () -> validateUploadHeaders(List.of("event")));
		fails("Unexpected CSV heading", "a b", () -> validateUploadHeaders(List.of("event", "team", "a b")));
		fails("Unexpected CSV heading", "", () -> validateUploadHeaders(List.of("event", "team", "")));
	}

	@Test
	void uploadRow() {
		Map<String, Integer> columns = new LinkedHashMap<>();
		columns.put("event", 0);
		columns.put("team", 1);
		assertDoesNotThrow(() -> validateUploadRow(columns, List.of("2026casj", "1678")));
		fails("Didn't find a header row starting with 'event' before other data", null,
			() -> validateUploadRow(null, List.of("2026casj")));
		fails("Bad row size", "CSV row size (1) doesn't match heading row size(2)\nevent,team\n2026casj",
			() -> validateUploadRow(columns, List.of("2026casj")));
	}

	@Test
	void uploadPhotoFields() {
		groups(uploadPhotoField("2026/1678"), "2026", "1678");
		groups(uploadPhotoField("2026-27/1678-top"), "2026-27", "1678-top");
		for (String other : new String[] {"csv", "2026/1678-side", "2026/1678.jpg", "2026/1678\n"}) {
			assertNull(uploadPhotoField(other), "not a photo field: " + other);
		}
	}

	@Test
	void photoData() {
		passes(ParamaterValidator::validatePhotoData, "data:image/jpeg;base64,AAAA");
		fails(PHOTO_TITLE, null, () -> validatePhotoData(null));
		malformed(ParamaterValidator::validatePhotoData, PHOTO_TITLE, "", "data:image/png;base64,AAAA");
	}

	@Test
	void imageType() {
		passes(ParamaterValidator::validateImageType, "image/jpeg", "image/png");
		fails("Expected image photo upload", null, () -> validateImageType(null));
		malformed(ParamaterValidator::validateImageType, "Expected image photo upload", "", "text/plain");
	}

	@Test
	void importJson() {
		assertDoesNotThrow(() -> validateImportJson(true, null));
		assertDoesNotThrow(() -> validateImportJson(false, "{}"));
		for (String missing : new String[] {null, "", "0"}) {
			fails("Missing json", null, () -> validateImportJson(false, missing));
		}
	}

	@Test
	void post() {
		assertDoesNotThrow(() -> validatePost("POST"));
		for (String method : new String[] {null, "", "GET", "post"}) {
			fails("POST method required", null, () -> validatePost(method));
		}
	}

	@Test
	void returnPath() {
		passes(ParamaterValidator::validateReturnPath, "/", "/event.html", "/event.html#event=2026casj&a=b-c_d");
		required(ParamaterValidator::validateReturnPath, "return",
			"0", "//evil.example", "http://evil.example/", "/event.php", "/\n");
	}

	@Test
	void transferHosts() throws Exception {
		for (String none : new String[] {null, "", "0", "[]"}) {
			assertEquals(List.of(), validateTransferHosts(none));
		}
		assertEquals(List.of("a.example.com", "https://b.example.com:8080/", "5"),
			validateTransferHosts("[\"a.example.com\",\"https://b.example.com:8080/\",5]"));
		for (String bad : new String[] {"nope", " ", "[] []"}) {
			fails("Invalid transfer hosts format", null, () -> validateTransferHosts(bad));
		}
		for (String notArray : new String[] {"{}", "\"a\"", "null"}) {
			fails("transferHosts must be an array", null, () -> validateTransferHosts(notArray));
		}
		fails("Invalid hostname in transferHosts: 'a b'", null, () -> validateTransferHosts("[\"a b\"]"));
		fails("Invalid hostname in transferHosts: '[1]'", null, () -> validateTransferHosts("[[1]]"));
	}

	@Test
	void statsType() {
		passes(ParamaterValidator::validateStatsType, "team", "stats", "whiteboard", "predictor");
		required(ParamaterValidator::validateStatsType, "type", "0", "pie", "team\n");
	}

	private static void conf(String type, String conf, String title, String help) {
		fails(title, help, () -> validateStatsConf(type, conf));
	}

	@Test
	void statsConfAccepts() {
		assertDoesNotThrow(() -> validateStatsConf("whiteboard", "[\"a\",\"b_c\"]"));
		assertDoesNotThrow(() -> validateStatsConf("predictor", "{\"Auto\":{\"data\":[\"a\"]}}"));
		assertDoesNotThrow(() -> validateStatsConf("stats", "{\"x\":{\"graph\":\"bar\",\"data\":[\"a\"]}}"));
		assertDoesNotThrow(() -> validateStatsConf("team", "{}"));
	}

	@Test
	void statsConfFormat() {
		conf("stats", null, "Missing conf", null);
		conf("stats", "", "Missing conf", null);
		for (String bad : new String[] {"{nope", " ", "{} {}"}) {
			conf("stats", bad, "conf not in json format", null);
		}
	}

	@Test
	void statsConfWhiteboard() {
		conf("whiteboard", "{}", "Expected outer array", null);
		conf("whiteboard", "[\"a b\"]", "Unexpected stat", "a b");
		conf("whiteboard", "[null]", "Unexpected stat", "");
		conf("whiteboard", "[[\"a\"]]", "Unexpected stat", "[\"a\"]");
	}

	@Test
	void statsConfPredictor() {
		conf("predictor", "[]", "Expected outer map", null);
		conf("predictor", "{\"s\":1}", "Expected :{ following 's'", null);
		conf("predictor", "{\"s\":{}}", "Expected [ following data:", null);
		conf("predictor", "{\"s\":{\"data\":[]}}", "Empty data array", null);
		conf("predictor", "{\"s\":{\"data\":[\"a\"],\"x\":1}}", "Expected only data field", null);
		conf("predictor", "{\"s\":{\"data\":[\"a b\"]}}", "Unexpected stat", "a b");
	}

	@Test
	void statsConfGraphs() {
		String kinds = "x.graph should be one of bar|boxplot|heatmap|stacked|stacked_percent|timeline";
		conf("stats", "[\"a\"]", "Expected outer map", null);
		conf("stats", "{\"\":{}}", "Empty graph name", null);
		conf("stats", "{\"x\":[]}", "Expected :{ following 'x'", null);
		conf("stats", "{\"x\":{}}", "Expected only graph and data fields", "x");
		conf("stats", "{\"x\":{\"graph\":\"pie\",\"data\":[\"a\"]}}", kinds, "pie");
		conf("stats", "{\"x\":{\"other\":1,\"data\":[\"a\"]}}", kinds, "");
		conf("stats", "{\"x\":{\"graph\":\"bar\",\"data\":1}}", "Expected [ following data:", null);
		conf("stats", "{\"x\":{\"graph\":\"bar\",\"data\":[]}}", "Empty data array", null);
		conf("team", "{\"x\":{\"graph\":\"bar\",\"data\":[\"a b\"]}}", "Unexpected graph field", "a b");
	}
}
