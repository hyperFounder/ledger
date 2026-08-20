package com.riffagent.ledger.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A signed monetary amount, always held at exactly two decimal places,
 * rounded HALF_EVEN. Immutable.
 *
 * Rounding happens at the moment an amount is created or posted, never at
 * print time, so the value written out is the value the ledger holds.
 */
public final class Money implements Comparable<Money> {

    public static final Money ZERO = new Money(BigDecimal.ZERO.setScale(2));

    private final BigDecimal value;

    private Money(BigDecimal value) {
        this.value = value;
    }

    /** Parses a decimal string from the event stream, e.g. "1500.00". */
    public static Money of(String decimal) {
        Objects.requireNonNull(decimal, "decimal");
        return new Money(new BigDecimal(decimal).setScale(2, RoundingMode.HALF_EVEN));
    }

    public static Money of(BigDecimal decimal) {
        Objects.requireNonNull(decimal, "decimal");
        return new Money(decimal.setScale(2, RoundingMode.HALF_EVEN));
    }

    public Money plus(Money other) {
        return new Money(value.add(other.value));
    }

    public Money minus(Money other) {
        return new Money(value.subtract(other.value));
    }

    public Money negated() {
        return new Money(value.negate());
    }

    /**
     * Interest: this balance multiplied by rate, rounded to the nearest penny
     * with ties going to the even penny. 1.005 -> 1.00, 1.015 -> 1.02.
     */
    public Money times(BigDecimal rate) {
        Objects.requireNonNull(rate, "rate");
        return new Money(value.multiply(rate).setScale(2, RoundingMode.HALF_EVEN));
    }

    public boolean isNegative() {
        return value.signum() < 0;
    }

    /**
     * Locale independent: no thousands separator, no currency symbol,
     * exactly two decimals, '-' prefix for negatives.
     */
    public String asString() {
        return value.toPlainString();
    }

    @Override
    public int compareTo(Money other) {
        return value.compareTo(other.value);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Money other && value.compareTo(other.value) == 0;
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return asString();
    }
}