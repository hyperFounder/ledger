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
 * Pins acc-0138 from the supplied fixture end to end.
 *
 *   grep '"accountId":"acc-0138"' src/test/resources/test_data.json
 *   Final balance: Chen Wei 55518.56
 *
 * Seq 17 exists twice. Skip duplicate eventId.
 * {"eventId":"e807026","accountId":"acc-0138","seq":17,"timestamp":"2026-02-15T00:22:00Z","type":"Debited","amount":"152.00"}
 * {"eventId":"e807026","accountId":"acc-0138","seq":17,"timestamp":"2026-02-15T00:22:00Z","type":"Debited","amount":"152.00"}
 *
 * Correct closing balance:                          55518.56
 * Balance if the redelivered line is applied twice: 55363.75
 */
class ChenWeiTest {

    private static final Path FIXTURE = Path.of("src/test/resources/test_data.json");
    private static final String ACCOUNT_ID = "acc-0138";
    private static final String EXPECTED_BALANCE = "55518.56";

    private List<BalanceLine> lines;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        diagnostics = new Diagnostics();
        List<AccountEvent> events = new EventLoader(new EventParser()).load(FIXTURE, diagnostics);
        lines = new AccountReplay().run(events, diagnostics);
    }

    private BalanceLine chenWei() {
        return lines.stream()
                .filter(line -> line.accountId().equals(ACCOUNT_ID))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no output line for " + ACCOUNT_ID));
    }

    @Nested
    @DisplayName("closing balance")
    class ClosingBalance {

        @Test
        @DisplayName("acc-0138 closes at 55518.56")
        void closesAtExpectedBalance() {
            assertEquals(EXPECTED_BALANCE, chenWei().balance().asString());
        }

        @Test
        @DisplayName("the expected balance is not the one a double-apply produces")
        void expectedBalanceDiscriminatesAgainstDoubleApply() {
            // Guards the assertion above from being quietly "fixed" to whatever
            // a wrong implementation emits. 55363.75 is what you get if the
            // redelivered e807026 line is treated as a second, distinct event.
            assertNotEquals("55363.75", chenWei().balance().asString());
        }

        @Test
        @DisplayName("acc-0138 still produces a line despite the seq collision")
        void isNotDropped() {
            // Regression guard. An earlier implementation dropped the whole
            // account on a duplicate seq, which contradicts the spec's rule that
            // every account with an AccountOpened event gets a line.
            assertTrue(lines.stream().anyMatch(line -> line.accountId().equals(ACCOUNT_ID)));
            assertTrue(diagnostics.warnings().stream()
                            .anyMatch(warning -> warning.contains(ACCOUNT_ID)),
                    "the redelivered event should be reported on stderr");
        }
    }

    @Nested
    @DisplayName("redelivered event at seq 17")
    class RedeliveredEvent {

        /**
         * Both lines at seq 17 are:
         *   {"eventId":"e807026","accountId":"acc-0138","seq":17,
         *    "timestamp":"2026-02-15T00:22:00Z","type":"Debited","amount":"152.00"}
         *
         * Identical in every field, eventId included.
         */
        @Test
        @DisplayName("a repeated eventId is applied once, not once per line")
        void redeliveredEventAppliedOnce() {
            Instant t = Instant.parse("2026-02-15T00:22:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e843961", ACCOUNT_ID, 1, t, "Wei", "Chen"),
                    new AccountEvent.Credited("seed", ACCOUNT_ID, 2, t, Money.of("1000.00")),
                    new AccountEvent.Debited("e807026", ACCOUNT_ID, 17, t, Money.of("152.00")),
                    new AccountEvent.Debited("e807026", ACCOUNT_ID, 17, t, Money.of("152.00"))
            ), new Diagnostics());

            assertEquals("848.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("two distinct events sharing a seq are both applied")
        void distinctEventsAtSameSeqBothApply() {
            Instant t = Instant.parse("2026-02-15T00:22:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, t, "Wei", "Chen"),
                    new AccountEvent.Credited("distinct-a", ACCOUNT_ID, 2, t, Money.of("100.00")),
                    new AccountEvent.Debited("distinct-b", ACCOUNT_ID, 2, t, Money.of("40.00"))
            ), new Diagnostics());

            // Different eventIds, so these are two real events. A seq collision
            // makes their order ambiguous, but for a credit and a debit the
            // final balance is the same either way, so nothing is discarded.
            assertEquals("60.00", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("hand-checkable opening sequence")
    class OpeningSequence {

        /**
         *   seq  1  AccountOpened                               0.00
         *   seq  2  InterestAccrued  rate 0.004375  +0.00       0.00
         *   seq  3  Debited           320.03                 -320.03
         *   seq  4  Debited           505.63                 -825.66
         *   seq  5  Debited           695.10                -1520.76
         *   seq  6  Credited          262.94                -1257.82
         *   seq  7  Credited         2732.75                 1474.93
         *   seq  8  Credited         1618.20                 3093.13
         *
         * seq 2 is interest on an empty account, and seq 3 to 5 take the
         * balance negative before it recovers.
         */
        @Test
        @DisplayName("the first eight events reach 3093.13, passing through negative")
        void firstEightEvents() {
            Instant t = Instant.parse("2026-01-18T06:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e843961", ACCOUNT_ID, 1, t, "Wei", "Chen"),
                    new AccountEvent.InterestAccrued("e739040", ACCOUNT_ID, 2, t, new BigDecimal("0.004375")),
                    new AccountEvent.Debited("e997704", ACCOUNT_ID, 3, t, Money.of("320.03")),
                    new AccountEvent.Debited("e758952", ACCOUNT_ID, 4, t, Money.of("505.63")),
                    new AccountEvent.Debited("e660159", ACCOUNT_ID, 5, t, Money.of("695.10")),
                    new AccountEvent.Credited("e355601", ACCOUNT_ID, 6, t, Money.of("262.94")),
                    new AccountEvent.Credited("e551133", ACCOUNT_ID, 7, t, Money.of("2732.75")),
                    new AccountEvent.Credited("e948182", ACCOUNT_ID, 8, t, Money.of("1618.20"))
            ), new Diagnostics());

            assertEquals("3093.13", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("interest on an empty account posts nothing")
        void interestOnZeroBalance() {
            Instant t = Instant.parse("2026-01-18T06:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e843961", ACCOUNT_ID, 1, t, "Wei", "Chen"),
                    new AccountEvent.InterestAccrued("e739040", ACCOUNT_ID, 2, t, new BigDecimal("0.004375"))
            ), new Diagnostics());

            assertEquals("0.00", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("the seq 14 interest reversal")
    class InterestReversal {

        /**
         * seq 12  InterestAccrued  rate 0.004375 against 7506.00  ->  32.84 posted
         * seq 13  Credited         3212.73                           10751.57
         * seq 14  Reversed -> e369667                                10718.73
         *
         * The reversal removes 32.84, the amount posted at seq 12. Recomputing
         * the rate against 10751.57 would remove 47.04 instead.
         */
        @Test
        @DisplayName("reversing interest removes the posted penny, not a recomputed one")
        void reversalRemovesPostedAmount() {
            Instant t = Instant.parse("2026-02-06T02:20:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, t, "Wei", "Chen"),
                    new AccountEvent.Credited("seed", ACCOUNT_ID, 2, t, Money.of("7506.00")),
                    new AccountEvent.InterestAccrued("e369667", ACCOUNT_ID, 3, t, new BigDecimal("0.004375")),
                    new AccountEvent.Credited("e260521", ACCOUNT_ID, 4, t, Money.of("3212.73")),
                    new AccountEvent.Reversed("e660851", ACCOUNT_ID, 5, t, "e369667")
            ), new Diagnostics());

            // 7506.00 + 32.84 + 3212.73 - 32.84 = 10718.73
            assertEquals("10718.73", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("7506.00 at rate 0.004375 posts 32.84")
        void interestPostingIsRounded() {
            Money posted = Money.of("7506.00").times(new BigDecimal("0.004375"));
            assertEquals("32.84", posted.asString());
        }
    }

    @Nested
    @DisplayName("output line")
    class Output {

        @Test
        void carriesTheRightName() {
            assertEquals("Chen", chenWei().surname());
            assertEquals("Wei", chenWei().firstName());
        }

        @Test
        void rendersInTheOutputFormat() {
            assertEquals("Chen Wei " + EXPECTED_BALANCE, chenWei().render());
        }
    }
}