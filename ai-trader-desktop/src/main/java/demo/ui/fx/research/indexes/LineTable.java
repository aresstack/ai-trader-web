package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.CellTip;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.WindowEvent;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What the lists of the market overview have in common that stand below headings: a heading is no row and is stepped over,
 * "9 weitere" brings what it does not show at first, and the selected row stays the selected one wherever it moves to.
 */
abstract class LineTable extends TableView<Line> {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final PseudoClass HEADING = PseudoClass.getPseudoClass("heading"), MORE = PseudoClass.getPseudoClass("more");

    final CellTip tips = new CellTip();
    final QuoteColumns<Line> quotes;
    private final Clock clock;
    private final ObservableList<Line> lines = FXCollections.observableArrayList();
    /** The headings, and in a list of lines of business also those, below which everything is shown. */
    private final Set<String> open = new LinkedHashSet<>();
    /** The trading day of the prices below a heading, in words, as long as it is not today. */
    private final Map<String, StringProperty> days = new HashMap<>();
    private Consumer<Quoted> onShown = row -> { }, onMarked = row -> { }, onOwnChart = row -> { };
    private Runnable onFolded = () -> { };
    private boolean updating;
    /** The row that is selected, also while the user steps over "9 weitere". */
    private String selected;

    /**
     * @param normal the height of a row
     * @param least  what its content needs
     */
    LineTable(DesktopContext context, Clock clock, String id, String title, double normal, double least) {
        this.clock = clock;
        setId(id);
        getStyleClass().add("index-table");
        setAccessibleText(title);
        fixedCellSizeProperty().bind(ThemeManager.get().row(normal, least));
        setItems(lines);
        quotes = new QuoteColumns<>(this, Line::row, clock);
        setRowFactory(table -> row(context));
        getSelectionModel().selectedIndexProperty().addListener((observable, before, now) -> walked(before.intValue(), now.intValue()));
        setOnKeyPressed(event -> {
            if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) && getSelectionModel().getSelectedItem() instanceof Line.More more) {
                unfold(more, true);
                event.consume();
            }
        });
        InstrumentDrag.source(this, () -> Optional.ofNullable(transfer(getSelectionModel().getSelectedItem())));
    }

    /** Called when a list has everything it needs: from then on a click on a title puts it in order. */
    final void sorts() {
        setSortPolicy(table -> {
            arrange();
            return true;
        });
    }

    static InstrumentTransfer transfer(Line line) {
        Quoted row = line == null ? null : line.row();
        return row == null ? null : row.transfer();
    }

    // ── What a list has of its own ──────────────────────────────

    /** Everything that is shown now, in its order. */
    abstract List<Line> lines();

    /** The rows below a heading whose prices say of which day they are. */
    abstract Map<String, ? extends Collection<? extends Quoted>> dated();

    /** Unfolds what a row is hidden in; false when the list does not have it. */
    abstract boolean bringIn(String isin);

    abstract TableColumns columns();

    // ── Rows ────────────────────────────────────────────────────

    private TableRow<Line> row(DesktopContext context) {
        TableRow<Line> row = new TableRow<>() {
            @Override protected void updateItem(Line line, boolean empty) {
                super.updateItem(line, empty);
                pseudoClassStateChanged(HEADING, !empty && line instanceof Line.Heading);
                pseudoClassStateChanged(MORE, !empty && line instanceof Line.More);
            }
        };
        // A heading is no row: a click does not select it, and one on "9 weitere" unfolds them.
        row.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!row.isEmpty() && row.getItem().row() == null) event.consume();
        });
        row.setOnMouseClicked(event -> {
            if (!row.isEmpty() && row.getItem() instanceof Line.More more && event.getButton() == MouseButton.PRIMARY) unfold(more, false);
        });
        // A menu needs an entry to open at all; what it offers depends on the row.
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> {
            Quoted quoted = row.getItem() == null ? null : row.getItem().row();
            if (quoted == null) return;
            MenuItem chart = new MenuItem("Im neuen Chart zeigen");
            chart.setOnAction(chosen -> onOwnChart.accept(quoted));
            menu.getItems().setAll(List.of(chart));
        });
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem()).map(Line::row).flatMap(quoted -> quoted.target(row)));
        }
        // A computed line is no security: there is nothing the program could do with it.
        row.contextMenuProperty().bind(Bindings.createObjectBinding(() -> transfer(row.getItem()) == null ? null : menu, row.itemProperty()));
        return row;
    }

    /** The row that is selected now, whether by the user or by a new list. */
    void onShown(Consumer<Quoted> listener) {
        onShown = listener;
    }

    /** The user has marked a row. */
    void onMarked(Consumer<Quoted> listener) {
        onMarked = listener;
    }

    /** The user wants another chart, for this row alone. */
    void onOwnChart(Consumer<Quoted> listener) {
        onOwnChart = listener;
    }

    /** The user has unfolded or folded something. */
    void onFolded(Runnable listener) {
        onFolded = listener;
    }

    // ── What is in the list ─────────────────────────────────────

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
        if (selected == null || at(selected) < 0) next.stream().map(Line::row).filter(Objects::nonNull).findFirst()
                .ifPresentOrElse(first -> select(first.isin()), () -> getSelectionModel().clearSelection());
    }

    /** How far back the small lines go from now on. */
    void span(LineSpan span) {
        quotes.span(span);
        if (sorted()) arrange();
    }

    /** Whether the user has put the rows in an order of their own. */
    boolean sorted() {
        return !getSortOrder().isEmpty();
    }

    /** Below which names everything is shown. */
    Set<String> open() {
        return Set.copyOf(open);
    }

    void open(Set<String> names) {
        open.clear();
        open.addAll(names);
        arrange();
    }

    boolean isOpen(String name) {
        return open.contains(name);
    }

    /** Unfolds or folds what stands below a name. */
    void fold(String name) {
        if (!open.remove(name)) open.add(name);
        arrange();
        onFolded.run();
    }

    private void unfold(Line.More more, boolean keys) {
        fold(more.heading());
        if (!keys) return;
        // Whoever does it with the keyboard goes on from there.
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i) instanceof Line.More now && now.heading().equals(more.heading())) getSelectionModel().clearAndSelect(i);
        }
    }

    // ── What is selected ────────────────────────────────────────

    /** The headings are stepped over. */
    private void walked(int before, int now) {
        if (updating || now < 0 || now >= lines.size()) return;
        Line line = lines.get(now);
        Quoted row = line.row();
        if (row != null) {
            boolean other = !row.isin().equals(selected);
            selected = row.isin();
            if (other) onShown.accept(row);
            onMarked.accept(row);
        } else if (line instanceof Line.Heading) {
            int next = now < before && now > 0 ? now - 1 : now + 1;
            javafx.application.Platform.runLater(() -> {
                if (getSelectionModel().getSelectedIndex() == now && next < lines.size()) getSelectionModel().clearAndSelect(next);
            });
        }
    }

    /** Where a row stands now; negative when it is not shown. */
    final int at(String isin) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).row() != null && lines.get(i).row().isin().equalsIgnoreCase(isin)) return i;
        return -1;
    }

    private void mark(String isin, boolean intoView) {
        int row = at(isin);
        if (getSelectionModel().getSelectedIndex() != row || getSelectionModel().getSelectedItem() != lines.get(row)) getSelectionModel().clearAndSelect(row);
        if (intoView) scrollTo(Math.max(0, row - 2));
    }

    /** After another list has come: the selected row is in it, but perhaps further down. */
    void reveal() {
        int row = selected == null ? -1 : at(selected), fit = (int) (getHeight() / getFixedCellSize()) - 2;
        if (row >= 0) scrollTo(row < fit ? 0 : Math.max(0, row - 2));
    }

    /** Selects a row, unfolding what it is in; false when the list has no such row. */
    boolean select(String isin) {
        if (at(isin) < 0 && !bringIn(isin) || at(isin) < 0) return false;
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

    /** The selected row; it stays that while the user steps over "9 weitere". */
    Optional<Quoted> selected() {
        int at = selected == null ? -1 : at(selected);
        return at < 0 ? Optional.empty() : Optional.of(lines.get(at).row());
    }

    // ── Prices ──────────────────────────────────────────────────

    /** The rows that can be seen now. */
    List<Quoted> visible() {
        return Visible.items(this).stream().map(Line::row).filter(Objects::nonNull).toList();
    }

    /** Newer prices are in the rows: the headings say of which day they are unless it is today. */
    void arrived() {
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        dated().forEach((heading, rows) -> {
            LocalDate newest = rows.stream().map(row -> row.price().get()).map(DayPrice::day).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            day(heading).set(newest == null || !newest.isBefore(today) ? "" : TodayText.ago(newest, today));
        });
    }

    private StringProperty day(String heading) {
        return days.computeIfAbsent(heading, name -> new SimpleStringProperty(""));
    }

    // ── The first column ────────────────────────────────────────

    /** The column with the names; it belongs to every list and is told by each what a row says. */
    TableColumn<Line, Line> names(String id, String title) {
        TableColumn<Line, Line> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        quotes.byName(column);
        return column;
    }

    /** The name of a row, or a heading over the whole width of the list. */
    abstract class NameCell extends TableCell<Line, Line> {
        private final Across across = new Across(this);

        NameCell() {
            getStyleClass().add("index-title");
            tips.on(this, () -> getItem() == null ? "" : about(getItem()));
            // A cell cuts off what is wider than itself; a heading is meant to be.
            skinProperty().addListener((observable, before, skin) -> setClip(null));
        }

        /** What the name alone does not say; empty for nothing. */
        abstract String about(Line line);

        /** The name of a row in one line; null when {@link #drawn} shows it. */
        abstract String said(Line line);

        /** What shows a row in more than one line; null for none. */
        Node drawn(Line line) {
            return null;
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            across.day.textProperty().unbind();
            if (empty || line == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            switch (line) {
                case Line.Heading title -> {
                    setText(null);
                    setGraphic(across);
                    across.title.setText(title.name());
                    across.day.textProperty().bind(day(title.name()));
                }
                case Line.More more -> {
                    setText(more.open() ? "Weniger" : more.count() + " weitere");
                    setGraphic(null);
                }
                default -> {
                    setText(said(line));
                    setGraphic(drawn(line));
                }
            }
        }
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
