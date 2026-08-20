package com.riffagent.ledger.exception;

/**
 * One line of the stream could not be turned into an event: bad JSON, an
 * unknown "type", or a missing or unparseable field.
 *
 * Carries the line number and the raw line so the diagnostic on stderr points
 * at the offending input rather than at a stack frame.
 */
public final class MalformedEventException extends LedgerException {

    private static final int MAX_ECHO = 200;

    private final long lineNumber;
    private final String rawLine;

    public MalformedEventException(long lineNumber, String rawLine, String reason) {
        this(lineNumber, rawLine, reason, null);
    }

    public MalformedEventException(long lineNumber, String rawLine, String reason, Throwable cause) {
        super("Line " + lineNumber + ": " + reason + " [" + truncate(rawLine) + "]", cause);
        this.lineNumber = lineNumber;
        this.rawLine = rawLine;
    }

    private static String truncate(String line) {
        if (line == null) {
            return "";
        }
        String flat = line.strip().replace('\n', ' ').replace('\r', ' ');
        return flat.length() <= MAX_ECHO ? flat : flat.substring(0, MAX_ECHO) + "...";
    }

    public long lineNumber() {
        return lineNumber;
    }

    public String rawLine() {
        return rawLine;
    }

    @Override
    public int exitCode() {
        return 3;
    }
}