package com.aresstack.aitrader.application.impact;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads the tables shipped with the application: one record per line, columns separated by a tab, {@code #} for remarks. */
final class TableFile {
    private TableFile() {
    }

    static List<String[]> rows(String resource, int columns) {
        try (InputStream in = TableFile.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Datendatei fehlt: " + resource);
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return rows(lines, resource, columns);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** The columns of each line, stripped; short lines are filled with empty texts. */
    static List<String[]> rows(List<String> lines, String resource, int columns) {
        List<String[]> rows = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length > columns) throw new IllegalArgumentException(resource + ": zu viele Spalten: " + line);
            String[] row = new String[columns];
            for (int column = 0; column < columns; column++) row[column] = column < parts.length ? parts[column].strip() : "";
            rows.add(row);
        }
        return rows;
    }
}
