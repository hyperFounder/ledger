package com.riffagent.ledger.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riffagent.ledger.exception.MalformedEventException;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Turns one JSON line into one AccountEvent.
 *
 */

public final class EventParser {

    private final ObjectMapper mapper = new ObjectMapper();

    public AccountEvent parse(long lineNumber, String line) {
        JsonNode node = readTree(lineNumber, line);

        String rawType = requiredText(lineNumber, line, node, "type");
        EventType type = EventType.fromWireName(rawType).orElseThrow(() ->
                new MalformedEventException(lineNumber, line,
                        "unknown type '" + rawType + "', expected one of: " + EventType.knownNames()));

        String eventId = requiredText(lineNumber, line, node, "eventId");
        String accountId = requiredText(lineNumber, line, node, "accountId");
        int seq = requiredSeq(lineNumber, line, node);
        Instant timestamp = requiredTimestamp(lineNumber, line, node);

        try {
            return switch (type) {
                case ACCOUNT_OPENED -> new AccountEvent.AccountOpened(
                        eventId, accountId, seq, timestamp,
                        requiredText(lineNumber, line, node, "firstName"),
                        requiredText(lineNumber, line, node, "surname"));

                case CREDITED -> new AccountEvent.Credited(
                        eventId, accountId, seq, timestamp,
                        requiredAmount(lineNumber, line, node));

                case DEBITED -> new AccountEvent.Debited(
                        eventId, accountId, seq, timestamp,
                        requiredAmount(lineNumber, line, node));

                case INTEREST_ACCRUED -> new AccountEvent.InterestAccrued(
                        eventId, accountId, seq, timestamp,
                        requiredRate(lineNumber, line, node));

                case REVERSED -> new AccountEvent.Reversed(
                        eventId, accountId, seq, timestamp,
                        requiredText(lineNumber, line, node, "targetEventId"));
            };
        } catch (IllegalArgumentException e) {
            // Invariants enforced by the record constructors, e.g. seq < 1.
            throw new MalformedEventException(lineNumber, line, e.getMessage(), e);
        }
    }

    private JsonNode readTree(long lineNumber, String line) {
        try {
            JsonNode node = mapper.readTree(line);
            if (node == null || !node.isObject()) {
                throw new MalformedEventException(lineNumber, line, "not a JSON object");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new MalformedEventException(lineNumber, line, "invalid JSON", e);
        }
    }

    private String requiredText(long lineNumber, String line, JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            throw new MalformedEventException(lineNumber, line,
                    "missing or non-string field '" + field + "'");
        }
        return value.textValue();
    }

    private int requiredSeq(long lineNumber, String line, JsonNode node) {
        JsonNode value = node.get("seq");
        if (value == null || !value.canConvertToInt()) {
            throw new MalformedEventException(lineNumber, line,
                    "missing or non-integer field 'seq'");
        }
        return value.intValue();
    }

    private Instant requiredTimestamp(long lineNumber, String line, JsonNode node) {
        String raw = requiredText(lineNumber, line, node, "timestamp");
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException e) {
            throw new MalformedEventException(lineNumber, line,
                    "timestamp '" + raw + "' is not an ISO-8601 instant", e);
        }
    }

    private Money requiredAmount(long lineNumber, String line, JsonNode node) {
        String raw = requiredText(lineNumber, line, node, "amount");
        BigDecimal amount;
        try {
            amount = new BigDecimal(raw);
        } catch (NumberFormatException e) {
            throw new MalformedEventException(lineNumber, line,
                    "amount '" + raw + "' is not a decimal", e);
        }
        if (amount.signum() < 0) {
            throw new MalformedEventException(lineNumber, line,
                    "amount '" + raw + "' is negative");
        }
        if (amount.scale() > 2) {
            throw new MalformedEventException(lineNumber, line,
                    "amount '" + raw + "' has more than two decimal places");
        }
        return Money.of(amount);
    }

    private BigDecimal requiredRate(long lineNumber, String line, JsonNode node) {
        JsonNode value = node.get("rate");
        if (value == null || !value.isNumber()) {
            throw new MalformedEventException(lineNumber, line,
                    "missing or non-numeric field 'rate'");
        }
        // decimalValue(), never doubleValue(): 0.004375 as a double carries a
        // binary tail that can flip a HALF_EVEN tie in the wrong direction.
        return value.decimalValue();
    }
}