package com.riffagent.ledger.output;

import com.riffagent.ledger.model.BalanceLine;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.Writer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the result lines to stdout and nothing else.
 *
 * UTF-8 explicitly, '\n' explicitly, one trailing newline. The whole output is
 * built before the first byte is written, so a failure part way through replay
 * never leaves a partial ledger on stdout.
 */
public final class BalanceWriter {

    private final OutputStream out;

    public BalanceWriter(OutputStream out) {
        this.out = out;
    }

    public static BalanceWriter toStdOut() {
        return new BalanceWriter(System.out);
    }

    public void write(List<BalanceLine> lines) {
        List<BalanceLine> sorted = new ArrayList<>(lines);
        sorted.sort(null); // BalanceLine is Comparable: surname, firstName, accountId

        StringBuilder body = new StringBuilder();
        for (BalanceLine line : sorted) {
            body.append(line.render()).append('\n');
        }

        try {
            Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
            writer.write(body.toString());
            writer.flush();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed writing results to stdout", e);
        }
    }
}