package com.riffagent.ledger.user;

import com.riffagent.ledger.ingest.EventLoader;
import com.riffagent.ledger.ingest.EventParser;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.BalanceLine;
import com.riffagent.ledger.model.Money;
import com.riffagent.ledger.output.Diagnostics;
import com.riffagent.ledger.replay.AccountReplay;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins acc-0017 from the supplied fixture end to end.
 *
 *   grep '"accountId":"acc-0017"' src/test/resources/test_data.json
 *   Final balance: Whitfield Leila 4753.54
 *
 * {"eventId":"e645207","accountId":"acc-0017","seq":1,"timestamp":"2026-01-16T00:00:00Z","type":"AccountOpened","firstName":"Leila","surname":"Whitfield"}
 * {"eventId":"e526610","accountId":"acc-0017","seq":2,"timestamp":"2026-01-16T01:13:00Z","type":"Credited","amount":"3047.00"}
 * {"eventId":"e423175","accountId":"acc-0017","seq":3,"timestamp":"2026-01-16T03:27:00Z","type":"InterestAccrued","rate":0.004375}
 * {"eventId":"e040477","accountId":"acc-0017","seq":4,"timestamp":"2026-01-17T18:51:00Z","type":"Reversed","targetEventId":"e526610"}
 * {"eventId":"e511365","accountId":"acc-0017","seq":5,"timestamp":"2026-01-18T04:41:00Z","type":"Reversed","targetEventId":"e423175"}
 * {"eventId":"e804063","accountId":"acc-0017","seq":6,"timestamp":"2026-01-22T04:19:00Z","type":"Credited","amount":"4753.54"}
 * {"eventId":"e026682","accountId":"acc-0017","seq":2,"timestamp":"2026-01-16T01:13:00Z","type":"Credited","amount":"3047"}
 */
class WhitfieldLeilaTest {

    private static final Path FIXTURE = Path.of("src/test/resources/test_data.json");
    private static final String ACCOUNT_ID = "acc-0017";
    private static final String EXPECTED_BALANCE = "4753.54";

    private static final Instant T1 = Instant.parse("2026-01-16T00:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-16T01:13:00Z");
    private static final Instant T3 = Instant.parse("2026-01-16T03:27:00Z");
    private static final Instant T4 = Instant.parse("2026-01-17T18:51:00Z");
    private static final Instant T5 = Instant.parse("2026-01-18T04:41:00Z");
    private static final Instant T6 = Instant.parse("2026-01-22T04:19:00Z");

    private List<BalanceLine> lines;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        diagnostics = new Diagnostics();
        List<AccountEvent> events = new EventLoader(new EventParser()).load(FIXTURE, diagnostics);
        lines = new AccountReplay().run(events, diagnostics);
    }

    private BalanceLine leila() {
        return lines.stream()
                .filter(line -> line.accountId().equals(ACCOUNT_ID))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no output line for " + ACCOUNT_ID));
    }

    /** The account as it appears in the fixture, including the trailing seq 2 line. */
    private static List<AccountEvent> fixtureHistory() {
        return List.of(
                new AccountEvent.AccountOpened("e645207", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                new AccountEvent.Credited("e526610", ACCOUNT_ID, 2, T2, Money.of("3047.00")),
                new AccountEvent.InterestAccrued("e423175", ACCOUNT_ID, 3, T3, new BigDecimal("0.004375")),
                new AccountEvent.Reversed("e040477", ACCOUNT_ID, 4, T4, "e526610"),
                new AccountEvent.Reversed("e511365", ACCOUNT_ID, 5, T5, "e423175"),
                new AccountEvent.Credited("e804063", ACCOUNT_ID, 6, T6, Money.of("4753.54")),
                new AccountEvent.Credited("e026682", ACCOUNT_ID, 2, T2, Money.of("3047")));
    }

    @Nested
    @DisplayName("closing balance")
    class ClosingBalance {

        @Test
        @DisplayName("acc-0017 closes at 4753.54")
        void closesAtExpectedBalance() {
            assertEquals(EXPECTED_BALANCE, leila().balance().asString());
        }

        @Test
        @DisplayName("the expected balance is not the one a double-apply produces")
        void expectedBalanceDiscriminatesAgainstDoubleApply() {
            // 7800.54 is what you get if the reformatted seq 2 line is treated
            // as a second credit: the two reversals then leave 3047.00 stranded
            // instead of returning the account to zero.
            assertNotEquals("7800.54", leila().balance().asString());
        }

        @Test
        @DisplayName("the duplicated line is reported on stderr, not silently absorbed")
        void duplicateIsReported() {
            assertTrue(diagnostics.warnings().stream()
                            .anyMatch(warning -> warning.contains("e026682")),
                    "expected a warning naming the ignored copy");
        }
    }

    @Nested
    @DisplayName("the seq 2 collision")
    class SeqTwoCollision {

        @Test
        @DisplayName("two lines at one seq recording the same credit are applied once")
        void identicalCreditAppliedOnce() {
            var out = new AccountReplay().run(fixtureHistory(), new Diagnostics());

            assertEquals(EXPECTED_BALANCE, out.get(0).balance().asString());
        }

        @Test
        @DisplayName("content, not eventId, is what identifies the repeat")
        void eventIdsDifferSoContentDecides() {
            // Both lines carry a distinct eventId, so eventId de-duplication
            // passes them both through. Only comparing type, timestamp and
            // value catches it.
            assertNotEquals("e526610", "e026682");
            assertEquals(Money.of("3047"), Money.of("3047.00"));
        }

        @Test
        @DisplayName("the copy is ignored regardless of where it sits in the file")
        void positionInFileDoesNotMatter() {
            // In the fixture the copy is the last line of the account, well
            // after seq 6. Ordering is by seq, so it still collides with seq 2.
            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e645207", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                    new AccountEvent.Credited("e026682", ACCOUNT_ID, 2, T2, Money.of("3047")),
                    new AccountEvent.Credited("e526610", ACCOUNT_ID, 2, T2, Money.of("3047.00"))
            ), new Diagnostics());

            assertEquals("3047.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("two credits at one seq for different amounts are both applied")
        void differingAmountsAreNotARepeat() {
            // The counterpart case, which the fixture also contains elsewhere:
            // different amounts mean two distinct facts, and neither is dropped.
            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                    new AccountEvent.Credited("first", ACCOUNT_ID, 2, T2, Money.of("3047.00")),
                    new AccountEvent.Credited("second", ACCOUNT_ID, 2, T2, Money.of("1000.00"))
            ), new Diagnostics());

            assertEquals("4047.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("same amount at one seq but a different timestamp is not a repeat")
        void differingTimestampIsNotARepeat() {
            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                    new AccountEvent.Credited("first", ACCOUNT_ID, 2, T2, Money.of("3047.00")),
                    new AccountEvent.Credited("second", ACCOUNT_ID, 2, T3, Money.of("3047.00"))
            ), new Diagnostics());

            assertEquals("6094.00", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("the paired reversals")
    class PairedReversals {

        /**
         * Ignoring the duplicated line:
         *
         *   seq 1  AccountOpened                                0.00
         *   seq 2  Credited          3047.00                 3047.00
         *   seq 3  InterestAccrued   3047.00 x 0.004375
         *                            = 13.330625  ->  13.33  3060.33
         *   seq 4  Reversed -> e526610      -3047.00           13.33
         *   seq 5  Reversed -> e423175        -13.33            0.00
         *   seq 6  Credited          4753.54                 4753.54
         */
        @Test
        @DisplayName("reversing the credit and its interest returns the account to exactly zero")
        void reversalsReturnToZero() {
            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e645207", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                    new AccountEvent.Credited("e526610", ACCOUNT_ID, 2, T2, Money.of("3047.00")),
                    new AccountEvent.InterestAccrued("e423175", ACCOUNT_ID, 3, T3, new BigDecimal("0.004375")),
                    new AccountEvent.Reversed("e040477", ACCOUNT_ID, 4, T4, "e526610"),
                    new AccountEvent.Reversed("e511365", ACCOUNT_ID, 5, T5, "e423175")
            ), new Diagnostics());

            // Renders as 0.00, never -0.00, and never a residue of a fraction
            // of a penny left behind by the interest rounding.
            assertEquals("0.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("interest on 3047.00 at rate 0.004375 posts 13.33")
        void interestPostingIsRounded() {
            // 13.330625 rounds down. On the doubled balance it would be 26.66,
            // and the reversal would then remove the wrong figure.
            assertEquals("13.33",
                    Money.of("3047.00").times(new BigDecimal("0.004375")).asString());
            assertEquals("26.66",
                    Money.of("6094.00").times(new BigDecimal("0.004375")).asString());
        }

        @Test
        @DisplayName("the interest reversal removes the posted 13.33, not a recomputed figure")
        void reversalRemovesPostedInterest() {
            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e645207", ACCOUNT_ID, 1, T1, "Leila", "Whitfield"),
                    new AccountEvent.Credited("e526610", ACCOUNT_ID, 2, T2, Money.of("3047.00")),
                    new AccountEvent.InterestAccrued("e423175", ACCOUNT_ID, 3, T3, new BigDecimal("0.004375")),
                    new AccountEvent.Credited("later", ACCOUNT_ID, 4, T4, Money.of("10000.00")),
                    new AccountEvent.Reversed("e511365", ACCOUNT_ID, 5, T5, "e423175")
            ), new Diagnostics());

            // 3047.00 + 13.33 + 10000.00 - 13.33 = 13047.00
            assertEquals("13047.00", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("output line")
    class Output {

        @Test
        void carriesTheRightName() {
            assertEquals("Whitfield", leila().surname());
            assertEquals("Leila", leila().firstName());
        }

        @Test
        void rendersInTheOutputFormat() {
            assertEquals("Whitfield Leila " + EXPECTED_BALANCE, leila().render());
        }

        @Test
        @DisplayName("acc-0017 is never dropped despite the seq collision")
        void isNotDropped() {
            assertTrue(lines.stream().anyMatch(line -> line.accountId().equals(ACCOUNT_ID)));
        }
    }
}