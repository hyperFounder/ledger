package com.riffagent.ledger.ingest;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The "type" discriminator on the wire.
 *
 * An enum here, rather than in model, because this is a parsing concern: the
 * model uses distinct record types, so nothing downstream ever switches on a
 * string. Keeping the set closed means an unknown type fails loudly at the
 * boundary instead of being silently skipped.
 */
public enum EventType {

    ACCOUNT_OPENED("AccountOpened"),
    CREDITED("Credited"),
    DEBITED("Debited"),
    INTEREST_ACCRUED("InterestAccrued"),
    REVERSED("Reversed");

    private static final Map<String, EventType> BY_WIRE_NAME =
            Stream.of(values()).collect(Collectors.toMap(EventType::wireName, t -> t));

    private final String wireName;

    EventType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static Optional<EventType> fromWireName(String wireName) {
        return Optional.ofNullable(BY_WIRE_NAME.get(wireName));
    }

    public static String knownNames() {
        return Stream.of(values()).map(EventType::wireName).collect(Collectors.joining(", "));
    }
}