package com.viperscout.viper;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/**
 * Replays cases recorded from the real pm/csv.pm (src/test/resources/csv-golden.txt).
 * Regenerate with the Perl script in the parity notes if pm/csv.pm changes on purpose.
 */
class CsvGoldenTest {

	record Case(String name, boolean includeEvent, List<List<String>> rows, String expected) {
	}

	static List<Case> load() throws IOException {
		List<Case> cases = new ArrayList<>();
		try (InputStream in = CsvGoldenTest.class.getResourceAsStream("/csv-golden.txt")) {
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			String[] lines = text.split("\n", -1);
			int i = 0;
			while (i < lines.length) {
				if (!lines[i].startsWith("CASE ")) {
					i++;
					continue;
				}
				String[] head = lines[i].split(" ");
				String name = head[1];
				boolean inc = head[2].equals("1");
				i++;
				List<List<String>> rows = new ArrayList<>();
				while (!lines[i].equals("EXPECT")) {
					List<String> cells = new ArrayList<>();
					for (String cell : lines[i].split("\t", -1)) {
						cells.add(cell.equals("\\N") ? null : cell);
					}
					rows.add(cells);
					i++;
				}
				i++; // EXPECT
				StringBuilder exp = new StringBuilder();
				while (!lines[i].equals("END")) {
					exp.append(lines[i]).append('\n');
					i++;
				}
				i++; // END
				cases.add(new Case(name, inc, rows, exp.toString()));
			}
		}
		return cases;
	}

	@TestFactory
	Stream<DynamicTest> matchesPerlCsvPm() throws IOException {
		return load().stream().map(c -> dynamicTest(c.name(), () -> {
			List<String> headers = c.rows().get(0).stream().map(h -> h == null ? "" : h).toList();
			List<List<String>> data = c.rows().subList(1, c.rows().size());
			String actual = new Csv(headers, data).toString(c.includeEvent());
			assertEquals(c.expected(), actual);
		}));
	}
}
