package com.riffagent.ledger.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One event from the stream. Sealed, so replay can dispatch over a closed set
 * and the compiler flags any type left unhandled.
 *
 */
public sealed interface AccountEvent {

    String eventId();
    String accountId();
    int seq();
    Instant timestamp();

    record AccountOpened(String eventId, String accountId, int seq, Instant timestamp,
                         String firstName, String surname) implements AccountEvent {
        public AccountOpened {
            requireHeader(eventId, accountId, seq, timestamp);
            Objects.requireNonNull(firstName, "firstName");
            Objects.requireNonNull(surname, "surname");
        }
    }

    record Credited(String eventId, String accountId, int seq, Instant timestamp,
                    Money amount) implements AccountEvent {
        public Credited {
            requireHeader(eventId, accountId, seq, timestamp);
            Objects.requireNonNull(amount, "amount");
        }
    }

    record Debited(String eventId, String accountId, int seq, Instant timestamp,
                   Money amount) implements AccountEvent {
        public Debited {
            requireHeader(eventId, accountId, seq, timestamp);
            Objects.requireNonNull(amount, "amount");
        }
    }

    record InterestAccrued(String eventId, String accountId, int seq, Instant timestamp,
                           BigDecimal rate) implements AccountEvent {
        public InterestAccrued {
            requireHeader(eventId, accountId, seq, timestamp);
            Objects.requireNonNull(rate, "rate");
        }
    }

    record Reversed(String eventId, String accountId, int seq, Instant timestamp,
                    String targetEventId) implements AccountEvent {
        public Reversed {
            requireHeader(eventId, accountId, seq, timestamp);
            Objects.requireNonNull(targetEventId, "targetEventId");
        }
    }

    private static void requireHeader(String eventId, String accountId, int seq, Instant timestamp) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(timestamp, "timestamp");
        if (seq < 1) {
            throw new IllegalArgumentException("seq must be >= 1, got " + seq);
        }
    }
}