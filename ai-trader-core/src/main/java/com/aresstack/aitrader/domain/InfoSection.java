package com.aresstack.aitrader.domain;

import java.util.List;

/**
 * A labelled table exactly as the provider showed it: for sections AiTrader does not interpret
 * (yet), such as customer-only forecast or analyst tables, so nothing the provider offers is
 * lost and the UI can still show it with its source.
 *
 * @param columns header cells; empty when the table has no header
 * @param rows    cells per row in the provider's order, the row label first when there is one
 */
public record InfoSection(String title, List<String> columns, List<List<String>> rows) {
    public InfoSection {
        title = title == null ? "" : title;
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }
}
