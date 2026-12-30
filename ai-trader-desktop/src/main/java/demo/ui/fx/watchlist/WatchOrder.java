package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;

/** The orders a watchlist offers by name. A click on the title of a column gives any other; the user's own order is never lost. */
enum WatchOrder {
    URGENT("Wichtiges zuerst", QuoteColumn.URGENT, false),
    OWN("Eigene Reihenfolge", null, true),
    MOVE("Größte Bewegung", QuoteColumn.MOVE, false),
    NAME("Name", QuoteColumn.NAME, true),
    DATE("Nächster Termin", QuoteColumn.NEXT_DATE, true);

    private final String label;
    private final QuoteColumn column;
    private final boolean ascending;

    WatchOrder(String label, QuoteColumn column, boolean ascending) {
        this.label = label;
        this.column = column;
        this.ascending = ascending;
    }

    String label() {
        return label;
    }

    /** The column that decides; null for the user's own order. */
    QuoteColumn by() {
        return column;
    }

    WatchlistSettings in(WatchlistSettings settings) {
        return settings.withSort(column == null ? null : column.id(), ascending);
    }

    /** The one in effect; null when the list is sorted by a column that has no name here, or the other way round. */
    static WatchOrder of(WatchlistSettings settings) {
        QuoteColumn sorted = QuoteColumn.parse(settings.sortColumn()).orElse(null);
        for (WatchOrder order : values()) {
            if (order.column == sorted && (sorted == null || order.ascending == settings.sortAscending())) return order;
        }
        return null;
    }
}
