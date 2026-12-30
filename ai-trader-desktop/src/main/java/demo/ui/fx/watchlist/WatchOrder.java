package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;

/** The orders a watchlist offers by name. A click on the title of a column gives any other; the user's own order is never lost. */
enum WatchOrder {
    URGENT("Wichtiges zuerst", QuoteColumn.URGENT, false, "Was heute Aufmerksamkeit braucht, steht oben, alles andere in deiner Reihenfolge."),
    OWN("Eigene Reihenfolge", null, true, "Wie du die Werte aufgenommen oder mit der Maus gelegt hast."),
    MOVE("Größte Bewegung", QuoteColumn.MOVE, false, "Der stärkste Tag zuerst, ob nach oben oder nach unten."),
    NAME("Name", QuoteColumn.NAME, true, "Von A bis Z."),
    DATE("Nächster Termin", QuoteColumn.NEXT_DATE, true, "Wer als Nächstes Zahlen vorlegt oder ohne Dividende gehandelt wird, steht oben."),
    WISH("Nächster Wunschkurs", QuoteColumn.WISH, true, "Wer deinem Wunschkurs am nächsten ist, steht oben.");

    private final String label;
    private final QuoteColumn column;
    private final boolean ascending;
    private final String about;

    WatchOrder(String label, QuoteColumn column, boolean ascending, String about) {
        this.label = label;
        this.column = column;
        this.ascending = ascending;
        this.about = about;
    }

    String label() {
        return label;
    }

    /** Which value comes first. */
    String about() {
        return about;
    }

    /** Why a list cannot be put in this order while nothing is known of what decides it; null for an order that is always possible. */
    String missing() {
        return switch (this) {
            case DATE -> "Zu keinem Wert dieser Liste ist ein Termin bekannt.";
            case WISH -> "Zu keinem Wert dieser Liste steht ein Wunschkurs. Ein Rechtsklick auf einen Wert und „Notiz und Wunschkurs …“ trägt ihn ein.";
            default -> null;
        };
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
