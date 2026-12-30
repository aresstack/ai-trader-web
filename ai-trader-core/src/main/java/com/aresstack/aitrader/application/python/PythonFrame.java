package com.aresstack.aitrader.application.python;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A table of the program's data for a script, column by column.
 *
 * @param columns the columns in their order, all of one length; an entry is a text, a number, a flag, a
 *                {@link java.time.LocalDate}, a {@link java.time.LocalDateTime} in the user's time zone, or null
 * @param about   what holds for the whole table, e.g. the currency: texts, numbers, flags or maps of these
 * @param origin  where the data come from, in one line for the user; empty when that goes without saying
 */
public record PythonFrame(Map<String, List<?>> columns, Map<String, Object> about, String origin) {
    public PythonFrame {
        Map<String, List<?>> copy = new LinkedHashMap<>();
        int length = -1;
        for (Map.Entry<String, List<?>> column : columns.entrySet()) {
            List<?> values = Collections.unmodifiableList(new ArrayList<>(column.getValue()));
            if (length >= 0 && values.size() != length) {
                throw new IllegalArgumentException("Column " + column.getKey() + " has " + values.size() + " entries, not " + length);
            }
            length = values.size();
            copy.put(column.getKey(), values);
        }
        columns = Collections.unmodifiableMap(copy);
        about = Collections.unmodifiableMap(new LinkedHashMap<>(about));
        origin = origin == null ? "" : origin;
    }

    public int rows() {
        return columns.isEmpty() ? 0 : columns.values().iterator().next().size();
    }
}
