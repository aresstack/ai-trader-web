package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.indexes.IndexBoard.Item;
import com.aresstack.aitrader.application.indexes.IndexBoard.Shelf;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.control.TableColumn;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The indexes below headings, the best known of each at once and the others with one click. A click on the title of a column
 * makes one list of them in that order, a third one brings the headings back.
 */
final class IndexTable extends LineTable {
    private final IndexRows rows;
    private final TableColumns columns;
    private List<Shelf> board = List.of();
    private boolean whole;

    IndexTable(DesktopContext context, Clock clock, IndexRows rows) {
        super(context, clock, "index-catalog", "Indizes", 25, 22);
        this.rows = rows;
        sorts();
        TableColumn<Line, Line> name = names("index-name", "Index");
        name.setCellFactory(cells -> new Name());
        TableColumn<Line, ?> price = quotes.price("index-price", true), change = quotes.change("index-change"), course = quotes.line("index-line"),
                week = quotes.percent("index-week", "1 Woche", Stored::week, true), month = quotes.percent("index-month", "1 Monat", Stored::month, true),
                year = quotes.percent("index-year", "1 Jahr", Stored::year, true), high = quotes.percent("index-high", "Zum Hoch", Stored::belowHigh, false),
                country = quotes.text("index-country", "Land", row -> entry(row).geography(), row -> entry(row).geography()),
                sector = quotes.text("index-sector", "Branche", row -> String.join(", ", entry(row).sectors()), row -> String.join(", ", entry(row).sectors())),
                members = quotes.text("index-count", "Werte", row -> count(entry(row)), row -> size(entry(row))),
                time = quotes.time("index-time");
        getColumns().setAll(List.of(name, price, change, course, week, month, year, high, country, sector, members, time));
        columns = quotes.filledByName(TableColumns.of(this, "index-list"), name, QuoteColumns.NAME).always(name, change)
                .optional(price, course, month, year, week, high, time, country, members, sector)
                .numbers(price, change, week, month, year, high, members, time)
                .offAtFirst(time, country, sector, members)
                .explain(price, "Der Stand des Index in Punkten.")
                .explain(change, "Veränderung am letzten Handelstag. Steht neben der Überschrift ein Tag, ist er gemeint, weil es heute noch keine Kurse gibt.")
                .explain(course, "Schlussstände der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(high, "So weit steht der Index unter dem höchsten Stand der letzten zwölf Monate.")
                .explain(members, "So viele Werte des Index nennt comdirect.")
                .explain(time, "Von wann der Kurs ist.")
                .install();
    }

    private static IndexEntry entry(Quoted row) {
        return ((IndexRow) row).entry();
    }

    static int size(IndexEntry entry) {
        return entry.members().map(list -> list.members().size()).orElse(0);
    }

    static String count(IndexEntry entry) {
        return size(entry) == 0 ? "" : String.format(Locale.GERMANY, "%,d", size(entry));
    }

    @Override TableColumns columns() {
        return columns;
    }

    /**
     * Shows these indexes; the selected one stays selected as long as it is among them, else the first one is.
     *
     * @param whole  whether nothing is left out, e.g. because somebody looks for a word
     * @param prices their stored days; null while nobody has read any
     */
    void show(List<Shelf> next, boolean whole, MarketFacts prices) {
        for (Shelf shelf : next) for (Item item : shelf.items()) rows.of(item.entry(), prices);
        board = next;
        this.whole = whole;
        arrange();
        arrived();
        columns.refresh();
    }

    @Override List<Line> lines() {
        Comparator<Quoted> order = quotes.order();
        List<Line> next = new ArrayList<>();
        if (order != null) {
            board.stream().flatMap(shelf -> shelf.items().stream()).map(item -> rows.get(item.isin())).sorted(order).forEach(row -> next.add(new Line.Entry(row, row.name())));
            return next;
        }
        for (Shelf shelf : board) {
            boolean all = whole || isOpen(shelf.name());
            next.add(new Line.Heading(shelf.name()));
            shelf.main().forEach(item -> next.add(new Line.Entry(rows.get(item.isin()), item.name())));
            if (all) shelf.rest().forEach(item -> next.add(new Line.Entry(rows.get(item.isin()), item.name())));
            if (!whole && !shelf.rest().isEmpty()) next.add(new Line.More(shelf.name(), shelf.rest().size(), all));
        }
        return next;
    }

    @Override Map<String, Collection<Quoted>> dated() {
        Map<String, Collection<Quoted>> dated = new LinkedHashMap<>();
        for (Shelf shelf : board) dated.put(shelf.name(), shelf.items().stream().map(item -> (Quoted) rows.get(item.isin())).toList());
        return dated;
    }

    @Override boolean bringIn(String isin) {
        Shelf home = board.stream().filter(shelf -> shelf.items().stream().anyMatch(item -> item.isin().equalsIgnoreCase(isin))).findFirst().orElse(null);
        if (home == null || isOpen(home.name())) return false;
        fold(home.name());
        return true;
    }

    private final class Name extends NameCell {
        @Override String about(Line line) {
            return line instanceof Line.Entry entry ? IndexTable.about(entry.index()) : "";
        }

        @Override String said(Line line) {
            return line instanceof Line.Entry entry ? entry.name() : "";
        }
    }

    /** What the name alone does not say. */
    static String about(IndexRow index) {
        String meaning = IndexGuide.bundled().meaning(index.isin()), listed = index.entry().index().name();
        return index.name() + (meaning.isEmpty() ? "" : "\n" + meaning) + "\n" + (listed.equals(index.name()) ? "" : "Bei comdirect: " + listed + "\n") + "ISIN " + index.isin();
    }
}
