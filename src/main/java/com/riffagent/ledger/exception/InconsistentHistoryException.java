package com.riffagent.ledger.exception;

/**
 * The events parsed cleanly but do not form a valid account history: a
 * reversal pointing at an event that was never seen, a duplicate seq, an
 * event on an account with no AccountOpened, or a second AccountOpened.
 *
 */
public final class InconsistentHistoryException extends LedgerException {

    private final String accountId;
    private final String eventId;

    private InconsistentHistoryException(String accountId, String eventId, String reason) {
        super("Account '" + accountId + "', event '" + eventId + "': " + reason);
        this.accountId = accountId;
        this.eventId = eventId;
    }

    public static InconsistentHistoryException unknownReversalTarget(
            String accountId, String eventId, String targetEventId) {
        return new InconsistentHistoryException(accountId, eventId,
                "reversal targets event '" + targetEventId + "', which was never applied");
    }

    public static InconsistentHistoryException duplicateSeq(
            String accountId, String eventId, int seq) {
        return new InconsistentHistoryException(accountId, eventId,
                "seq " + seq + " already used on this account");
    }

    public static InconsistentHistoryException accountNeverOpened(
            String accountId, String eventId) {
        return new InconsistentHistoryException(accountId, eventId,
                "event applies to an account with no AccountOpened");
    }

    public static InconsistentHistoryException alreadyOpened(
            String accountId, String eventId) {
        return new InconsistentHistoryException(accountId, eventId,
                "a second AccountOpened was seen for this account");
    }

    public static InconsistentHistoryException reversalOfReversal(
            String accountId, String eventId, String targetEventId) {
        return new InconsistentHistoryException(accountId, eventId,
                "reversal targets '" + targetEventId + "', which is itself a reversal");
    }

    public String accountId() {
        return accountId;
    }

    public String eventId() {
        return eventId;
    }

    @Override
    public int exitCode() {
        return 4;
    }
}