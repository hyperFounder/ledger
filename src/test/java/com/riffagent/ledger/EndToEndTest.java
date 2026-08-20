package com.riffagent.ledger;

import com.riffagent.ledger.ingest.EventLoader;
import com.riffagent.ledger.ingest.EventParser;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.BalanceLine;
import com.riffagent.ledger.output.BalanceWriter;
import com.riffagent.ledger.output.Diagnostics;
import com.riffagent.ledger.replay.AccountReplay;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndToEndTest {

    private String runOn(Path input, Diagnostics diagnostics) {
        var loader = new EventLoader(new EventParser());
        var replay = new AccountReplay();
        var captured = new ByteArrayOutputStream();

        List<AccountEvent> events = loader.load(input, diagnostics);
        List<BalanceLine> lines = replay.run(events, diagnostics);
        new BalanceWriter(captured).write(lines);

        return captured.toString(StandardCharsets.UTF_8);
    }

    private Path write(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    @DisplayName("sorts by surname, then firstName, then accountId, exactly one trailing newline")
    void producesSortedOutput(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"n1","accountId":"a3","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Kenji","surname":"Nakamura"}
                {"eventId":"n2","accountId":"a3","seq":2,"timestamp":"2026-01-02T00:00:00Z","type":"Debited","amount":"87.40"}
                {"eventId":"l1","accountId":"a1","seq":1,"timestamp":"2026-01-04T09:15:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
                {"eventId":"l2","accountId":"a1","seq":2,"timestamp":"2026-01-05T11:02:00Z","type":"Credited","amount":"1500.00"}
                {"eventId":"l3","accountId":"a1","seq":3,"timestamp":"2026-01-09T08:44:00Z","type":"Debited","amount":"249.99"}
                {"eventId":"l4","accountId":"a1","seq":4,"timestamp":"2026-02-03T16:20:00Z","type":"Reversed","targetEventId":"l3"}
                {"eventId":"a1e","accountId":"a2","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Grace","surname":"Ashworth"}
                {"eventId":"a2e","accountId":"a2","seq":2,"timestamp":"2026-01-02T00:00:00Z","type":"Credited","amount":"12000.00"}
                {"eventId":"a3e","accountId":"a2","seq":3,"timestamp":"2026-02-01T00:00:00Z","type":"InterestAccrued","rate":0.003598}
                """);

        String out = runOn(input, new Diagnostics());

        assertEquals("""
                Ashworth Grace 12043.18
                Lovelace Ada 1500.00
                Nakamura Kenji -87.40
                """, out);
    }

    @Test
    @DisplayName("sorting is by code point, so uppercase precedes lowercase")
    void codePointOrdering(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ann","surname":"apple"}
                {"eventId":"2","accountId":"a2","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Bob","surname":"Zebra"}
                """);

        // 'Z' (90) sorts before 'a' (97) by code point, unlike a locale-aware sort.
        assertEquals("""
                Zebra Bob 0.00
                apple Ann 0.00
                """, runOn(input, new Diagnostics()));
    }

    @Test
    @DisplayName("same surname and firstName tie-breaks on accountId")
    void tieBreaksOnAccountId(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"1","accountId":"b2","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
                {"eventId":"2","accountId":"b1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
                {"eventId":"3","accountId":"b1","seq":2,"timestamp":"2026-01-02T00:00:00Z","type":"Credited","amount":"1.00"}
                """);

        assertEquals("""
                Lovelace Ada 1.00
                Lovelace Ada 0.00
                """, runOn(input, new Diagnostics()));
    }

    @Test
    @DisplayName("a malformed line is skipped and reported, the rest still balance")
    void skipsMalformedLines(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
                this line is not json
                {"eventId":"3","accountId":"a1","seq":3,"timestamp":"2026-01-03T00:00:00Z","type":"Credited","amount":"100.00"}
                """);

        var diagnostics = new Diagnostics();
        assertEquals("Lovelace Ada 100.00\n", runOn(input, diagnostics));
        assertEquals(1, diagnostics.skippedLines());
    }

    @Test
    @DisplayName("non-ASCII surnames survive the round trip as UTF-8")
    void handlesUtf8(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"José","surname":"Müller"}
                """);

        assertEquals("Müller José 0.00\n", runOn(input, new Diagnostics()));
    }

    @Test
    @DisplayName("blank lines and a trailing newline are not errors")
    void toleratesBlankLines(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
                {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}

                """);

        var diagnostics = new Diagnostics();
        assertEquals("Lovelace Ada 0.00\n", runOn(input, diagnostics));
        assertEquals(0, diagnostics.skippedLines());
    }

    @Test
    void emptyFileProducesNoOutput(@TempDir Path dir) throws Exception {
        assertEquals("", runOn(write(dir, "empty.jsonl", ""), new Diagnostics()));
    }

    @Test
    @DisplayName("the supplied fixture parses and produces well-formed output")
    void runsAgainstSuppliedFixture() throws Exception {
        Path fixture = Path.of("src/test/resources/test_data.json");
        String out = runOn(fixture, new Diagnostics());

        assertTrue(out.endsWith("\n"));
        for (String line : out.split("\n")) {
            assertTrue(line.matches("^.+ \\S+ -?\\d+\\.\\d{2}$"), "bad line: " + line);
        }
    }

    @Test
    @DisplayName("output ends with exactly one \\n and contains no carriage returns")
    void unixLineEndings(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
            {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
            {"eventId":"2","accountId":"a2","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Grace","surname":"Ashworth"}
            """);

        String out = runOn(input, new Diagnostics());

        assertTrue(out.endsWith("\n"));
        assertFalse(out.endsWith("\n\n"));
        assertFalse(out.contains("\r"));
    }

    @Test
    @DisplayName("diagnostics never leak into stdout")
    void stdoutCarriesOnlyResultLines(@TempDir Path dir) throws Exception {
        Path input = write(dir, "events.jsonl", """
            {"eventId":"1","accountId":"a1","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"AccountOpened","firstName":"Ada","surname":"Lovelace"}
            garbage line here
            {"eventId":"3","accountId":"a2","seq":1,"timestamp":"2026-01-01T00:00:00Z","type":"Frozen"}
            """);

        var diagnostics = new Diagnostics();
        String out = runOn(input, diagnostics);

        assertEquals("Lovelace Ada 0.00\n", out);
        assertEquals(2, diagnostics.skippedLines());
        for (String line : out.split("\n")) {
            assertFalse(line.startsWith("SKIPPED"));
            assertFalse(line.startsWith("WARN"));
        }
    }
}