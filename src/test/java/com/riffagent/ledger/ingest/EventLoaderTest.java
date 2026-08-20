package com.riffagent.ledger.ingest;

import com.riffagent.ledger.exception.InputAccessException;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.output.Diagnostics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the file boundary: what makes a run fail outright, and what is merely
 * a bad line to be skipped and reported.
 */
class EventLoaderTest {

    private static final String OPENED = """
            {"eventId":"e1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z",\
            "type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}""";

    private static final String CREDIT = """
            {"eventId":"e2","accountId":"a1","seq":2,"timestamp":"2026-01-02T00:00:00Z",\
            "type":"Credited","amount":"100.00"}""";

    private EventLoader loader;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        loader = new EventLoader(new EventParser());
        diagnostics = new Diagnostics();
    }

    private Path write(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Nested
    @DisplayName("unreadable input is fatal")
    class Fatal {

        @Test
        @DisplayName("a missing file fails with exit code 2")
        void missingFile(@TempDir Path dir) {
            var e = assertThrows(InputAccessException.class,
                    () -> loader.load(dir.resolve("nope.jsonl"), diagnostics));

            assertEquals(2, e.exitCode());
            assertTrue(e.getMessage().contains("nope.jsonl"),
                    "the diagnostic should name the path the user gave");
        }

        @Test
        @DisplayName("a directory in place of a file fails with exit code 2")
        void directoryInsteadOfFile(@TempDir Path dir) {
            var e = assertThrows(InputAccessException.class, () -> loader.load(dir, diagnostics));

            assertEquals(2, e.exitCode());
            assertTrue(e.getMessage().contains("directory"));
        }

        @Test
        @DisplayName("nothing is reported as skipped when the file never opens")
        void fatalFailureReportsNoSkips(@TempDir Path dir) {
            assertThrows(InputAccessException.class,
                    () -> loader.load(dir.resolve("nope.jsonl"), diagnostics));

            assertEquals(0, diagnostics.skippedLines());
        }
    }

    @Nested
    @DisplayName("malformed lines are skipped, not fatal")
    class Lenient {

        @Test
        @DisplayName("a bad line costs one event, the rest still load")
        void skipsMalformedLine(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", OPENED + "\nnot json\n" + CREDIT + "\n");

            List<AccountEvent> events = loader.load(input, diagnostics);

            assertEquals(2, events.size());
            assertEquals(1, diagnostics.skippedLines());
        }

        @Test
        @DisplayName("the diagnostic names the line number of the offending line")
        void reportsLineNumber(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", OPENED + "\nbroken\n");

            loader.load(input, diagnostics);

            assertTrue(diagnostics.warnings().get(0).contains("Line 2"),
                    "expected line 2, got: " + diagnostics.warnings().get(0));
        }

        @Test
        @DisplayName("blank lines do not shift the line numbers of later diagnostics")
        void blankLinesDoNotShiftLineNumbers(@TempDir Path dir) throws Exception {
            // Blank at line 2, so the bad line is line 3 and must be reported as 3.
            Path input = write(dir, "events.jsonl", OPENED + "\n\nbroken\n");

            loader.load(input, diagnostics);

            assertEquals(1, diagnostics.skippedLines());
            assertTrue(diagnostics.warnings().get(0).contains("Line 3"),
                    "expected line 3, got: " + diagnostics.warnings().get(0));
        }

        @Test
        @DisplayName("several bad lines are all reported, not just the first")
        void reportsEveryBadLine(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl",
                    OPENED + "\nbroken one\nbroken two\n" + CREDIT + "\nbroken three\n");

            List<AccountEvent> events = loader.load(input, diagnostics);

            assertEquals(2, events.size());
            assertEquals(3, diagnostics.skippedLines());
        }
    }

    @Nested
    @DisplayName("whitespace and empty input")
    class Whitespace {

        @Test
        @DisplayName("a blank line is not an error and is not counted as a skip")
        void blankLinesAreNotErrors(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", OPENED + "\n\n");

            assertEquals(1, loader.load(input, diagnostics).size());
            assertEquals(0, diagnostics.skippedLines());
        }

        @Test
        @DisplayName("a whitespace-only line is treated as blank, not as bad JSON")
        void whitespaceOnlyLine(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", OPENED + "\n   \n\t\n" + CREDIT + "\n");

            assertEquals(2, loader.load(input, diagnostics).size());
            assertEquals(0, diagnostics.skippedLines());
        }

        @Test
        void emptyFileLoadsNothingAndWarnsAboutNothing(@TempDir Path dir) throws Exception {
            assertTrue(loader.load(write(dir, "empty.jsonl", ""), diagnostics).isEmpty());
            assertTrue(diagnostics.isEmpty());
        }

        @Test
        @DisplayName("a file of only blank lines loads nothing and warns about nothing")
        void onlyBlankLines(@TempDir Path dir) throws Exception {
            assertTrue(loader.load(write(dir, "blanks.jsonl", "\n\n   \n\t\n"), diagnostics).isEmpty());
            assertTrue(diagnostics.isEmpty());
        }
    }

    @Nested
    @DisplayName("encoding and ordering")
    class Encoding {

        @Test
        @DisplayName("non-ASCII names survive the read as UTF-8")
        void readsUtf8(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", """
                    {"eventId":"e1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z",\
                    "type":"AccountOpened","firstName":"José","surname":"Ödegaard"}
                    """);

            var opened = (AccountEvent.AccountOpened) loader.load(input, diagnostics).get(0);

            assertEquals("Ödegaard", opened.surname());
            assertEquals("José", opened.firstName());
        }

        @Test
        @DisplayName("the loader preserves file order and leaves seq ordering to replay")
        void preservesFileOrder(@TempDir Path dir) throws Exception {
            Path input = write(dir, "events.jsonl", CREDIT + "\n" + OPENED + "\n");

            List<AccountEvent> events = loader.load(input, diagnostics);

            assertEquals("e2", events.get(0).eventId());
            assertEquals("e1", events.get(1).eventId());
        }
    }
}