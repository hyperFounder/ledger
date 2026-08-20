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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins acc-0413 from the supplied fixture end to end.
 *
 *   grep '"accountId":"acc-0413"' src/test/resources/test_data.json
 *   Final balance: Ivanov Jamal 140387.55
 *
 * Chosen because it is the fixture's orphaned-reversal case, and the only
 * account that exercises three things the other pinned accounts do not:
 *
 *   1. seq 21 reverses e015483, an event that never arrives. seq values 4, 5
 *      and 6 are absent from the file, so the target was almost certainly one
 *      of them. The reversal cannot be applied and is skipped.
 *
 * Shape: 177 events, 73 credits, 66 debits, 24 interest postings,
 *        13 reversals, no duplicate seq, no duplicate eventId.
 */
class IvanovJamalTest {

    private static final Path FIXTURE = Path.of("src/test/resources/test_data.json");
    private static final String ACCOUNT_ID = "acc-0413";
    private static final String EXPECTED_BALANCE = "140387.55";

    private List<BalanceLine> lines;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        diagnostics = new Diagnostics();
        List<AccountEvent> events = new EventLoader(new EventParser()).load(FIXTURE, diagnostics);
        lines = new AccountReplay().run(events, diagnostics);
    }

    private BalanceLine jamal() {
        return lines.stream()
                .filter(line -> line.accountId().equals(ACCOUNT_ID))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no output line for " + ACCOUNT_ID));
    }

    @Nested
    @DisplayName("closing balance")
    class ClosingBalance {

        @Test
        @DisplayName("acc-0413 closes at 140387.55")
        void closesAtExpectedBalance() {
            assertEquals(EXPECTED_BALANCE, jamal().balance().asString());
        }

        @Test
        @DisplayName("acc-0413 produces a line despite the unusable reversal")
        void isNotDropped() {
            // Regression guard. An earlier implementation dropped the whole
            // account when a reversal targeted an unknown event, which
            // contradicts the spec's rule that every account with an
            // AccountOpened event gets a line.
            assertTrue(lines.stream().anyMatch(line -> line.accountId().equals(ACCOUNT_ID)));
        }

        @Test
        @DisplayName("the unusable reversal is reported on stderr, not silently swallowed")
        void orphanedReversalIsReported() {
            assertTrue(diagnostics.warnings().stream()
                            .anyMatch(warning -> warning.contains("e015483")),
                    "expected a warning naming the missing reversal target");
        }
    }

    @Nested
    @DisplayName("orphaned reversal at seq 21")
    class OrphanedReversal {

        /**
         * seq 19  Credited  1717.61   19572.74
         * seq 20  Credited  1851.39   21424.13
         * seq 21  Reversed -> e015483, which is not in the file
         * seq 22  Credited  2839.21   24263.34
         *
         * The balance is unchanged across seq 21: the event is skipped, and replay continues from where it left off.
         */
        @Test
        @DisplayName("a reversal with no target leaves the balance untouched and replay continues")
        void skippedReversalLeavesBalanceUntouched() {
            Instant t = Instant.parse("2026-03-01T00:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e778950", ACCOUNT_ID, 1, t, "Jamal", "Ivanov"),
                    new AccountEvent.Credited("e833180", ACCOUNT_ID, 20, t, Money.of("1851.39")),
                    new AccountEvent.Reversed("e632498", ACCOUNT_ID, 21, t, "e015483"),
                    new AccountEvent.Credited("e739728", ACCOUNT_ID, 22, t, Money.of("2839.21"))
            ), new Diagnostics());

            assertEquals("4690.60", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("gaps in seq")
    class SeqGaps {

        /**
         * seq  1  AccountOpened                            0.00
         * seq  2  Credited         1766.45              1766.45
         * seq  3  InterestAccrued  rate 0.000833  +1.47  1767.92
         * seq  4, 5, 6 are absent from the file
         * seq  7  Credited         1460.04              3227.96
         * seq  8  InterestAccrued  rate 0.0025    +8.07  3236.03
         *
         * seq 3:  1766.45 x 0.000833 = 1.47145... -> 1.47
         * seq 8:  3227.96 x 0.0025   = 8.06990    -> 8.07
         */
        @Test
        @DisplayName("missing seq values do not stop the replay")
        void gapsAreTolerated() {
            Instant t = Instant.parse("2026-01-05T00:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e778950", ACCOUNT_ID, 1, t, "Jamal", "Ivanov"),
                    new AccountEvent.Credited("e894153", ACCOUNT_ID, 2, t, Money.of("1766.45")),
                    new AccountEvent.InterestAccrued("e560470", ACCOUNT_ID, 3, t, new BigDecimal("0.000833")),
                    // seq 4, 5, 6 never arrive
                    new AccountEvent.Credited("e772968", ACCOUNT_ID, 7, t, Money.of("1460.04")),
                    new AccountEvent.InterestAccrued("e962591", ACCOUNT_ID, 8, t, new BigDecimal("0.0025"))
            ), new Diagnostics());

            assertEquals("3236.03", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("a sub-penny rate still rounds to the nearest penny")
        void smallInterestRounds() {
            assertEquals("1.47",
                    Money.of("1766.45").times(new BigDecimal("0.000833")).asString());
        }
    }

    @Nested
    @DisplayName("the seq 88 long-range interest reversal")
    class LongRangeReversal {

        /**
         * seq  3  InterestAccrued  rate 0.000833 against 1766.45  ->  1.47 posted
         * ...    85 events and roughly forty thousand pounds later ...
         * seq 88  Reversed -> e560470
         *
         * The reversal removes 1.47. Recomputing the rate against the balance
         * at seq 88 would remove something near 35.00, so the stored delta is
         * the only reading that reproduces the fixture.
         */
        @Test
        @DisplayName("interest reversed 85 events later still removes the original 1.47")
        void reversalRemovesOriginalPenny() {
            Instant t = Instant.parse("2026-05-01T00:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e778950", ACCOUNT_ID, 1, t, "Jamal", "Ivanov"),
                    new AccountEvent.Credited("e894153", ACCOUNT_ID, 2, t, Money.of("1766.45")),
                    new AccountEvent.InterestAccrued("e560470", ACCOUNT_ID, 3, t, new BigDecimal("0.000833")),
                    // the account grows substantially before the reversal lands
                    new AccountEvent.Credited("growth", ACCOUNT_ID, 87, t, Money.of("40000.00")),
                    new AccountEvent.Reversed("e415125", ACCOUNT_ID, 88, t, "e560470")
            ), new Diagnostics());

            // 1766.45 + 1.47 + 40000.00 - 1.47 = 41766.45
            assertEquals("41766.45", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("reversing interest posted against a much smaller balance is not a recompute")
        void recomputeWouldDifferMaterially() {
            // What the correct reading removes.
            assertEquals("1.47",
                    Money.of("1766.45").times(new BigDecimal("0.000833")).asString());
            // What a recompute at reversal time would remove instead: over twenty times more.
            assertEquals("34.82",
                    Money.of("41801.28").times(new BigDecimal("0.000833")).asString());
        }
    }

    @Nested
    @DisplayName("output line")
    class Output {

        @Test
        void carriesTheRightName() {
            assertEquals("Ivanov", jamal().surname());
            assertEquals("Jamal", jamal().firstName());
        }

        @Test
        void rendersInTheOutputFormat() {
            assertEquals("Ivanov Jamal " + EXPECTED_BALANCE, jamal().render());
        }
    }
}