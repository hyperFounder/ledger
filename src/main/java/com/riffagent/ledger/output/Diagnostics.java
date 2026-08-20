package com.riffagent.ledger.output;

import com.riffagent.ledger.exception.MalformedEventException;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects everything that belongs on stderr.
 *
 * Gathered during the run rather than printed as it happens, so the caller
 * decides where warnings go and tests can assert on them without capturing a
 * stream. Nothing here ever touches stdout.
 */
public final class Diagnostics {

    private final List<String> warnings = new ArrayList<>();
    private int skippedLines;
    private int droppedAccounts;

    /** A line that could not be parsed and was skipped. */
    public void skippedLine(MalformedEventException e) {
        skippedLines++;
        warnings.add("SKIPPED " + e.getMessage());
    }

    /** An account whose events could not be replayed, so it produces no output line. */
    public void droppedAccount(String accountId, String reason) {
        droppedAccounts++;
        warnings.add("DROPPED account '" + accountId + "': " + reason);
    }

    /** Anything else worth surfacing that is not a skip or a drop. */
    public void warn(String message) {
        warnings.add("WARN " + message);
    }

    public boolean isEmpty() {
        return warnings.isEmpty();
    }

    public int skippedLines() {
        return skippedLines;
    }

    public int droppedAccounts() {
        return droppedAccounts;
    }

    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    /** Writes every warning, then a one-line summary if anything was skipped or dropped. */
    public void writeTo(PrintStream err) {
        for (String warning : warnings) {
            err.println(warning);
        }
        if (skippedLines > 0 || droppedAccounts > 0) {
            err.println("SUMMARY " + skippedLines + " line(s) skipped, "
                    + droppedAccounts + " account(s) dropped");
        }
        err.flush();
    }
}