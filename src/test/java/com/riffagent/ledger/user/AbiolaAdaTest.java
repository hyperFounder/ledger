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
 * Final balance: Abiola Ada 107359.11
 */
class AbiolaAdaTest {

    private static final Path FIXTURE = Path.of("src/test/resources/test_data.json");
    private static final String ACCOUNT_ID = "acc-0272";
    private static final String EXPECTED_BALANCE = "107359.11";

    private List<BalanceLine> lines;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        diagnostics = new Diagnostics();
        List<AccountEvent> events = new EventLoader(new EventParser()).load(FIXTURE, diagnostics);
        lines = new AccountReplay().run(events, diagnostics);
    }

    private BalanceLine ada() {
        return lines.stream()
                .filter(line -> line.accountId().equals(ACCOUNT_ID))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no output line for " + ACCOUNT_ID));
    }

    @Nested
    @DisplayName("closing balance")
    class ClosingBalance {

        @Test
        @DisplayName("acc-0272 closes at 107359.11")
        void closesAtExpectedBalance() {
            assertEquals(EXPECTED_BALANCE, ada().balance().asString());
        }

        @Test
        @DisplayName("the expected balance is not the one a recompute bug produces")
        void expectedBalanceDiscriminatesAgainstRecomputeBug() {
            // Guards the assertion above from being quietly "fixed" to whatever
            // a broken implementation happens to emit. 107141.60 is what you get
            // if the seq 83 reversal recomputes interest against the balance at
            // reversal time instead of removing the 145.65 actually posted at seq 36.
            assertNotEquals("107141.60", ada().balance().asString());
        }
    }

    @Nested
    @DisplayName("hand-checkable opening sequence")
    class OpeningSequence {

        /**
         * Replays only the first ten events, so the arithmetic can be verified
         * on paper without trusting the fixture as a whole:
         *
         *   seq  1  AccountOpened                          0.00
         *   seq  2  Debited          269.00             -269.00
         *   seq  3  Reversed  -> seq 2 (Debited)            0.00
         *   seq  4  Credited         977.51              977.51
         *   seq  5  Debited          246.06              731.45
         *   seq  6  Credited        1872.71             2604.16
         *   seq  7  Credited        1076.30             3680.46
         *   seq  8  Debited          226.59             3453.87
         *   seq  9  Credited        4864.00             8317.87
         *   seq 10  Reversed  -> seq 9 (Credited)        3453.87
         */
        @Test
        @DisplayName("a reversed debit returns the balance to zero")
        void reversedDebitReturnsToZero() {
            Instant t = Instant.parse("2026-02-24T14:00:00Z");
            var replay = new AccountReplay();

            var out = replay.run(List.of(
                    new AccountEvent.AccountOpened("e611265", ACCOUNT_ID, 1, t, "Ada", "Abiola"),
                    new AccountEvent.Debited("e188247", ACCOUNT_ID, 2, t, Money.of("269.00")),
                    new AccountEvent.Reversed("e973717", ACCOUNT_ID, 3, t, "e188247")
            ), new Diagnostics());

            assertEquals("0.00", out.get(0).balance().asString());
        }

        @Test
        @DisplayName("the first ten events reach 3453.87")
        void firstTenEvents() {
            Instant t = Instant.parse("2026-03-15T06:07:00Z");
            var replay = new AccountReplay();

            var out = replay.run(List.of(
                    new AccountEvent.AccountOpened("e611265", ACCOUNT_ID, 1, t, "Ada", "Abiola"),
                    new AccountEvent.Debited("e188247", ACCOUNT_ID, 2, t, Money.of("269.00")),
                    new AccountEvent.Reversed("e973717", ACCOUNT_ID, 3, t, "e188247"),
                    new AccountEvent.Credited("e214280", ACCOUNT_ID, 4, t, Money.of("977.51")),
                    new AccountEvent.Debited("e125613", ACCOUNT_ID, 5, t, Money.of("246.06")),
                    new AccountEvent.Credited("e854219", ACCOUNT_ID, 6, t, Money.of("1872.71")),
                    new AccountEvent.Credited("e884181", ACCOUNT_ID, 7, t, Money.of("1076.30")),
                    new AccountEvent.Debited("e341622", ACCOUNT_ID, 8, t, Money.of("226.59")),
                    new AccountEvent.Credited("e644007", ACCOUNT_ID, 9, t, Money.of("4864.00")),
                    new AccountEvent.Reversed("e139658", ACCOUNT_ID, 10, t, "e644007")
            ), new Diagnostics());

            assertEquals("3453.87", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("the seq 83 interest reversal")
    class InterestReversal {

        /**
         * seq 36  InterestAccrued  rate 0.004375  against balance 33290.99
         *         33290.99 x 0.004375 = 145.64808125  ->  145.65 posted
         * seq 83  Reversed -> e861110
         *         removes exactly 145.65, the amount posted at seq 36.
         *
         * Recomputing at seq 83 would apply the rate to a balance of 82558.85
         * and remove 361.20 instead, hence the 217.51 divergence overall.
         */
        @Test
        @DisplayName("interest posts 145.65 against 33290.99 at rate 0.004375")
        void interestPostingIsRounded() {
            Money posted = Money.of("33290.99").times(new BigDecimal("0.004375"));
            assertEquals("145.65", posted.asString());
        }

        @Test
        @DisplayName("reversing that interest removes the posted penny, not a recomputed one")
        void reversalRemovesPostedAmount() {
            Instant t = Instant.parse("2026-05-15T03:14:00Z");
            var replay = new AccountReplay();

            var out = replay.run(List.of(
                    new AccountEvent.AccountOpened("open", ACCOUNT_ID, 1, t, "Ada", "Abiola"),
                    new AccountEvent.Credited("seed", ACCOUNT_ID, 2, t, Money.of("33290.99")),
                    new AccountEvent.InterestAccrued("e861110", ACCOUNT_ID, 3, t, new BigDecimal("0.004375")),
                    // balance moves substantially before the reversal lands
                    new AccountEvent.Credited("later", ACCOUNT_ID, 4, t, Money.of("49122.21")),
                    new AccountEvent.Reversed("e351366", ACCOUNT_ID, 5, t, "e861110")
            ), new Diagnostics());

            // 33290.99 + 145.65 + 49122.21 - 145.65 = 82413.20
            assertEquals("82413.20", out.get(0).balance().asString());
        }
    }

    @Nested
    @DisplayName("output line")
    class Output {

        @Test
        void carriesTheRightName() {
            assertEquals("Abiola", ada().surname());
            assertEquals("Ada", ada().firstName());
        }

        @Test
        void rendersInTheOutputFormat() {
            assertEquals("Abiola Ada " + EXPECTED_BALANCE, ada().render());
        }

        @Test
        @DisplayName("acc-0272 replays cleanly, it is never dropped")
        void isNotDropped() {
            assertTrue(lines.stream().anyMatch(line -> line.accountId().equals(ACCOUNT_ID)));
        }
    }
}