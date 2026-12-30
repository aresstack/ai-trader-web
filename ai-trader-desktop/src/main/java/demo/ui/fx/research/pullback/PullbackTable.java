package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The fallen stocks, one row each: what it is, how far it fell and whether it still falls, why, whether it fell alone,
 * what usually came next and what to make of it. New figures change the rows where they are; selection and place stay.
 */
final class PullbackTable {
    private static final PseudoClass UNSEEN = PseudoClass.getPseudoClass("unseen"), DISMISSED = PseudoClass.getPseudoClass("dismissed"), QUIET = PseudoClass.getPseudoClass("quiet");
    private static final double ROW = 40, REASON = 230, COURSE = 84;
    /** The horizon of the column; the detail shows the others too. */
    static final int AFTER = 20;

    /** What the user can do with a row. */
    interface Acts {
        void open(Pullback row);

        void dismiss(Pullback row);

        ContextMenu menu(Pullback row);
    }

    private final TableView<Pullback> table = new TableView<>();
    private final TableColumns columns;
    private final ReasonWords words;
    private final Acts acts;

    PullbackTable(ReasonWords words, Acts acts) {
        this.words = words;
        this.acts = acts;
        table.setId("pullback-table");
        table.getStyleClass().add("pullback-table");
        table.setFixedCellSize(ROW);
        TableColumn<Pullback, Pullback> name = column("Name", Comparator.comparing((Pullback row) -> row.stock().name(), Collator.getInstance(Locale.GERMAN)), NameCell::new);
        TableColumn<Pullback, Pullback> price = column("Kurs", Comparator.comparingDouble(row -> row.drop().price()), PriceCell::new);
        // The largest fall first with the first click.
        TableColumn<Pullback, Pullback> drop = column("Rückgang", Comparator.comparingDouble(row -> row.drop().percent()), DropCell::new);
        TableColumn<Pullback, Pullback> course = column("Verlauf", null, CourseCell::new);
        TableColumn<Pullback, Pullback> reason = column("Grund", Comparator.comparing((Pullback row) -> !ReasonWords.told(row)).thenComparing(words::brief), ReasonCell::new);
        TableColumn<Pullback, Pullback> alone = column("Allein?", Comparator.comparing((Pullback row) -> row.company().isEmpty()).thenComparing(Pullback::company), AloneCell::new);
        TableColumn<Pullback, Pullback> after = column("Nach " + AFTER + " Tagen", Comparator.comparingDouble((Pullback row) -> -higher(row)), AfterCell::new);
        TableColumn<Pullback, Pullback> verdict = column("Einschätzung",
                Comparator.comparingInt((Pullback row) -> row.verdict() == null ? Integer.MAX_VALUE : row.verdict().stance().ordinal()), VerdictCell::new);
        course.setPrefWidth(COURSE);
        columns = TableColumns.of(table, "pullbacks").always(name, drop, price).fills(reason, REASON).optional(verdict, after, course, alone).numbers(price, drop, after)
                .explain(drop, "Wie weit der Kurs über den gewählten Zeitraum gefallen ist, und ob er noch fällt")
                .explain(course, "Der Kurs der letzten Wochen. Die gestrichelte Linie ist der Kurs vor dem Rückgang.")
                .explain(reason, "Aus Terminen und Meldungen, die zeitlich zum Rückgang passen. Ohne Beleg steht hier keine Vermutung.")
                .explain(alone, "Ob nur diese Aktie gefallen ist oder auch ihre Branche und der ganze Markt")
                .explain(after, "Wie oft der Kurs nach ähnlichen Rückgängen " + AFTER + " Handelstage später höher stand, daneben der übliche Wert derselben Aktien")
                .explain(verdict, "Aus den Zahlen errechnet, keine Empfehlung").install();
        table.setRowFactory(view -> new Row());
        table.setOnKeyPressed(event -> {
            Pullback row = table.getSelectionModel().getSelectedItem();
            if (row == null) return;
            if (event.getCode() == KeyCode.ENTER) acts.open(row);
            else if (event.getCode() == KeyCode.DELETE) acts.dismiss(row);
            else return;
            event.consume();
        });
        InstrumentDrag.source(table, () -> Optional.ofNullable(table.getSelectionModel().getSelectedItem())
                .map(row -> InstrumentTransfer.of(row.stock().instrument(), row.stock().listing())));
    }

    private TableColumn<Pullback, Pullback> column(String title, Comparator<Pullback> order, java.util.function.Supplier<TableCell<Pullback, Pullback>> cell) {
        TableColumn<Pullback, Pullback> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        column.setCellFactory(ignored -> cell.get());
        column.setSortable(order != null);
        if (order != null) column.setComparator(order);
        table.getColumns().add(column);
        return column;
    }

    TableView<Pullback> view() {
        return table;
    }

    TableColumns columns() {
        return columns;
    }

    /**
     * The present state of the falls. The selection is the caller's business.
     *
     * @param hold whether the rows keep their order, because the user points at them
     */
    void show(List<Pullback> next, boolean hold) {
        ObservableList<Pullback> present = table.getItems();
        List<Pullback> rows = hold ? PullbackRows.held(present, next) : table.getComparator() == null ? next : next.stream().sorted(table.getComparator()).toList();
        if (sameStocks(present, rows)) {
            for (int i = 0; i < rows.size(); i++) if (!rows.get(i).equals(present.get(i))) present.set(i, rows.get(i));
        } else {
            present.setAll(rows);
        }
        columns.refresh();
    }

    private static boolean sameStocks(List<Pullback> one, List<Pullback> other) {
        if (one.size() != other.size()) return false;
        for (int i = 0; i < one.size(); i++) if (!one.get(i).isin().equals(other.get(i).isin())) return false;
        return true;
    }

    /** The rows on screen from top to bottom. */
    List<Pullback> visible() {
        if (!(table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) || flow.getFirstVisibleCell() == null || flow.getLastVisibleCell() == null) return List.of();
        int from = Math.max(0, flow.getFirstVisibleCell().getIndex()), to = Math.min(table.getItems().size(), flow.getLastVisibleCell().getIndex() + 1);
        return from >= to ? List.of() : List.copyOf(table.getItems().subList(from, to));
    }

    /** Other words for the same rows, e.g. a headline that is known in German now. */
    void reword() {
        table.refresh();
    }

    private static double higher(Pullback row) {
        return outcome(row).map(SimilarCases.Outcome::higher).orElse(-1.0);
    }

    static Optional<SimilarCases.Outcome> outcome(Pullback row) {
        return row.cases() == null ? Optional.empty() : row.cases().after(AFTER).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH);
    }

    // ---- cells

    /** A cell that draws its row with a node of its own. */
    private static class NodeCell<N extends Node> extends TableCell<Pullback, Pullback> {
        final N node;
        private final BiConsumer<N, Pullback> fill;

        NodeCell(N node, BiConsumer<N, Pullback> fill) {
            this.node = node;
            this.fill = fill;
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                setTooltip(null);
                return;
            }
            fill.accept(node, row);
            setGraphic(node);
        }

        final void tip(String text) {
            setTooltip(text.isBlank() ? null : PullbackUi.tip(text));
        }

        /** The node takes the whole cell, so that right-aligned figures stand at its edge and texts are cut there. */
        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() != node) return;
            double left = snappedLeftInset(), top = snappedTopInset();
            node.resizeRelocate(left, top, Math.max(0, getWidth() - left - snappedRightInset()), Math.max(0, getHeight() - top - snappedBottomInset()));
        }
    }

    private final class NameCell extends NodeCell<TwoLines> {
        NameCell() {
            super(new TwoLines(false), (lines, row) -> {
                lines.show(row.stock().name(), row.stock().sector());
                boolean watched = row.mark() != null && row.mark().kind() == PullbackMark.Kind.WATCHED;
                lines.first.setGraphic(watched ? Icons.of(Icons.EYE, 11) : null);
                lines.first.setContentDisplay(ContentDisplay.RIGHT);
            });
            node.first.getStyleClass().add("stock-name");
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) return;
            String does = CompanyDirectory.bundled().of(row.isin()).map(CompanyDirectory.Entry::portrait).orElse("");
            String mark = row.mark() == null ? "" : capital(row.mark().kind().label()) + " am " + PullbackText.date(row.mark().markedDay());
            tip(String.join("\n", java.util.stream.Stream.of(does, mark).filter(text -> !text.isBlank()).toList()));
        }
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static final class PriceCell extends NodeCell<Label> {
        PriceCell() {
            super(new Label(), (label, row) -> label.setText(PullbackText.price(row.drop().price(), row.stock().currency())));
            node.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (!empty && row != null) tip(when(row.drop()));
        }
    }

    /** "Kurs von 15:42 Uhr" or "Schlusskurs vom Di 29.12.". */
    static String when(PullbackDrop drop) {
        return drop.running() ? "Kurs von " + PullbackText.clock(drop.priceAt()) : "Schlusskurs vom " + PullbackText.day(drop.until());
    }

    private static final class DropCell extends NodeCell<TwoLines> {
        DropCell() {
            super(new TwoLines(true), (lines, row) -> {
                lines.show(PullbackText.percent(row.drop().percent()), row.noLoss() || row.turn() == null ? "" : row.turn().label());
                PullbackUi.colour(lines.first, row.drop().percent());
            });
            node.first.getStyleClass().add("move");
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (!empty && row != null) tip(PullbackText.way(row.drop(), row.stock().currency()).replaceFirst("^von", "Von") + ", seit " + PullbackText.day(row.drop().since()));
        }
    }

    private static final class CourseCell extends NodeCell<Sparkline> {
        CourseCell() {
            super(new Sparkline(), (line, row) -> line.show(row.line(), row.drop().before()));
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            // A little air above and below, or the lines of the rows run into each other.
            if (getGraphic() == node) node.resizeRelocate(node.getLayoutX(), node.getLayoutY() + 5, node.getWidth(), Math.max(0, node.getHeight() - 10));
        }

        @Override protected double computePrefWidth(double height) {
            return COURSE;
        }
    }

    private final class ReasonCell extends NodeCell<Label> {
        ReasonCell() {
            super(new Label(), (label, row) -> label.setText(words.brief(row)));
            node.setWrapText(true);
            node.getStyleClass().add("reason");
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) return;
            node.pseudoClassStateChanged(QUIET, !ReasonWords.told(row));
            tip(ReasonWords.told(row) ? words.evidence(row) : "");
            words.wish(ReasonWords.shown(row));
        }

        /** The text wraps, so its whole length is no width to ask for. */
        @Override protected double computePrefWidth(double height) {
            return REASON;
        }
    }

    private static final class AloneCell extends NodeCell<Label> {
        AloneCell() {
            super(new Label(), (label, row) -> label.setText(row.company()));
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) return;
            tip(row.noLoss() ? PullbackText.adjustment(row.adjustment()) : row.parts() == null ? "" : PullbackText.percent(row.parts().total()) + " sind " + PullbackText.parts(row.parts()));
        }
    }

    private static final class AfterCell extends NodeCell<TwoLines> {
        AfterCell() {
            super(new TwoLines(true), (lines, row) -> {
                Optional<SimilarCases.Outcome> outcome = row.noLoss() ? Optional.empty() : outcome(row);
                boolean few = outcome.isEmpty() && !row.noLoss() && row.cases() != null;
                lines.show(outcome.map(found -> PullbackText.share(found.higher()) + " höher").orElse(few ? "zu wenige Fälle" : ""),
                        outcome.map(found -> "sonst " + PullbackText.share(found.usualHigher())).orElse(""));
                lines.first.pseudoClassStateChanged(QUIET, few);
            });
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null || row.cases() == null) return;
            tip(outcome(row).map(found -> found.count() + " ähnliche Fälle: " + PullbackText.outcome(found) + ".\n").orElse(row.cases().count() + " ähnliche Fälle.\n") + row.cases().basis());
        }
    }

    private static final class VerdictCell extends NodeCell<TwoLines> {
        VerdictCell() {
            super(new TwoLines(false), (lines, row) -> lines.show(row.verdict() == null ? "" : row.verdict().stance().label(), row.verdict() == null ? "" : row.verdict().reason()));
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (!empty && row != null && row.verdict() != null) tip(capital(row.verdict().text()));
        }

        /** The reason below may be cut, it stands in the detail; the assessment itself may not. */
        @Override protected double computePrefWidth(double height) {
            return Math.ceil(node.first.prefWidth(-1)) + snappedLeftInset() + snappedRightInset() + 2;
        }
    }

    private final class Row extends TableRow<Pullback> {
        private ContextMenu menu;

        Row() {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && getItem() != null) acts.open(getItem());
            });
            setOnContextMenuRequested(event -> {
                if (getItem() == null) return;
                if (menu != null) menu.hide();
                menu = acts.menu(getItem());
                menu.show(this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            boolean filled = !empty && row != null;
            pseudoClassStateChanged(UNSEEN, filled && row.mark() == null);
            pseudoClassStateChanged(DISMISSED, filled && row.dismissed());
        }
    }

    /** Calls with the rows on screen once the user has scrolled or other rows came. */
    void onVisible(Consumer<List<Pullback>> listener) {
        javafx.animation.PauseTransition soon = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
        soon.setOnFinished(event -> listener.accept(visible()));
        table.getItems().addListener((javafx.collections.ListChangeListener<Pullback>) change -> soon.playFromStart());
        table.heightProperty().addListener(observable -> soon.playFromStart());
        table.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, event -> soon.playFromStart());
        table.getSelectionModel().selectedIndexProperty().addListener(observable -> soon.playFromStart());
    }
}
