package com.riffagent.ledger.replay;

import com.riffagent.ledger.exception.InconsistentHistoryException;
import com.riffagent.ledger.model.Account;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.BalanceLine;
import com.riffagent.ledger.output.Diagnostics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Groups events by account, orders each account's history by seq, and applies
 * them to build a closing balance.
 *
 * File order is not trusted. The spec defines an account's history by seq
 * order, and interest depends on the balance immediately before it, so a
 * stream applied as read could post a different penny.
 *
 */
public final class AccountReplay {

    /**
     * Ordering of events within one account: ascending seq.
     *
     * Stated explicitly rather than left to Integer's natural ordering, because
     * which field defines an account's history is a decision the spec makes,
     * not an incidental property of the key type.
     */
    private static final Comparator<Integer> BY_SEQ = Comparator.naturalOrder();

    public List<BalanceLine> run(List<AccountEvent> events, Diagnostics diagnostics) {
        Map<String, List<AccountEvent>> byAccount = groupByAccount(events);
        List<BalanceLine> lines = new ArrayList<>(byAccount.size());

        byAccount.forEach((accountId, history) ->
                replayOne(accountId, history, diagnostics).ifPresent(lines::add));

        return lines;
    }

    /**
     * Builds one account's closing balance, or empty if the account has no
     * AccountOpened event and therefore cannot produce an output line.
     *
     * Two distinct kinds of repetition occur in the data and are treated
     * differently:
     *
     *   A repeated eventId is the same event delivered twice. The spec defines
     *   eventId as the unique identifier for an event, so later copies are
     *   ignored: the money moved once and must be applied once.
     *
     *   Distinct events sharing a seq are two real events whose relative order
     *   is ambiguous. Both are applied, in file order, because discarding one
     *   would lose a recorded fact, and for credits and debits the order within
     *   the collision cannot change the closing balance in any case.
     */
    private Optional<BalanceLine> replayOne(String accountId,
                                            List<AccountEvent> history,
                                            Diagnostics diagnostics) {

        NavigableMap<Integer, List<AccountEvent>> bySeq = new TreeMap<>(BY_SEQ);
        Set<String> seenEventIds = new HashSet<>();

        for (AccountEvent event : history) {
            if (!seenEventIds.add(event.eventId())) {
                diagnostics.warn("Account '" + accountId + "': event '" + event.eventId()
                        + "' appears more than once, later copies ignored");
                continue;
            }

            List<AccountEvent> atSeq = bySeq.computeIfAbsent(event.seq(), seq -> new ArrayList<>());
            if (atSeq.stream().anyMatch(existing -> sameContent(existing, event))) {
                diagnostics.warn("Account '" + accountId + "': seq " + event.seq()
                        + " repeats an identical event under a second eventId '"
                        + event.eventId() + "', later copy ignored");
                continue;
            }
            atSeq.add(event);
        }
        reportSeqCollisions(accountId, bySeq, diagnostics);

        List<AccountEvent> ordered = bySeq.values().stream().flatMap(List::stream).toList();
        if (ordered.isEmpty()) {
            return Optional.empty();
        }

        AccountEvent first = ordered.get(0);
        if (!(first instanceof AccountEvent.AccountOpened opened)) {
            diagnostics.droppedAccount(accountId,
                    InconsistentHistoryException
                            .accountNeverOpened(accountId, first.eventId())
                            .getMessage());
            return Optional.empty();
        }

        Account account = Account.openedBy(opened);
        for (AccountEvent event : ordered.subList(1, ordered.size())) {
            try {
                account.apply(event);
            } catch (InconsistentHistoryException e) {
                // The event cannot be applied, but the account still has an
                // AccountOpened and so still owes an output line. Skip the one
                // event, keep the balance built so far, and say so on stderr.
                diagnostics.warn(e.getMessage() + " (event skipped)");
            }
        }

        return Optional.of(account.toBalanceLine());
    }

    /**
     * True when two events describe the same fact under different eventIds:
     * same type, same timestamp, same monetary content.
     *
     */
    private static boolean sameContent(AccountEvent left, AccountEvent right) {
        if (left.getClass() != right.getClass()) {
            return false;
        }
        if (!left.timestamp().equals(right.timestamp())) {
            return false;
        }
        if (left instanceof AccountEvent.Credited a && right instanceof AccountEvent.Credited b) {
            return a.amount().equals(b.amount());
        }
        if (left instanceof AccountEvent.Debited a && right instanceof AccountEvent.Debited b) {
            return a.amount().equals(b.amount());
        }
        if (left instanceof AccountEvent.InterestAccrued a
                && right instanceof AccountEvent.InterestAccrued b) {
            return a.rate().compareTo(b.rate()) == 0;
        }
        if (left instanceof AccountEvent.Reversed a && right instanceof AccountEvent.Reversed b) {
            return a.targetEventId().equals(b.targetEventId());
        }
        if (left instanceof AccountEvent.AccountOpened a
                && right instanceof AccountEvent.AccountOpened b) {
            return a.firstName().equals(b.firstName()) && a.surname().equals(b.surname());
        }
        return false;
    }

    /**
     * Reports seq values claimed by more than one distinct event. Redelivered
     * copies have already been filtered by eventId, so anything reaching here
     * is a genuine collision between different events.
     */
    private void reportSeqCollisions(String accountId,
                                     NavigableMap<Integer, List<AccountEvent>> bySeq,
                                     Diagnostics diagnostics) {
        bySeq.forEach((seq, atSeq) -> {
            if (atSeq.size() > 1) {
                diagnostics.warn("Account '" + accountId + "': seq " + seq
                        + " claimed by " + atSeq.size() + " distinct events"
                        + " (all applied, file order within the collision)");
            }
        });
    }

    /**
     * LinkedHashMap rather than TreeMap for the outer grouping.
     *
     * Determinism across JVMs matters, but sorting by accountId would be the
     * wrong order: output is sorted by surname, then firstName, then accountId,
     * and that belongs to BalanceWriter.
     */
    private Map<String, List<AccountEvent>> groupByAccount(List<AccountEvent> events) {
        Map<String, List<AccountEvent>> byAccount = new LinkedHashMap<>();
        for (AccountEvent event : events) {
            byAccount.computeIfAbsent(event.accountId(), id -> new ArrayList<>()).add(event);
        }
        return byAccount;
    }
}