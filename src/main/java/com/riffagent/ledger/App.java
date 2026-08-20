package com.riffagent.ledger;

import com.riffagent.ledger.exception.LedgerException;
import com.riffagent.ledger.ingest.EventLoader;
import com.riffagent.ledger.ingest.EventParser;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.model.BalanceLine;
import com.riffagent.ledger.output.BalanceWriter;
import com.riffagent.ledger.output.Diagnostics;
import com.riffagent.ledger.replay.AccountReplay;

import java.nio.file.Path;
import java.util.List;

/**
 * Entry point. Wires the four collaborators by hand, runs the pipeline, and
 * owns the only try/catch and the only System.exit in the program.
 * 0 = stdin    (input)
 * 1 = stdout   (results)
 * 2 = stderr   (warnings, errors)
 */
public final class App {

    private static final int EXIT_OK = 0;
    private static final int EXIT_USAGE = 64; // Wrong number of arguments
    private static final int EXIT_UNEXPECTED = 70; // Unexpected failure

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: run.sh <path-to-input-file>");
            System.exit(EXIT_USAGE);
        }

        Diagnostics diagnostics = new Diagnostics();
        try {
            run(Path.of(args[0]), diagnostics);
            diagnostics.writeTo(System.err);
            System.exit(EXIT_OK);
        } catch (LedgerException e) {
            diagnostics.writeTo(System.err);
            System.err.println("FATAL " + e.getMessage());
            System.exit(e.exitCode());
        } catch (RuntimeException e) {
            diagnostics.writeTo(System.err);
            System.err.println("FATAL unexpected failure: " + e);
            e.printStackTrace(System.err);
            System.exit(EXIT_UNEXPECTED);
        }
    }

    private static void run(Path input, Diagnostics diagnostics) {
        EventLoader loader = new EventLoader(new EventParser());
        AccountReplay replay = new AccountReplay();

        List<AccountEvent> events = loader.load(input, diagnostics);
        List<BalanceLine> lines = replay.run(events, diagnostics);

        BalanceWriter.toStdOut().write(lines);
    }
}