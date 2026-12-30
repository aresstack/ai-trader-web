package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.indexes.IndexBoard.Item;
import com.aresstack.aitrader.application.indexes.IndexBoard.Shelf;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.WindowEvent;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The indexes below headings, the best known of each at once and the others with one click. A click on the title of a column
 * makes one list of them in that order, a third one brings the headings back.
 */
final class IndexTable extends TableView<Line> {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final PseudoClass HEADING = PseudoClass.getPseudoClass("heading"), MORE = PseudoClass.getPseudoClass("more");

    private final Clock clock;
    private final ObservableList<Line> lines = FXCollections.observableArrayList();
    private final Map<String, IndexRow> rows = new HashMap<>();
    private final QuoteColumns<Line> quotes;
    private final TableColumns columns;
    /** The headings whose indexes are all shown. */
    private final Set<String> open = new LinkedHashSet<>();
    /** The trading day of the prices below a heading, in words, as long as it is not today. */
    private final Map<String, StringProperty> days = new HashMap<>();
    private List<Shelf> board = List.of();
    private boolean whole;
    private Consumer<IndexRow> onShown = index -> { }, onMarked = index -> { }, onOwnChart = index -> { };
    private Runnable onFolded = () -> { };
    private boolean updating;
    /** The index that is selected, also while a heading is. */
    private String selected;

    IndexTable(DesktopContext context, Clock clock) {
        this.clock = clock;
        setId("index-catalog");
        getStyleClass().add("index-table");
        setAccessibleText("Indizes");
        fixedCellSizeProperty().bind(ThemeManager.get().row(25, 22));
        setItems(lines);

        quotes = new QuoteColumns<>(this, IndexTable::security, clock);
        TableColumn<Line, Line> name = new TableColumn<>("Index");
        name.setId("index-name");
        name.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        name.setCellFactory(cells -> new NameCell());
        quotes.byName(name);
        TableColumn<Line, ?> price = quotes.price("index-price", true), change = quotes.change("index-change"), course = quotes.line("index-line"),
                week = quotes.percent("index-week", "1 Woche", Stored::week, true), month = quotes.percent("index-month", "1 Monat", Stored::month, true),
                year = quotes.percent("index-year", "1 Jahr", Stored::year, true), high = quotes.percent("index-high", "Zum Hoch", Stored::belowHigh, false),
                country = quotes.text("index-country", "Land", row -> entry(row).geography(), row -> entry(row).geography()),
                sector = quotes.text("index-sector", "Branche", row -> String.join(", ", entry(row).sectors()), row -> String.join(", ", entry(row).sectors())),
                members = quotes.text("index-count", "Werte", row -> count(entry(row)), row -> size(entry(row))),
                time = quotes.time("index-time");
        getColumns().setAll(List.of(name, price, change, course, week, month, year, high, country, sector, members, time));
        columns = TableColumns.of(this, "index-list").always(name, price, change).fills(name, 190)
                .optional(course, month, year, week, high, time, country, members, sector)
                .numbers(price, change, week, month, year, high, members, time)
                .offAtFirst(time, country, sector, members)
                .explain(price, "Der Stand des Index in Punkten.")
                .explain(change, "Veränderung am letzten Handelstag. Steht neben der Überschrift ein Tag, ist er gemeint, weil es heute noch keine Kurse gibt.")
                .explain(course, "Schlussstände der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(high, "So weit steht der Index unter dem höchsten Stand der letzten zwölf Monate.")
                .explain(members, "So viele Werte des Index nennt comdirect.")
                .explain(time, "Von wann der Kurs ist.")
                .install();
        setSortPolicy(table -> {
            arrange();
            return true;
        });

        setRowFactory(table -> row(context));
        getSelectionModel().selectedIndexProperty().addListener((observable, before, now) -> walked(before.intValue(), now.intValue()));
        setOnKeyPressed(event -> {
            if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) && getSelectionModel().getSelectedItem() instanceof Line.More more) {
                fold(more, true);
                event.consume();
            }
        });
        InstrumentDrag.source(this, () -> Optional.ofNullable(transfer(getSelectionModel().getSelectedItem())));
    }

    static InstrumentTransfer transfer(Line line) {
        Quoted index = security(line);
        return index == null ? null : index.transfer();
    }

    private static Quoted security(Line line) {
        return line instanceof Line.Entry entry ? entry.index() : null;
    }

    private static IndexEntry entry(Quoted row) {
        return ((IndexRow) row).entry();
    }

    private static int size(IndexEntry entry) {
        return entry.members().map(list -> list.members().size()).orElse(0);
    }

    private static String count(IndexEntry entry) {
        return size(entry) == 0 ? "" : String.format(Locale.GERMANY, "%,d", size(entry));
    }

    private TableRow<Line> row(DesktopContext context) {
        TableRow<Line> row = new TableRow<>() {
            @Override protected void updateItem(Line line, boolean empty) {
                super.updateItem(line, empty);
                pseudoClassStateChanged(HEADING, !empty && line instanceof Line.Heading);
                pseudoClassStateChanged(MORE, !empty && line instanceof Line.More);
            }
        };
        // A heading is no index: a click does not select it, and one on "9 weitere" unfolds them.
        row.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!row.isEmpty() && !(row.getItem() instanceof Line.Entry)) event.consume();
        });
        row.setOnMouseClicked(event -> {
            if (!row.isEmpty() && row.getItem() instanceof Line.More more && event.getButton() == MouseButton.PRIMARY) fold(more, false);
        });
        // A menu needs an entry to open at all; what it offers depends on the index.
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            if (!(row.getItem() instanceof Line.Entry entry)) return;
            MenuItem chart = new MenuItem("Im neuen Chart zeigen");
            chart.setOnAction(chosen -> onOwnChart.accept(entry.index()));
            menu.getItems().setAll(List.of(chart));
        });
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(security(row.getItem())).flatMap(index -> index.target(row)));
        }
        row.contextMenuProperty().bind(Bindings.createObjectBinding(() -> row.getItem() instanceof Line.Entry ? menu : null, row.itemProperty()));
        return row;
    }

    TableColumns columns() {
        return columns;
    }

    /** The index that is selected now, whether by the user or by a new list. */
    void onShown(Consumer<IndexRow> listener) {
        onShown = listener;
    }

    /** The user has marked an index. */
    void onMarked(Consumer<IndexRow> listener) {
        onMarked = listener;
    }

    /** The user wants another chart, for this index alone. */
    void onOwnChart(Consumer<IndexRow> listener) {
        onOwnChart = listener;
    }

    /** The user has unfolded or folded what is below a heading. */
    void onFolded(Runnable listener) {
        onFolded = listener;
    }

    // ── What is in the list ─────────────────────────────────────

    /**
     * Shows these indexes; the selected one stays selected as long as it is among them, else the first one is.
     *
     * @param whole  whether nothing is left out, e.g. because somebody looks for a word
     * @param prices their stored days; null while nobody has read any
     */
    void show(List<Shelf> next, boolean whole, MarketFacts prices) {
        for (Shelf shelf : next) {
            for (Item item : shelf.items()) {
                IndexRow row = rows.computeIfAbsent(item.isin(), isin -> new IndexRow(item.entry()));
                row.entry(item.entry());
                if (prices != null) prices.find(item.isin()).ifPresent(row::stored);
            }
        }
        board = next;
        this.whole = whole;
        arrange();
        arrived();
        columns.refresh();
    }

    /** Puts the lines in their order; the running prices alone do not move them about under the mouse. */
    void arrange() {
        List<Line> next = lines();
        updating = true;
        try {
            if (!next.equals(lines)) lines.setAll(next);
            if (selected != null && at(selected) >= 0) mark(selected, false);
        } finally {
            updating = false;
        }
        if (selected == null || at(selected) < 0) next.stream().filter(Line.Entry.class::isInstance).map(Line.Entry.class::cast).findFirst()
                .ifPresentOrElse(first -> select(first.index().isin()), () -> getSelectionModel().clearSelection());
    }

    private List<Line> lines() {
        Comparator<Quoted> order = quotes.order();
        List<Line> next = new ArrayList<>();
        if (order != null) {
            board.stream().flatMap(shelf -> shelf.items().stream()).map(item -> rows.get(item.isin())).sorted(order).forEach(row -> next.add(new Line.Entry(row, row.name())));
            return next;
        }
        for (Shelf shelf : board) {
            boolean all = whole || open.contains(shelf.name());
            next.add(new Line.Heading(shelf.name()));
            shelf.main().forEach(item -> next.add(new Line.Entry(rows.get(item.isin()), item.name())));
            if (all) shelf.rest().forEach(item -> next.add(new Line.Entry(rows.get(item.isin()), item.name())));
            if (!whole && !shelf.rest().isEmpty()) next.add(new Line.More(shelf.name(), shelf.rest().size(), all));
        }
        return next;
    }

    /** Whether the user has put the indexes in an order of their own, without headings. */
    boolean sorted() {
        return !getSortOrder().isEmpty();
    }

    /** The headings below which everything is shown. */
    Set<String> open() {
        return Set.copyOf(open);
    }

    void open(Set<String> headings) {
        open.clear();
        open.addAll(headings);
        arrange();
    }

    private void fold(Line.More more, boolean keys) {
        if (!open.remove(more.heading())) open.add(more.heading());
        arrange();
        if (keys) {
            // Whoever does it with the keyboard goes on from there.
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i) instanceof Line.More now && now.heading().equals(more.heading())) getSelectionModel().clearAndSelect(i);
            }
        }
        onFolded.run();
    }

    // ── What is selected ────────────────────────────────────────

    /** The headings are stepped over. */
    private void walked(int before, int now) {
        if (updating || now < 0 || now >= lines.size()) return;
        switch (lines.get(now)) {
            case Line.Entry entry -> {
                boolean other = !entry.index().isin().equals(selected);
                selected = entry.index().isin();
                if (other) onShown.accept(entry.index());
                onMarked.accept(entry.index());
            }
            case Line.Heading heading -> {
                int next = now < before && now > 0 ? now - 1 : now + 1;
                javafx.application.Platform.runLater(() -> {
                    if (getSelectionModel().getSelectedIndex() == now && next < lines.size()) getSelectionModel().clearAndSelect(next);
                });
            }
            case Line.More more -> { }
        }
    }

    private int at(String isin) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i) instanceof Line.Entry entry && entry.index().isin().equalsIgnoreCase(isin)) return i;
        return -1;
    }

    private void mark(String isin, boolean intoView) {
        int row = at(isin);
        if (getSelectionModel().getSelectedIndex() != row || getSelectionModel().getSelectedItem() != lines.get(row)) getSelectionModel().clearAndSelect(row);
        if (intoView) scrollTo(Math.max(0, row - 2));
    }

    /** Selects an index, unfolding what it is in; false when the list has no such index. */
    boolean select(String isin) {
        if (at(isin) < 0) {
            Shelf home = board.stream().filter(shelf -> shelf.items().stream().anyMatch(item -> item.isin().equalsIgnoreCase(isin))).findFirst().orElse(null);
            if (home == null) return false;
            open.add(home.name());
            arrange();
            onFolded.run();
        }
        boolean other = !isin.equalsIgnoreCase(selected);
        updating = true;
        try {
            mark(isin, other);
        } finally {
            updating = false;
        }
        selected = isin;
        if (other) selected().ifPresent(onShown);
        return true;
    }

    /** The selected index; it stays that while the user steps over "9 weitere". */
    Optional<IndexRow> selected() {
        return Optional.ofNullable(selected).map(rows::get).filter(row -> at(row.isin()) >= 0);
    }

    // ── Prices ──────────────────────────────────────────────────

    /** The indexes that can be seen now. */
    List<IndexRow> visible() {
        return Visible.items(this).stream().filter(Line.Entry.class::isInstance).map(line -> ((Line.Entry) line).index()).toList();
    }

    /** Newer prices are in the rows: the headings say of which day they are unless it is today. */
    void arrived() {
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        for (Shelf shelf : board) {
            LocalDate newest = shelf.items().stream().map(item -> rows.get(item.isin()).price().get()).map(DayPrice::day).filter(Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
            day(shelf.name()).set(newest == null || !newest.isBefore(today) ? "" : TodayText.ago(newest, today));
        }
    }

    private StringProperty day(String heading) {
        return days.computeIfAbsent(heading, name -> new SimpleStringProperty(""));
    }

    // ── The first column ────────────────────────────────────────

    /** The name of an index, or a heading over the whole width of the list. */
    private final class NameCell extends TableCell<Line, Line> {
        private final Across across = new Across(this);
        private final Tooltip tip = new Tooltip();

        NameCell() {
            getStyleClass().add("index-title");
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            // A cell cuts off what is wider than itself; a heading is meant to be.
            skinProperty().addListener((observable, before, skin) -> setClip(null));
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            across.day.textProperty().unbind();
            boolean heading = !empty && line instanceof Line.Heading;
            setGraphic(heading ? across : null);
            setTooltip(null);
            if (empty || line == null) {
                setText(null);
                return;
            }
            switch (line) {
                case Line.Heading title -> {
                    setText(null);
                    across.title.setText(title.name());
                    across.day.textProperty().bind(day(title.name()));
                }
                case Line.Entry entry -> {
                    setText(entry.name());
                    tip.setText(about(entry.index()));
                    setTooltip(tip);
                }
                case Line.More more -> setText(more.open() ? "Weniger" : more.count() + " weitere");
            }
        }
    }

    /** What the name alone does not say. */
    static String about(IndexRow index) {
        String meaning = IndexGuide.bundled().meaning(index.isin()), listed = index.entry().index().name();
        return index.name() + (meaning.isEmpty() ? "" : "\n" + meaning) + "\n" + (listed.equals(index.name()) ? "" : "Bei comdirect: " + listed + "\n") + "ISIN " + index.isin();
    }

    private static final class Across extends Region {
        private final TableCell<Line, Line> cell;
        private final Label title = new Label(), day = new Label();

        Across(TableCell<Line, Line> cell) {
            this.cell = cell;
            title.getStyleClass().add("index-heading");
            day.getStyleClass().add("caption");
            getChildren().addAll(title, day);
        }

        @Override protected double computePrefHeight(double width) {
            return title.prefHeight(-1);
        }

        @Override protected void layoutChildren() {
            double from = cell.getLayoutX() + getLayoutX(), room = cell.getTableRow() == null ? getWidth() : cell.getTableRow().getWidth() - from - 8;
            double wide = Math.ceil(title.prefWidth(-1)), said = Math.ceil(day.prefWidth(-1)), height = getHeight();
            title.resizeRelocate(0, 0, Math.min(wide, room), height);
            boolean fits = !day.getText().isEmpty() && wide + 12 + said <= room;
            day.setVisible(fits);
            day.resizeRelocate(room - said, 0, said, height);
        }
    }
}
