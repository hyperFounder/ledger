package com.riffagent.ledger.replay;

import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.BalanceLine;
import com.riffagent.ledger.model.Money;
import com.riffagent.ledger.output.Diagnostics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountReplayTest {

    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");

    private AccountReplay replay;
    private Diagnostics diagnostics;

    @BeforeEach
    void setUp() {
        replay = new AccountReplay();
        diagnostics = new Diagnostics();
    }

    // --- builders -----------------------------------------------------

    private static AccountEvent opened(String id, int seq, String first, String surname) {
        return new AccountEvent.AccountOpened("evt-" + id + "-" + seq, id, seq, T, first, surname);
    }

    private static AccountEvent credit(String id, int seq, String amount) {
        return new AccountEvent.Credited("evt-" + id + "-" + seq, id, seq, T, Money.of(amount));
    }

    private static AccountEvent debit(String id, int seq, String amount) {
        return new AccountEvent.Debited("evt-" + id + "-" + seq, id, seq, T, Money.of(amount));
    }

    private static AccountEvent interest(String id, int seq, String rate) {
        return new AccountEvent.InterestAccrued("evt-" + id + "-" + seq, id, seq, T, new BigDecimal(rate));
    }

    private static AccountEvent reverse(String id, int seq, String targetSeq) {
        return new AccountEvent.Reversed("evt-" + id + "-" + seq, id, seq, T, "evt-" + id + "-" + targetSeq);
    }

    private String balanceOf(List<BalanceLine> lines, String accountId) {
        return lines.stream()
                .filter(l -> l.accountId().equals(accountId))
                .findFirst()
                .orElseThrow()
                .balance()
                .asString();
    }

    // --- tests --------------------------------------------------------

    @Nested
    @DisplayName("ordering")
    class Ordering {

        @Test
        @DisplayName("history is replayed in seq order, not file order")
        void sortsBySeq() {
            var out = replay.run(List.of(
                    debit("a1", 3, "249.99"),
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1500.00")
            ), diagnostics);

            assertEquals("1250.01", balanceOf(out, "a1"));
        }

        @Test
        @DisplayName("interest posted out of order gives a different penny, so order matters")
        void orderChangesInterest() {
            var inOrder = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1000.00"),
                    interest("a1", 3, "0.010000"),
                    credit("a1", 4, "1000.00")
            ), diagnostics);

            // Interest applies to 1000.00, not 2000.00.
            assertEquals("2010.00", balanceOf(inOrder, "a1"));
        }

        @Test
        void gapsInSeqAreTolerated() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 5, "100.00")
            ), diagnostics);

            assertEquals("100.00", balanceOf(out, "a1"));
        }
    }

    @Nested
    @DisplayName("reversals")
    class Reversals {

        @Test
        void reversesADebit() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1500.00"),
                    debit("a1", 3, "249.99"),
                    reverse("a1", 4, "3")
            ), diagnostics);

            assertEquals("1500.00", balanceOf(out, "a1"));
        }

        @Test
        void reversesACredit() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1500.00"),
                    reverse("a1", 3, "2")
            ), diagnostics);

            assertEquals("0.00", balanceOf(out, "a1"));
        }

        @Test
        @DisplayName("reversing interest removes the penny actually posted, not a recomputed one")
        void reversesInterestByStoredDelta() {
            // Interest posts against 1000.00 -> 10.00. A later credit moves the
            // balance to 5000.00. Recomputing at reversal time would remove
            // 50.00 and leave 4960.00, which is wrong.
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1000.00"),
                    interest("a1", 3, "0.010000"),
                    credit("a1", 4, "4000.00"),
                    reverse("a1", 5, "3")
            ), diagnostics);

            assertEquals("5000.00", balanceOf(out, "a1"));
        }

        @Test
        @DisplayName("reversing a rounded interest restores the balance exactly")
        void reversalOfRoundedInterestIsExact() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "1000.00"),
                    interest("a1", 3, "0.001005"),   // 1.005 -> 1.00 posted
                    reverse("a1", 4, "3")
            ), diagnostics);

            assertEquals("1000.00", balanceOf(out, "a1"));
        }

        @Test
        void reversingAReversalRestoresTheOriginal() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "100.00"),
                    reverse("a1", 3, "2"),
                    reverse("a1", 4, "3")
            ), diagnostics);

            assertEquals("100.00", balanceOf(out, "a1"));
        }

        @Test
        @DisplayName("a reversal targeting an unseen event skips the event, not the account")
        void unknownTargetSkipsTheEvent() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "100.00"),
                    new AccountEvent.Reversed("evt-a1-3", "a1", 3, T, "does-not-exist"),
                    opened("a2", 1, "Grace", "Ashworth"),
                    credit("a2", 2, "50.00")
            ), diagnostics);

            // The spec requires a line for every account with an AccountOpened
            // event, so the unusable reversal is dropped rather than the account.
            assertEquals(2, out.size());
            assertEquals("100.00", balanceOf(out, "a1"));
            assertEquals("50.00", balanceOf(out, "a2"));
            assertEquals(0, diagnostics.droppedAccounts());
            assertTrue(diagnostics.warnings().stream()
                    .anyMatch(w -> w.contains("does-not-exist")));
        }
    }

    @Nested
    @DisplayName("inconsistent histories")
    class Inconsistent {

        @Test
        @DisplayName("an account with no AccountOpened produces no line: there is no name to print")
        void accountWithNoOpenedEventIsDropped() {
            var out = replay.run(List.of(credit("a1", 2, "100.00")), diagnostics);

            assertTrue(out.isEmpty());
            assertEquals(1, diagnostics.droppedAccounts());
        }

        @Test
        @DisplayName("two distinct events sharing a seq are both applied, the account is not dropped")
        void duplicateSeqAppliesBothEvents() {
            // Explicit eventIds: the builders above derive one from accountId and
            // seq, which would collide here and be treated as a redelivery.
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    new AccountEvent.Credited("distinct-a", "a1", 2, T, Money.of("100.00")),
                    new AccountEvent.Debited("distinct-b", "a1", 2, T, Money.of("40.00"))
            ), diagnostics);

            // Order within a seq collision cannot change the result for a credit
            // and a debit, so both are applied rather than one being discarded.
            assertEquals("60.00", balanceOf(out, "a1"));
            assertEquals(0, diagnostics.droppedAccounts());
            assertTrue(diagnostics.warnings().stream().anyMatch(w -> w.contains("seq 2")));
        }

        @Test
        @DisplayName("a repeated eventId is a redelivery and is applied once")
        void repeatedEventIdAppliedOnce() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    new AccountEvent.Debited("same-id", "a1", 2, T, Money.of("40.00")),
                    new AccountEvent.Debited("same-id", "a1", 2, T, Money.of("40.00"))
            ), diagnostics);

            assertEquals("-40.00", balanceOf(out, "a1"));
            assertEquals(0, diagnostics.droppedAccounts());
            assertTrue(diagnostics.warnings().stream().anyMatch(w -> w.contains("same-id")));
        }

        @Test
        @DisplayName("a second AccountOpened is skipped, the account keeps its line")
        void secondAccountOpenedIsSkipped() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    opened("a1", 2, "Ada", "Lovelace")
            ), diagnostics);

            assertEquals("0.00", balanceOf(out, "a1"));
            assertEquals(0, diagnostics.droppedAccounts());
            assertTrue(diagnostics.warnings().stream()
                    .anyMatch(w -> w.contains("second AccountOpened")));
        }

        @Test
        @DisplayName("one bad account does not affect the others")
        void isolatesFailures() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Ada", "Lovelace"),
                    credit("a1", 2, "100.00"),
                    credit("a2", 2, "999.00")   // no AccountOpened
            ), diagnostics);

            assertEquals(1, out.size());
            assertEquals("100.00", balanceOf(out, "a1"));
        }
    }

    @Nested
    @DisplayName("basics")
    class Basics {

        @Test
        void openedAccountWithNoActivityIsZero() {
            var out = replay.run(List.of(opened("a1", 1, "Ada", "Lovelace")), diagnostics);
            assertEquals("0.00", balanceOf(out, "a1"));
        }

        @Test
        void balanceCanGoNegative() {
            var out = replay.run(List.of(
                    opened("a1", 1, "Kenji", "Nakamura"),
                    debit("a1", 2, "87.40")
            ), diagnostics);

            assertEquals("-87.40", balanceOf(out, "a1"));
        }

        @Test
        void emptyStreamProducesNoLines() {
            assertTrue(replay.run(List.of(), diagnostics).isEmpty());
        }
    }
}