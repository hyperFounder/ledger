package com.riffagent.ledger.model;

import java.util.Objects;

/**
 * One output row.
 *
 * Ordering is the spec's: surname, then firstName, then accountId, compared by
 * Unicode code point via String.compareTo.
 */
public record BalanceLine(String surname, String firstName, String accountId, Money balance)
        implements Comparable<BalanceLine> {

    public BalanceLine {
        Objects.requireNonNull(surname, "surname");
        Objects.requireNonNull(firstName, "firstName");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(balance, "balance");
    }

    @Override
    public int compareTo(BalanceLine other) {
        int bySurname = surname.compareTo(other.surname);
        if (bySurname != 0) {
            return bySurname;
        }
        int byFirstName = firstName.compareTo(other.firstName);
        if (byFirstName != 0) {
            return byFirstName;
        }
        return accountId.compareTo(other.accountId);
    }

    /** "Lovelace Ada 1500.00" */
    public String render() {
        return surname + " " + firstName + " " + balance.asString();
    }
}