package com.aresstack.aitrader.application.export;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Column titles and rows of display values, independent of the UI table they came from.
 * Missing values are {@code null} or shorter rows; both are written as empty fields.
 */
public record CsvTable(List<String> headers, List<List<String>> rows) {
    public CsvTable {
        headers = List.copyOf(headers);
        List<List<String>> copy = new ArrayList<>(rows.size());
        for (List<String> row : rows) copy.add(Collections.unmodifiableList(new ArrayList<>(row)));
        rows = Collections.unmodifiableList(copy);
    }

    /** Value at a position, {@code null} when the row is shorter. */
    public String value(int row, int column) {
        List<String> values = rows.get(row);
        return column < values.size() ? values.get(column) : null;
    }
}
