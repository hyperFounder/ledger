package com.riffagent.ledger.exception;

/**
 * Base type for every failure this program raises deliberately.
 *
 * Unchecked by design: no layer between the failure and App can do anything
 * useful with these, so App is the only place that catches them. Each subtype
 * owns the process exit code it produces.
 */
public abstract class LedgerException extends RuntimeException {

    protected LedgerException(String message) {
        super(message);
    }

    protected LedgerException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Process exit code when this failure reaches App. */
    public abstract int exitCode();
}