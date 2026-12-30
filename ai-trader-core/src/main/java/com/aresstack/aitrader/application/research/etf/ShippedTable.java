package com.aresstack.aitrader.application.research.etf;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** A table shipped next to the classes of this package: columns between tabs, lines that begin with # are notes. */
final class ShippedTable {
    private ShippedTable() {
    }

    static List<String[]> rows(String resource) {
        try (InputStream stream = ShippedTable.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException(resource + " fehlt im Programm.");
            return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#")).map(line -> line.split("\t", -1)).toList();
        } catch (IOException unreadable) {
            throw new IllegalStateException(resource + " ist nicht lesbar.", unreadable);
        }
    }
}
