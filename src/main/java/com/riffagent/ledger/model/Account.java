package com.riffagent.ledger.model;

import com.riffagent.ledger.exception.InconsistentHistoryException;

import java.util.HashMap;
import java.util.Map;

/**
 * One account's state, built by applying its events in seq order.
 *
 * Records the realised delta of every applied event against its eventId, so a
 * reversal removes the amount that was actually posted rather than one
 * recomputed at reversal time. This matters for InterestAccrued, where
 * recomputing against a later balance gives a different penny.
 */
public final class Account {

    private final String accountId;
    private final String firstName;
    private final String surname;

    private Money balance = Money.ZERO;
    private final Map<String, Money> realisedDeltas = new HashMap<>();

    private Account(AccountEvent.AccountOpened opened) {
        this.accountId = opened.accountId();
        this.firstName = opened.firstName();
        this.surname = opened.surname();
        this.realisedDeltas.put(opened.eventId(), Money.ZERO);
    }

    public static Account openedBy(AccountEvent.AccountOpened opened) {
        return new Account(opened);
    }

    /** Applies one event, in seq order. Not thread safe by design. */
    public void apply(AccountEvent event) {
        Money delta = deltaOf(event);
        balance = balance.plus(delta);
        realisedDeltas.put(event.eventId(), delta);
    }

    private Money deltaOf(AccountEvent event) {
        if (event instanceof AccountEvent.Credited e) {
            return e.amount();
        }
        if (event instanceof AccountEvent.Debited e) {
            return e.amount().negated();
        }
        if (event instanceof AccountEvent.InterestAccrued e) {
            return balance.times(e.rate());
        }
        if (event instanceof AccountEvent.Reversed e) {
            Money original = realisedDeltas.get(e.targetEventId());
            if (original == null) {
                throw InconsistentHistoryException.unknownReversalTarget(
                        accountId, e.eventId(), e.targetEventId());
            }
            return original.negated();
        }
        if (event instanceof AccountEvent.AccountOpened e) {
            throw InconsistentHistoryException.alreadyOpened(accountId, e.eventId());
        }
        throw new IllegalStateException("Unhandled event type: " + event.getClass());
    }

    public BalanceLine toBalanceLine() {
        return new BalanceLine(surname, firstName, accountId, balance);
    }

    public String accountId() {
        return accountId;
    }

    public Money balance() {
        return balance;
    }
}