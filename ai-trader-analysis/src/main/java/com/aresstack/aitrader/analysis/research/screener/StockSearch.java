package com.aresstack.aitrader.analysis.research.screener;

import java.util.List;
import java.util.Objects;

/**
 * A search: what a share must meet and which hits come first.
 *
 * @param id         never shown; stable, because it is stored
 * @param name       what the user calls it
 * @param purpose    what it finds, in one or two sentences; may be empty for an own search
 * @param conditions all of them must be met
 * @param order      hits are sorted by it; null for the newest pattern first
 * @param descending whether the highest value comes first
 */
public record StockSearch(String id, String name, String purpose, List<Condition> conditions, Operand order, boolean descending) {
    public StockSearch {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        purpose = purpose == null ? "" : purpose.strip();
        conditions = List.copyOf(conditions);
    }

    public StockSearch named(String other) {
        return new StockSearch(id, other, purpose, conditions, order, descending);
    }

    /** The same search with other conditions. */
    public StockSearch asking(List<Condition> others) {
        return new StockSearch(id, name, purpose, others, order, descending);
    }
}
