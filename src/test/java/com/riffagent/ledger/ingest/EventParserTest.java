package com.riffagent.ledger.ingest;

import com.riffagent.ledger.exception.MalformedEventException;
import com.riffagent.ledger.model.AccountEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventParserTest {

    private EventParser parser;

    @BeforeEach
    void setUp() {
        parser = new EventParser();
    }

    @Nested
    @DisplayName("all five types map to the right record")
    class HappyPath {

        @Test
        void accountOpened() {
            var event = parser.parse(1, """
                    {"eventId":"e1","accountId":"a1","seq":1,\
                    "timestamp":"2026-01-04T09:15:00Z","type":"AccountOpened",\
                    "firstName":"Ada","surname":"Lovelace"}""");

            var opened = assertInstanceOf(AccountEvent.AccountOpened.class, event);
            assertEquals("e1", opened.eventId());
            assertEquals("a1", opened.accountId());
            assertEquals(1, opened.seq());
            assertEquals(Instant.parse("2026-01-04T09:15:00Z"), opened.timestamp());
            assertEquals("Ada", opened.firstName());
            assertEquals("Lovelace", opened.surname());
        }

        @Test
        void credited() {
            var event = parser.parse(2, """
                    {"eventId":"e2","accountId":"a1","seq":2,\
                    "timestamp":"2026-01-05T11:02:00Z","type":"Credited","amount":"1500.00"}""");

            var credited = assertInstanceOf(AccountEvent.Credited.class, event);
            assertEquals("1500.00", credited.amount().asString());
        }

        @Test
        void debited() {
            var event = parser.parse(3, """
                    {"eventId":"e3","accountId":"a1","seq":3,\
                    "timestamp":"2026-01-09T08:44:00Z","type":"Debited","amount":"249.99"}""");

            var debited = assertInstanceOf(AccountEvent.Debited.class, event);
            assertEquals("249.99", debited.amount().asString());
        }

        @Test
        @DisplayName("rate keeps its exact decimal value, no double conversion")
        void interestAccrued() {
            var event = parser.parse(4, """
                    {"eventId":"e4","accountId":"a1","seq":4,\
                    "timestamp":"2026-02-01T00:00:00Z","type":"InterestAccrued","rate":0.004375}""");

            var interest = assertInstanceOf(AccountEvent.InterestAccrued.class, event);
            assertEquals(0, new BigDecimal("0.004375").compareTo(interest.rate()));
        }

        @Test
        void reversed() {
            var event = parser.parse(5, """
                    {"eventId":"e5","accountId":"a1","seq":5,\
                    "timestamp":"2026-02-03T16:20:00Z","type":"Reversed","targetEventId":"e3"}""");

            var reversed = assertInstanceOf(AccountEvent.Reversed.class, event);
            assertEquals("e3", reversed.targetEventId());
        }

        @Test
        @DisplayName("unknown fields on a line are ignored, not fatal")
        void toleratesExtraFields() {
            var event = parser.parse(1, """
                    {"eventId":"e1","accountId":"a1","seq":1,\
                    "timestamp":"2026-01-04T09:15:00Z","type":"AccountOpened",\
                    "firstName":"Ada","surname":"Lovelace","branch":"LDN","version":2}""");

            assertInstanceOf(AccountEvent.AccountOpened.class, event);
        }
    }

    @Nested
    @DisplayName("malformed input")
    class Malformed {

        @ParameterizedTest(name = "rejects: {0}")
        @ValueSource(strings = {
                "not json at all",
                "[1,2,3]",
                "{",
                // missing each required header field in turn
                "{\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                "{\"eventId\":\"e1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"type\":\"Credited\",\"amount\":\"1.00\"}",
                // seq below 1, enforced by the record constructor
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":0,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                // seq as a string
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":\"1\",\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                // timestamp not ISO-8601
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"04/01/2026\",\"type\":\"Credited\",\"amount\":\"1.00\"}",
                // Credited with no amount
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\"}",
                // amount not a decimal
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"abc\"}",
                // amount negative, which the spec forbids
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":\"-1.00\"}",
                // amount as a JSON number rather than a string
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Credited\",\"amount\":1.00}",
                // InterestAccrued with no rate
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"InterestAccrued\"}",
                // Reversed with no target
                "{\"eventId\":\"e1\",\"accountId\":\"a1\",\"seq\":1,\"timestamp\":\"2026-01-04T09:15:00Z\",\"type\":\"Reversed\"}"
        })
        void rejects(String line) {
            assertThrows(MalformedEventException.class, () -> parser.parse(7, line));
        }

        @Test
        @DisplayName("unknown type names the type and lists the valid ones")
        void unknownType() {
            var e = assertThrows(MalformedEventException.class, () -> parser.parse(9, """
                    {"eventId":"e1","accountId":"a1","seq":1,\
                    "timestamp":"2026-01-04T09:15:00Z","type":"Frozen"}"""));

            assertTrue(e.getMessage().contains("Frozen"));
            assertTrue(e.getMessage().contains("AccountOpened"));
        }

        @Test
        @DisplayName("the diagnostic carries the line number and the offending text")
        void reportsLineNumberAndRawLine() {
            var e = assertThrows(MalformedEventException.class, () -> parser.parse(42, "garbage"));

            assertEquals(42, e.lineNumber());
            assertEquals("garbage", e.rawLine());
            assertTrue(e.getMessage().contains("42"));
        }
    }
}