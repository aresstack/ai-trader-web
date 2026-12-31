package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.CellTip;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.stage.WindowEvent;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Companies with their prices: those in an index, the winners of the day first, or all of a country or a line of business. */
final class ShareTable extends TableView<ShareRow> {
    private static final double NARROW = 320, NAME = 190, SHORT_NAME = 130;

    private final CellTip tips = new CellTip();
    private final ObservableList<ShareRow> rows = FXCollections.observableArrayList();
    private final QuoteColumns<ShareRow> quotes;
    private final TableColumns columns;
    private List<ShareRow> all = List.of();
    private Consumer<ShareRow> onOwnChart = share -> { };

    private ShareTable(DesktopContext context, Clock clock, String id, String title, boolean wide) {
        setId(id);
        getStyleClass().add("index-table");
        setAccessibleText(title);
        fixedCellSizeProperty().bind(ThemeManager.get().row(25, 22));
        setItems(rows);

        quotes = new QuoteColumns<>(this, row -> row, clock);
        TableColumn<ShareRow, ShareRow> name = new TableColumn<>("Name");
        name.setId("share-name");
        name.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        name.setCellFactory(cells -> new NameCell());
        quotes.byName(name);
        TableColumn<ShareRow, ?> price = quotes.price("share-price", false), change = quotes.change("share-change"), course = quotes.line("share-line"),
                week = quotes.percent("share-week", "1 Woche", Stored::week, true), month = quotes.percent("share-month", "1 Monat", Stored::month, true),
                year = quotes.percent("share-year", "1 Jahr", Stored::year, true), high = quotes.percent("share-high", "Zum Hoch", Stored::belowHigh, false),
                country = quotes.text("share-country", "Land", row -> company(row).countryName(), row -> company(row).countryName()),
                sector = quotes.text("share-sector", "Branche", ShareTable::sector, ShareTable::sector),
                indexes = quotes.text("share-indexes", "Indizes", row -> String.valueOf(company(row).indexes().size()), row -> company(row).indexes().size()),
                isin = quotes.text("share-isin", "ISIN", Quoted::isin, Quoted::isin), time = quotes.time("share-time");
        getColumns().setAll(List.of(name, price, change, course, week, month, year, high, country, sector, indexes, isin, time));
        if (!wide) winnersOrLosers(change);
        TableColumns fit = TableColumns.of(this, id + "-list").always(name, change).fills(name, NAME).numbers(price, change, week, month, year, high, indexes, time);
        if (wide) fit.optional(price, country, sector, course, month, year, week, high, indexes, time, isin).offAtFirst(indexes, time, isin);
        else fit.optional(price, course, month, year, week, high, time, country, sector, indexes, isin).offAtFirst(time, country, sector, indexes, isin);
        columns = fit.explain(change, "Veränderung am letzten Handelstag." + (wide ? "" : " Ein Klick stellt die größten Verlierer nach oben, noch einer wieder die Gewinner."))
                .explain(course, "Schlusskurse der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(high, "So weit steht der Kurs unter dem höchsten der letzten zwölf Monate.")
                .explain(country, "Das Land, in dem das Unternehmen seinen Sitz hat.")
                .explain(sector, "Aus den Branchenindizes, in denen das Unternehmen ist.")
                .explain(indexes, "In so vielen Indizes ist das Unternehmen.")
                .explain(time, "Von wann der Kurs ist.")
                .explain(name, wide ? "Die bekanntesten stehen oben. Ein Klick ordnet nach dem Alphabet." : "Die Werte im Index. Ein Klick ordnet nach dem Alphabet.")
                .install();
        // In the side column a name may be a little shorter, else there would be no room for a price beside it.
        widthProperty().map(width -> width.doubleValue() < NARROW ? SHORT_NAME : NAME).addListener((observable, before, comfort) -> columns.fills(name, comfort));
        setSortPolicy(table -> {
            arrange();
            return true;
        });
        setRowFactory(table -> row(context));
        InstrumentDrag.source(this, () -> Optional.ofNullable(getSelectionModel().getSelectedItem()).map(Quoted::transfer));
    }

    /**
     * What is in an index always has an order: the winners of the day first, and a click on the title of the column turns it
     * around at once. Whoever has sorted by something else and clicks that away has the winners first again.
     */
    private void winnersOrLosers(TableColumn<ShareRow, ?> change) {
        change.setSortType(TableColumn.SortType.DESCENDING);
        getSortOrder().add(change);
        getSortOrder().addListener((ListChangeListener<TableColumn<ShareRow, ?>>) clicked -> {
            if (!getSortOrder().isEmpty()) return;
            boolean itself = false;
            while (clicked.next()) itself |= clicked.getRemoved().contains(change);
            change.setSortType(itself ? TableColumn.SortType.ASCENDING : TableColumn.SortType.DESCENDING);
            getSortOrder().add(change);
        });
    }

    /** The companies in one index. */
    static ShareTable members(DesktopContext context, Clock clock) {
        return new ShareTable(context, clock, "index-members", "Werte im Index", false);
    }

    /** The companies of all indexes. */
    static ShareTable companies(DesktopContext context, Clock clock) {
        return new ShareTable(context, clock, "market-companies", "Unternehmen", true);
    }

    private static Company company(Quoted row) {
        return ((ShareRow) row).company();
    }

    /** The line of business the program knows a company by, else that of the index it is in. */
    private static String sector(Quoted row) {
        String known = row.facts() == null ? "" : row.facts().sector().map(sector -> sector.label()).orElse("");
        return known.isEmpty() ? String.join(", ", company(row).sectors()) : known;
    }

    private TableRow<ShareRow> row(DesktopContext context) {
        TableRow<ShareRow> row = new TableRow<>();
        // A menu needs an entry to open at all; what it offers depends on the company.
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            ShareRow share = row.getItem();
            if (share == null) return;
            MenuItem chart = new MenuItem("Im neuen Chart zeigen");
            chart.setOnAction(chosen -> onOwnChart.accept(share));
            menu.getItems().setAll(List.of(chart));
        });
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem()).flatMap(share -> share.target(row)));
        }
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        return row;
    }

    TableColumns columns() {
        return columns;
    }

    /** The user wants another chart, for this company alone. */
    void onOwnChart(Consumer<ShareRow> listener) {
        onOwnChart = listener;
    }

    void show(List<ShareRow> next) {
        all = List.copyOf(next);
        arrange();
        columns.refresh();
    }

    /** All that are shown, whether they can be seen or have to be scrolled to. */
    List<ShareRow> all() {
        return all;
    }

    /** Puts them in their order; the running prices alone do not move them about under the mouse. */
    void arrange() {
        Comparator<Quoted> order = quotes.order();
        List<ShareRow> next = order == null ? all : all.stream().sorted(order).toList();
        if (next.equals(rows)) return;
        ShareRow selected = getSelectionModel().getSelectedItem();
        rows.setAll(next);
        int at = selected == null ? -1 : rows.indexOf(selected);
        if (at >= 0) getSelectionModel().clearAndSelect(at);
        else getSelectionModel().clearSelection();
    }

    /** Selects a company and brings it into view; false when it is not in the list. */
    boolean select(String isin) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isin().equalsIgnoreCase(isin)) continue;
            getSelectionModel().clearAndSelect(i);
            scrollTo(Math.max(0, i - 2));
            return true;
        }
        return false;
    }

    /** The companies that can be seen now. */
    List<ShareRow> visible() {
        return Visible.items(this);
    }

    private final class NameCell extends TableCell<ShareRow, ShareRow> {
        NameCell() {
            tips.on(this, () -> getItem() == null ? "" : about(getItem()));
        }

        @Override protected void updateItem(ShareRow share, boolean empty) {
            super.updateItem(share, empty);
            setText(empty || share == null ? null : share.name());
        }
    }

    /** What the name alone does not say. */
    static String about(ShareRow share) {
        List<IndexEntry> indexes = share.company().indexes();
        String sector = sector(share);
        return share.name() + "\n" + share.company().countryName() + (sector.isEmpty() ? "" : ", " + sector)
                + "\nIn " + String.join(", ", indexes.stream().map(IndexEntry::name).limit(6).toList()) + (indexes.size() > 6 ? " und " + (indexes.size() - 6) + " weiteren Indizes" : "")
                + "\nISIN " + share.isin();
    }
}
