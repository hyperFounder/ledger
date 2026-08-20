package com.riffagent.ledger.ingest;

import com.riffagent.ledger.exception.InputAccessException;
import com.riffagent.ledger.exception.MalformedEventException;
import com.riffagent.ledger.model.AccountEvent;
import com.riffagent.ledger.output.Diagnostics;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the event stream file, one JSON object per line.
 */
public final class EventLoader {

    private final EventParser parser;

    public EventLoader(EventParser parser) {
        this.parser = parser;
    }

    public List<AccountEvent> load(Path path, Diagnostics diagnostics) {
        if (!Files.exists(path)) {
            throw new InputAccessException(path, "file does not exist");
        }
        if (Files.isDirectory(path)) {
            throw new InputAccessException(path, "path is a directory");
        }
        if (!Files.isReadable(path)) {
            throw new InputAccessException(path, "file is not readable");
        }

        List<AccountEvent> events = new ArrayList<>();
        long lineNumber = 0;

        try (var lines = Files.lines(path, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    events.add(parser.parse(lineNumber, line));
                } catch (MalformedEventException e) {
                    diagnostics.skippedLine(e);
                }
            }
        } catch (UncheckedIOException e) {
            throw new InputAccessException(path, "read failed at line " + lineNumber);
        } catch (IOException e) {
            throw new InputAccessException(path, e);
        }

        return events;
    }
}