package com.riffagent.ledger.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyTest {

    @Nested
    @DisplayName("interest rounding: nearest penny, ties to even")
    class InterestRounding {

        @ParameterizedTest(name = "{0} x {1} -> {2}")
        @CsvSource({
                // The two cases the spec names outright.
                "1000.00, 0.001005, 1.00",   // 1.005 rounds down to the even penny
                "1000.00, 0.001015, 1.02",   // 1.015 rounds up to the even penny
                // Ties either side of both parities.
                "1000.00, 0.000025, 0.02",   // 0.025 -> 0.02
                "1000.00, 0.000035, 0.04",   // 0.035 -> 0.04
                // Non-ties round normally.
                "1000.00, 0.001006, 1.01",
                "1000.00, 0.001004, 1.00",
                // Realistic rate from the brief.
                "1500.00, 0.004375, 6.56",   // 6.5625 -> 6.56
                // Interest on a negative balance moves it further negative.
                "-100.00, 0.010000, -1.00",
                // Zero balance accrues nothing.
                "0.00, 0.004375, 0.00"
        })
        void roundsHalfEven(String balance, String rate, String expected) {
            Money result = Money.of(balance).times(new BigDecimal(rate));
            assertEquals(expected, result.asString());
        }

        @Test
        @DisplayName("a double-derived rate would round differently, so rates must stay BigDecimal")
        void rateMustNotComeFromADouble() {
            Money balance = Money.of("1000.00");
            BigDecimal exact = new BigDecimal("0.001005");

            assertEquals("1.00", balance.times(exact).asString());

            // new BigDecimal(double) exposes the binary representation: 0.001005 is
            // actually stored slightly above the tie, so it rounds up instead of to
            // the even penny. Guards the decimalValue() decision in EventParser.
            BigDecimal fromDouble = new BigDecimal(0.001005d);
            assertNotEquals(exact, fromDouble);
            assertEquals("1.01", balance.times(fromDouble).asString());
        }
    }

    @Nested
    @DisplayName("formatting")
    class Formatting {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({
                "0, 0.00",
                "0.00, 0.00",
                "1500, 1500.00",
                "1500.00, 1500.00",
                "12043.18, 12043.18",       // no thousands separator
                "-87.40, -87.40",
                "-0.00, 0.00",
                "1234567890.99, 1234567890.99"
        })
        void rendersExactlyTwoDecimals(String input, String expected) {
            assertEquals(expected, Money.of(input).asString());
        }

        @Test
        @DisplayName("negative zero renders as 0.00, never -0.00")
        void negativeZero() {
            Money zero = Money.of("5.00").minus(Money.of("5.00"));
            assertEquals("0.00", zero.asString());
            assertEquals("0.00", zero.negated().asString());
        }
    }

    @Nested
    @DisplayName("arithmetic")
    class Arithmetic {

        @Test
        void addsAndSubtracts() {
            Money balance = Money.ZERO
                    .plus(Money.of("1500.00"))
                    .minus(Money.of("249.99"));
            assertEquals("1250.01", balance.asString());
        }

        @Test
        void goesNegativeWithoutComplaint() {
            assertEquals("-87.40", Money.ZERO.minus(Money.of("87.40")).asString());
        }

        @Test
        void isImmutable() {
            Money original = Money.of("100.00");
            original.plus(Money.of("50.00"));
            assertEquals("100.00", original.asString());
        }

        @Test
        void equalityIgnoresConstructionPath() {
            assertEquals(Money.of("100.00"), Money.of("100"));
            assertEquals(Money.of("100.00").hashCode(), Money.of("100").hashCode());
        }

        @Test
        void comparesByValue() {
            assertTrue(Money.of("-1.00").compareTo(Money.ZERO) < 0);
            assertTrue(Money.of("0.01").compareTo(Money.ZERO) > 0);
        }
    }
}