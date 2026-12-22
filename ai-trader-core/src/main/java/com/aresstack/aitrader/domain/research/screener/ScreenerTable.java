package com.aresstack.aitrader.domain.research.screener;

import java.util.List;

/**
 * What a provider delivered for one run before it is checked: the rows of every page that could
 * be read and what the provider said about the whole result.
 *
 * @param columns        column headings in table order
 * @param rows           rows of all pages read, in provider order (may still contain page overlaps)
 * @param reportedTotal  number of hits the provider stated for the whole result; null when not stated
 * @param pagesComplete  false when a result page is known to be missing
 * @param confirmedEmpty true when an empty result was stated explicitly (by the provider or the user)
 * @param mode           how the table was obtained
 * @param dataAsOf       the provider's statement about the age of its data; empty when unknown
 * @param notes          remarks for the user, e.g. a missing earnings column
 */
public record ScreenerTable(List<String> columns, List<ScreenerRow> rows, Integer reportedTotal, boolean pagesComplete,
                            boolean confirmedEmpty, Access mode, String dataAsOf, List<String> notes) {
    /** How a table reached the application. */
    public enum Access {
        DIRECT("direkt abgerufen"), MANUAL("manuell eingefügt"), COMPUTED("selbst berechnet");

        private final String label;

        Access(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public ScreenerTable {
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null ? List.of() : List.copyOf(rows);
        mode = mode == null ? Access.MANUAL : mode;
        dataAsOf = dataAsOf == null ? "" : dataAsOf;
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    public ScreenerTable confirmEmpty() {
        return new ScreenerTable(columns, rows, reportedTotal, pagesComplete, true, mode, dataAsOf, notes);
    }
}
