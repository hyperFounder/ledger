package com.riffagent.ledger.exception;

import java.nio.file.Path;

/**
 * The input file could not be opened or read: missing, a directory, no read
 * permission, or an IO failure part way through the stream.
 *
 * Always fatal. A partially read stream cannot produce trustworthy balances,
 * so nothing is written to stdout.
 */
public final class InputAccessException extends LedgerException {

    private final Path path;

    public InputAccessException(Path path, String reason) {
        super("Cannot read input file '" + path + "': " + reason);
        this.path = path;
    }

    public InputAccessException(Path path, Throwable cause) {
        super("Cannot read input file '" + path + "': " + describe(cause), cause);
        this.path = path;
    }

    private static String describe(Throwable cause) {
        String message = cause.getMessage();
        return (message == null || message.isBlank())
                ? cause.getClass().getSimpleName()
                : message;
    }

    public Path path() {
        return path;
    }

    @Override
    public int exitCode() {
        return 2;
    }
}