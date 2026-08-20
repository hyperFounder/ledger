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
 * grep '"accountId":"acc-0269"' src/test/resources/test_data.json
 * Final balance: Delacroix Sofia 163696.98
 */
class DelacroixSofiaTest {

    private static final Path FIXTURE = Path.of("src/test/resources/test_data.json");
    private static final String ACCOUNT_ID = "acc-0269";
    private static final String EXPECTED_BALANCE = "163696.98";

    private List<BalanceLine> lines;

    @BeforeEach
    void setUp() {
        Diagnostics diagnostics = new Diagnostics();
        List<AccountEvent> events = new EventLoader(new EventParser()).load(FIXTURE, diagnostics);
        lines = new AccountReplay().run(events, diagnostics);
    }

    private BalanceLine sofia() {
        return lines.stream()
                .filter(line -> line.accountId().equals(ACCOUNT_ID))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no output line for " + ACCOUNT_ID));
    }

    @Nested
    @DisplayName("closing balance")
    class ClosingBalance {

        @Test
        @DisplayName("acc-0269 closes at 163696.98")
        void closesAtExpectedBalance() {
            assertEquals(EXPECTED_BALANCE, sofia().balance().asString());
        }

        @Test
        @DisplayName("the expected balance is not the one a recompute bug produces")
        void expectedBalanceDiscriminatesAgainstRecomputeBug() {
            // 163254.33 is what you get if the seq 83 reversal recalculates
            // interest against the balance at reversal time instead of removing
            // the 30.02 actually posted at seq 10. The 442.65 gap then compounds
            // through the remaining interest postings.
            assertNotEquals("163254.33", sofia().balance().asString());
        }
    }

    @Nested
    @DisplayName("interest on a zero balance")
    class ZeroBalanceInterest {

        /**
         * seq 1  AccountOpened                        0.00
         * seq 2  InterestAccrued  rate 0.0025         0.00
         *
         * 0.00 x 0.0025 = 0.00. Must post cleanly rather than throwing, and
         * must render as 0.00 rather than -0.00 or 0.
         */
        @Test
        @DisplayName("interest on nothing posts nothing and does not blow up")
        void interestOnZeroBalance() {
            Instant t = Instant.parse("2026-02-25T14:24:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e113764", ACCOUNT_ID, 1, t, "Sofia", "Delacroix"),
                    new AccountEvent.InterestAccrued("e181243", ACCOUNT_ID, 2, t, new BigDecimal("0.0025"))
            ), new Diagnostics());

            assertEquals("0.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("reversing zero-value interest is a no-op, not an error")
        void reversingZeroInterest() {
            Instant t = Instant.parse("2026-02-25T14:24:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e113764", ACCOUNT_ID, 1, t, "Sofia", "Delacroix"),
                    new AccountEvent.InterestAccrued("e181243", ACCOUNT_ID, 2, t, new BigDecimal("0.0025")),
                    new AccountEvent.Credited("c1", ACCOUNT_ID, 3, t, Money.of("1165.03")),
                    new AccountEvent.Reversed("r1", ACCOUNT_ID, 4, t, "e181243")
            ), new Diagnostics());

            // A recompute implementation would remove 1165.03 x 0.0025 = 2.91 here.
            assertEquals("1165.03", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("hand-checkable opening sequence")
    class OpeningSequence {

        /**
         * The first twelve events, verifiable on paper:
         *
         *   seq  1  AccountOpened                             0.00
         *   seq  2  InterestAccrued  rate 0.0025              0.00
         *   seq  3  Credited         1165.03               1165.03
         *   seq  4  Credited         1408.00               2573.03
         *   seq  5  Credited         4773.00               7346.03
         *   seq  6  Debited           800.34               6545.69
         *   seq  7  Credited           27.26               6572.95
         *   seq  8  Debited           584.49               5988.46
         *   seq  9  InterestAccrued  rate 0.0025  +14.97   6003.43
         *   seq 10  InterestAccrued  rate 0.005   +30.02   6033.45
         *   seq 11  Credited         1491.00               7524.45
         *   seq 12  Debited           116.64               7407.81
         *
         * seq  9:  5988.46 x 0.0025 = 14.97115    -> 14.97
         * seq 10:  6003.43 x 0.005  = 30.01715    -> 30.02
         */
        @Test
        @DisplayName("the first twelve events reach 7407.81")
        void firstTwelveEvents() {
            Instant t = Instant.parse("2026-03-10T02:25:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("e113764", ACCOUNT_ID, 1, t, "Sofia", "Delacroix"),
                    new AccountEvent.InterestAccrued("e181243", ACCOUNT_ID, 2, t, new BigDecimal("0.0025")),
                    new AccountEvent.Credited("e227489", ACCOUNT_ID, 3, t, Money.of("1165.03")),
                    new AccountEvent.Credited("e883506", ACCOUNT_ID, 4, t, Money.of("1408.00")),
                    new AccountEvent.Credited("e110124", ACCOUNT_ID, 5, t, Money.of("4773.00")),
                    new AccountEvent.Debited("e645813", ACCOUNT_ID, 6, t, Money.of("800.34")),
                    new AccountEvent.Credited("e897630", ACCOUNT_ID, 7, t, Money.of("27.26")),
                    new AccountEvent.Debited("e081685", ACCOUNT_ID, 8, t, Money.of("584.49")),
                    new AccountEvent.InterestAccrued("e197421", ACCOUNT_ID, 9, t, new BigDecimal("0.0025")),
                    new AccountEvent.InterestAccrued("e616142", ACCOUNT_ID, 10, t, new BigDecimal("0.005")),
                    new AccountEvent.Credited("e970364", ACCOUNT_ID, 11, t, Money.of("1491.00")),
                    new AccountEvent.Debited("e832522", ACCOUNT_ID, 12, t, Money.of("116.64"))
            ), new Diagnostics());

            assertEquals("7407.81", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("consecutive interest postings compound in seq order")
        void consecutiveInterestCompounds() {
            Instant t = Instant.parse("2026-03-09T17:09:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, t, "Sofia", "Delacroix"),
                    new AccountEvent.Credited("seed", ACCOUNT_ID, 2, t, Money.of("5988.46")),
                    new AccountEvent.InterestAccrued("e197421", ACCOUNT_ID, 3, t, new BigDecimal("0.0025")),
                    new AccountEvent.InterestAccrued("e616142", ACCOUNT_ID, 4, t, new BigDecimal("0.005"))
            ), new Diagnostics());

            // The second posting applies to 6003.43, not to 5988.46.
            assertEquals("6033.45", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("the seq 83 interest reversal")
    class LateInterestReversal {

        /**
         * seq 10  InterestAccrued  rate 0.005 against 6003.43  ->  30.02 posted
         * seq 83  Reversed -> e616142, by which point the balance is 91875.07
         *
         * The reversal removes 30.02. Recomputing 0.005 against 91875.07 would
         * remove roughly 459.38 instead, and every interest posting after seq 83
         * would then compound the error.
         */
        @Test
        @DisplayName("a reversal 73 events later still removes the original 30.02")
        void reversalRemovesOriginalAmount() {
            Instant t = Instant.parse("2026-04-30T00:00:00Z");

            var out = new AccountReplay().run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, t, "Sofia", "Delacroix"),
                    new AccountEvent.Credited("seed", ACCOUNT_ID, 2, t, Money.of("6003.43")),
                    new AccountEvent.InterestAccrued("e616142", ACCOUNT_ID, 3, t, new BigDecimal("0.005")),
                    // balance grows to 91875.07 before the reversal lands
                    new AccountEvent.Credited("growth", ACCOUNT_ID, 4, t, Money.of("85841.62")),
                    new AccountEvent.Reversed("e841173", ACCOUNT_ID, 5, t, "e616142")
            ), new Diagnostics());

            // 6003.43 + 30.02 + 85841.62 - 30.02 = 91845.05
            assertEquals("91845.05", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("output line")
    class Output {

        @Test
        void carriesTheRightName() {
            assertEquals("Delacroix", sofia().surname());
            assertEquals("Sofia", sofia().firstName());
        }

        @Test
        void rendersInTheOutputFormat() {
            assertEquals("Delacroix Sofia " + EXPECTED_BALANCE, sofia().render());
        }

        @Test
        @DisplayName("acc-0269 replays cleanly, it is never dropped")
        void isNotDropped() {
            assertTrue(lines.stream().anyMatch(line -> line.accountId().equals(ACCOUNT_ID)));
        }
    }
}