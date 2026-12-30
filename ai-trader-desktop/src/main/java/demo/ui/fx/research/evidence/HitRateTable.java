package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.Outcome;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * All measured signals, a line each, the best on top until the user sorts by a column. New figures change the lines where they
 * are; the selected signal stays selected, and while the mouse is over the table no line moves under it.
 */
final class HitRateTable {
    private static final PseudoClass QUIET = PseudoClass.getPseudoClass("quiet");
    private static final double ROW = 40, SMALL_ROW = 36;
    /** Most names fit in so much; a second line of the name would take the place of the kind and the day. */
    private static final double NAME = 275;

    private final TableView<HitRateLine> table = new TableView<>();
    private final TableColumns columns;
    private final TableColumn<HitRateLine, HitRateLine> warrant, shares;
    private Consumer<HitRateLine> picked = line -> { };
    private Function<HitRateLine, ContextMenu> menu = line -> null;
    /** What came while the mouse was over the table. */
    private List<HitRateLine> waiting;
    private String selected = "";
    private boolean filling;

    /** @param warrants whether there is a column about warrants */
    HitRateTable(boolean warrants) {
        table.setId("hit-rates-table");
        table.setAccessibleText("Signale");
        table.fixedCellSizeProperty().bind(ThemeManager.get().row(ROW, SMALL_ROW));
        TableColumn<HitRateLine, HitRateLine> name = column("Signal", false, HitRateLine::name,
                Comparator.comparing((HitRateLine line) -> line.signal().label(), Collator.getInstance(Locale.GERMAN)));
        TableColumn<HitRateLine, HitRateLine> verdict = column("Urteil", false, HitRateLine::verdict, Comparator.comparingInt(HitRateLine::place));
        // What is worth most stands on top after the first click.
        TableColumn<HitRateLine, HitRateLine> hits = column("Trefferquote", true, HitRateLine::hits, most(HitRateLine::rate));
        TableColumn<HitRateLine, HitRateLine> mean = column("Im Mittel", true, HitRateLine::mean, most(HitRateLine::move));
        warrant = column("Schein", true, HitRateLine::warrant, most(HitRateLine::warrantMove));
        TableColumn<HitRateLine, HitRateLine> cases = column("Fälle", true, HitRateLine::cases, most(line -> (double) line.row().cases()));
        shares = column("Gerade bei", true, HitRateLine::shares, most(line -> (double) line.showing()));
        if (!warrants) table.getColumns().remove(warrant);
        columns = TableColumns.of(table, "hit-rates").always(name, verdict, hits).fills(name, NAME).optional(shares, mean, warrant, cases)
                .numbers(hits, mean, warrant, cases, shares)
                .explain(verdict, "Ob sich der Kurs danach anders entwickelt hat als bei vergleichbaren Aktien ohne das Signal. Messbar heißt: in den älteren zwei "
                        + "Dritteln der Kurse gefunden und im neuesten Drittel bestätigt.")
                .explain(hits, "In wie vielen Fällen der Kurs nach der gewählten Haltedauer so stand, wie man es von dem Signal erwartet. Darunter: vergleichbare "
                        + "Aktien ohne das Signal, an denselben Tagen.")
                .explain(mean, "Wie weit sich der Kurs im Mittel bewegt hat, vom ersten Kurs am Tag nach dem Signal an und ohne Kosten. Darunter: vergleichbare Aktien ohne das Signal.")
                .explain(warrant, "Was mit einem Optionsschein statt der Aktie im Mittel herausgekommen wäre. Darunter: Scheine auf vergleichbare Aktien.\n" + EvidenceText.WARRANT)
                .explain(cases, "Wie oft das Signal in den gemessenen Kursen vorkam. Unter " + Outcome.FEWEST_CASES + " Fällen gibt es keine Trefferquote.")
                .install();
        measureAgain();
        table.setRowFactory(view -> new Row());
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, line) -> {
            if (filling || line == null) return;
            selected = line.id();
            picked.accept(line);
        });
        table.hoverProperty().addListener((observable, before, over) -> {
            if (over || waiting == null) return;
            List<HitRateLine> next = waiting;
            waiting = null;
            put(next);
        });
    }

    TableView<HitRateLine> view() {
        return table;
    }

    TableColumns columns() {
        return columns;
    }

    /** Told when the user turns to a signal. */
    void onPicked(Consumer<HitRateLine> listener) {
        picked = listener;
    }

    /** The menu a right click on a line opens; null for none. */
    void menu(Function<HitRateLine, ContextMenu> menu) {
        this.menu = menu;
    }

    /** So many trading days back a signal still counts as shown now. */
    void recent(String days) {
        columns.explain(shares, "Wie viele Aktien das Signal in " + days + " gezeigt haben und in der gewählten Lage sind.");
    }

    /**
     * @param byUser whether the user asked for something else, so that the lines may stand elsewhere at once; new figures of
     *               the same signals wait with that until the mouse has left the table
     */
    void show(List<HitRateLine> lines, boolean byUser) {
        waiting = null;
        List<HitRateLine> present = table.getItems();
        Map<String, HitRateLine> next = lines.stream().collect(Collectors.toMap(HitRateLine::id, Function.identity()));
        boolean same = present.size() == lines.size() && present.stream().allMatch(line -> next.containsKey(line.id()));
        if (!byUser && same && table.isHover()) {
            waiting = lines;
            replace(at -> next.get(present.get(at).id()));
        } else {
            put(lines);
        }
    }

    private void put(List<HitRateLine> lines) {
        List<HitRateLine> sorted = table.getComparator() == null ? lines : lines.stream().sorted(table.getComparator()).toList();
        ObservableList<HitRateLine> present = table.getItems();
        if (present.size() == sorted.size() && IntStream.range(0, sorted.size()).allMatch(at -> present.get(at).id().equals(sorted.get(at).id()))) {
            replace(sorted::get);
            return;
        }
        filling = true;
        try {
            present.setAll(sorted);
        } finally {
            filling = false;
        }
        mark();
    }

    /** The same signals in the same places with other figures. */
    private void replace(IntFunction<HitRateLine> next) {
        List<HitRateLine> present = table.getItems();
        filling = true;
        try {
            for (int at = 0; at < present.size(); at++) if (!present.get(at).equals(next.apply(at))) present.set(at, next.apply(at));
        } finally {
            filling = false;
        }
        mark();
    }

    /** Turns to a signal without telling anybody. */
    void select(String id) {
        selected = id == null ? "" : id;
        mark();
    }

    /** Brings the selected line into view. */
    void reveal() {
        int at = table.getSelectionModel().getSelectedIndex();
        if (at >= 0) Platform.runLater(() -> table.scrollTo(Math.max(0, at - 2)));
    }

    /** The line of the selected signal; empty when it is not in the list. */
    Optional<HitRateLine> selected() {
        return table.getItems().stream().filter(line -> line.id().equals(selected)).findFirst();
    }

    private void mark() {
        int at = -1;
        for (int i = 0; i < table.getItems().size(); i++) if (table.getItems().get(i).id().equals(selected)) at = i;
        if (table.getSelectionModel().getSelectedIndex() == at) return;
        filling = true;
        try {
            if (at < 0) table.getSelectionModel().clearSelection();
            else table.getSelectionModel().clearAndSelect(at);
        } finally {
            filling = false;
        }
    }

    /** The largest first, what is not known last. */
    private static Comparator<HitRateLine> most(Function<HitRateLine, Double> value) {
        return Comparator.comparing(value, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private TableColumn<HitRateLine, HitRateLine> column(String title, boolean figure, Function<HitRateLine, HitRateLine.Texts> texts, Comparator<HitRateLine> order) {
        TableColumn<HitRateLine, HitRateLine> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        column.setCellFactory(ignored -> new Cell(figure, texts));
        column.setComparator(order);
        table.getColumns().add(column);
        return column;
    }

    /** Rows of a fixed height are measured before they know which columns have left; without a second look the table could be scrolled sideways to what is gone. */
    private void measureAgain() {
        boolean[] soon = {false};
        table.getVisibleLeafColumns().addListener((InvalidationListener) shown -> {
            if (soon[0]) return;
            soon[0] = true;
            Platform.runLater(() -> {
                soon[0] = false;
                table.refresh();
            });
        });
    }

    private final class Row extends TableRow<HitRateLine> {
        private ContextMenu open;

        Row() {
            setOnContextMenuRequested(event -> {
                if (getItem() == null) return;
                if (open != null) open.hide();
                open = menu.apply(getItem());
                if (open != null && !open.getItems().isEmpty()) open.show(this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }
    }

    private static final class Cell extends TableCell<HitRateLine, HitRateLine> {
        private final TwoTexts node;
        private final Function<HitRateLine, HitRateLine.Texts> texts;

        Cell(boolean figure, Function<HitRateLine, HitRateLine.Texts> texts) {
            this.texts = texts;
            node = new TwoTexts(figure);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(HitRateLine line, boolean empty) {
            super.updateItem(line, empty);
            if (empty || line == null) {
                setGraphic(null);
                setTooltip(null);
                return;
            }
            HitRateLine.Texts told = texts.apply(line);
            node.show(told.above(), told.below());
            node.pseudoClassStateChanged(QUIET, told.quiet());
            setGraphic(node);
            setTooltip(told.tip().isEmpty() ? null : tooltip(told.tip()));
        }

        private Tooltip tooltip(String text) {
            Tooltip there = getTooltip();
            if (there == null) return MeasureState.tip(text);
            there.setText(Ui.unitsKept(text));
            return there;
        }

        /** The texts take the whole cell, so that figures stand at its right edge. */
        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() != node) return;
            double left = snappedLeftInset(), top = snappedTopInset();
            node.resizeRelocate(left, top, Math.max(0, getWidth() - left - snappedRightInset()), Math.max(0, getHeight() - top - snappedBottomInset()));
        }
    }
}
