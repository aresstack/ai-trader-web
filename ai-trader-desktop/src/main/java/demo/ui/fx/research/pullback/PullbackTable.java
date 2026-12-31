package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import javafx.animation.PauseTransition;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.value.ObservableValueBase;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumn.CellDataFeatures;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The fallen stocks, one row each: what it is, how far it fell and whether it still falls, why, whether it fell alone,
 * what usually came next and what to make of it. New figures change the rows where they are; selection and place stay.
 */
final class PullbackTable {
    private static final PseudoClass UNSEEN = PseudoClass.getPseudoClass("unseen"), DISMISSED = PseudoClass.getPseudoClass("dismissed"), QUIET = PseudoClass.getPseudoClass("quiet");
    private static final double ROW = 40, NAME = 240, REASON = 182, COURSE = 84;
    /** Names and moves as the style sheet writes them; the name of a fall nobody has looked at yet is bold. */
    static final Font READ = Font.font("Segoe UI", 12.5), BOLD = Font.font("Segoe UI", FontWeight.BOLD, 12.5);
    /** The horizon of the column; the detail shows the others too. */
    static final int AFTER = 20;

    /** What the user can do with a row. */
    interface Acts {
        void dismiss(Pullback row);

        ContextMenu menu(Pullback row);
    }

    /**
     * The line of one share. It stays the same for as long as the share is listed, and its cells follow what it says: a
     * table that is handed another object for a row builds all its rows anew, which takes long enough to be felt.
     */
    static final class Line extends ObservableValueBase<Pullback> {
        private Pullback now;

        private Line(Pullback now) {
            this.now = now;
        }

        @Override public Pullback getValue() {
            return now;
        }

        /** Returns whether that says anything new. */
        private boolean show(Pullback next) {
            if (next.equals(now)) return false;
            now = next;
            fireValueChangedEvent();
            return true;
        }

        private void reword() {
            fireValueChangedEvent();
        }
    }

    private final TableView<Line> table = new TableView<>();
    /** Runs out once the rows have said the same for a moment. */
    private final PauseTransition settled = new PauseTransition(Duration.millis(400));
    private final TableColumns columns;
    private final ReasonWords words;
    private final Acts acts;

    PullbackTable(ReasonWords words, Acts acts) {
        this.words = words;
        this.acts = acts;
        table.setId("pullback-table");
        table.getStyleClass().add("pullback-table");
        table.setFixedCellSize(ROW);
        TableColumn<Line, Pullback> name = column("Name", Comparator.comparing((Pullback row) -> row.stock().name(), Collator.getInstance(Locale.GERMAN)), NameCell::new);
        TableColumn<Line, Pullback> price = column("Kurs", Comparator.comparingDouble(row -> row.drop().price()), PriceCell::new);
        // The largest fall first with the first click.
        TableColumn<Line, Pullback> drop = column("Rückgang", Comparator.comparingDouble(row -> row.drop().percent()), DropCell::new);
        TableColumn<Line, Pullback> course = column("Verlauf", null, CourseCell::new);
        TableColumn<Line, Pullback> reason = column("Grund", Comparator.comparing((Pullback row) -> !ReasonWords.told(row)).thenComparing(words::brief), ReasonCell::new);
        TableColumn<Line, Pullback> alone = column("Allein?", Comparator.comparing((Pullback row) -> row.company().isEmpty()).thenComparing(Pullback::company), AloneCell::new);
        TableColumn<Line, Pullback> after = column("Nach " + AFTER + " Tagen", Comparator.comparingDouble((Pullback row) -> -higher(row)), AfterCell::new);
        TableColumn<Line, Pullback> verdict = column("Einschätzung",
                Comparator.comparingInt((Pullback row) -> row.verdict() == null ? Integer.MAX_VALUE : row.verdict().stance().ordinal()), VerdictCell::new);
        course.setPrefWidth(COURSE);
        columns = TableColumns.of(table, "pullbacks").always(name, drop, price).fills(name, NAME).fills(reason, REASON).optional(verdict, after, course, alone).numbers(price, drop, after)
                .explain(drop, "Wie weit der Kurs über den gewählten Zeitraum gefallen ist, und ob er noch fällt")
                .explain(course, "Der Kurs der letzten Wochen. Die gestrichelte Linie ist der Kurs vor dem Rückgang.")
                .explain(reason, "Aus Terminen und Meldungen, die zeitlich zum Rückgang passen. Ohne Beleg steht hier keine Vermutung.")
                .explain(alone, "Ob nur diese Aktie gefallen ist oder auch ihre Branche und der ganze Markt")
                .explain(after, "Wie oft der Kurs nach ähnlichen Rückgängen " + AFTER + " Handelstage später höher stand, daneben der übliche Wert derselben Aktien")
                .explain(verdict, "Aus den Zahlen errechnet, keine Empfehlung").install();
        PullbackUi.measureAgain(table);
        table.setRowFactory(view -> new Row());
        table.setOnKeyPressed(event -> {
            Line row = table.getSelectionModel().getSelectedItem();
            if (row == null || event.getCode() != KeyCode.DELETE) return;
            acts.dismiss(row.getValue());
            event.consume();
        });
        InstrumentDrag.source(table, () -> Optional.ofNullable(table.getSelectionModel().getSelectedItem()).map(row -> PullbackActions.transfer(row.getValue().stock())));
    }

    private TableColumn<Line, Pullback> column(String title, Comparator<Pullback> order, java.util.function.Supplier<TableCell<Line, Pullback>> cell) {
        TableColumn<Line, Pullback> column = new TableColumn<>(title);
        column.setCellValueFactory(CellDataFeatures::getValue);
        column.setCellFactory(ignored -> cell.get());
        column.setSortable(order != null);
        if (order != null) column.setComparator(order);
        table.getColumns().add(column);
        return column;
    }

    TableView<Line> view() {
        return table;
    }

    /** The falls as they stand there, from top to bottom. */
    List<Pullback> rows() {
        return table.getItems().stream().map(Line::getValue).toList();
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
        Map<String, Line> known = new HashMap<>();
        for (Line line : table.getItems()) known.put(line.getValue().isin(), line);
        List<Line> lines = new ArrayList<>();
        boolean news = false;
        for (Pullback row : hold ? PullbackRows.held(rows(), next) : next) {
            Line line = known.remove(row.isin());
            if (line == null) line = new Line(row);
            else news |= line.show(row);
            lines.add(line);
        }
        if (!hold && table.getComparator() != null) lines.sort(table.getComparator());
        if (!table.getItems().equals(lines)) {
            arrange(lines);
            news = true;
        }
        if (news) settled.playFromStart();
        columns.refresh();
    }

    /** Lines leave, come and move, but none is replaced by another: that is what makes a table build all of them anew. */
    private void arrange(List<Line> lines) {
        ObservableList<Line> present = table.getItems();
        present.removeAll(without(present, lines));
        present.addAll(without(lines, present));
        Map<Line, Integer> places = new IdentityHashMap<>();
        for (Line line : lines) places.put(line, places.size());
        if (!present.equals(lines)) FXCollections.sort(present, Comparator.comparing(places::get));
    }

    private static List<Line> without(List<Line> lines, List<Line> others) {
        HashSet<Line> left = new HashSet<>(others);
        return lines.stream().filter(line -> !left.contains(line)).toList();
    }

    /** The rows on screen from top to bottom. */
    List<Pullback> visible() {
        if (!(table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) || flow.getFirstVisibleCell() == null || flow.getLastVisibleCell() == null) return List.of();
        int from = Math.max(0, flow.getFirstVisibleCell().getIndex()), to = Math.min(table.getItems().size(), flow.getLastVisibleCell().getIndex() + 1);
        return from >= to ? List.of() : rows().subList(from, to);
    }

    /** Other words for the same rows, e.g. a headline that is known in German now. */
    void reword() {
        table.getItems().forEach(Line::reword);
    }

    private static double higher(Pullback row) {
        return outcome(row).map(SimilarCases.Outcome::higher).orElse(-1.0);
    }

    static Optional<SimilarCases.Outcome> outcome(Pullback row) {
        return row.cases() == null ? Optional.empty() : row.cases().after(AFTER).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH);
    }

    // ---- cells

    /** A cell that draws its row with a node of its own. */
    private static class NodeCell<N extends Node> extends TableCell<Line, Pullback> {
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
            PullbackUi.tip(this, text);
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
            super(new TwoLines(false).keepsFirstWhole(), (lines, row) -> {
                lines.writes(row.mark() == null ? BOLD : READ).show(row.stock().name(), row.stock().sector());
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

    private static final class PriceCell extends NodeCell<TwoLines> {
        PriceCell() {
            super(new TwoLines(true), (lines, row) -> lines.show(PullbackText.price(row.drop().price(), row.stock().currency()), ""));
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
            super(new TwoLines(true).writes(BOLD), (lines, row) -> {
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
            node.setPrefWidth(COURSE);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            // A little air above and below, or the lines of the rows run into each other.
            if (getGraphic() == node) node.resizeRelocate(node.getLayoutX(), node.getLayoutY() + 5, node.getWidth(), Math.max(0, node.getHeight() - 10));
        }
    }

    private final class ReasonCell extends NodeCell<TwoLines> {
        ReasonCell() {
            super(new TwoLines(false).keepsFirstWhole(), (lines, row) -> lines.show(words.kind(row), words.said(row)));
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) return;
            node.first.pseudoClassStateChanged(QUIET, !ReasonWords.told(row));
            tip(ReasonWords.told(row) ? words.evidence(row) : "");
            words.wish(ReasonWords.shown(row));
        }
    }

    private static final class AloneCell extends NodeCell<TwoLines> {
        AloneCell() {
            super(new TwoLines(false), (lines, row) -> lines.show(row.company(), ""));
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
            if (empty || row == null) return;
            tip(row.cases() == null ? "" : outcome(row).map(found -> found.count() + " ähnliche Fälle: " + PullbackText.outcome(found) + ".\n").orElse(row.cases().count() + " ähnliche Fälle.\n") + row.cases().basis());
        }
    }

    private static final class VerdictCell extends NodeCell<TwoLines> {
        VerdictCell() {
            super(new TwoLines(false), (lines, row) -> lines.show(row.verdict() == null ? "" : row.verdict().stance().label(), row.verdict() == null ? "" : row.verdict().reason()));
            // The reason below may be cut, it stands in the detail; the assessment itself may not.
            node.asksForFirst();
        }

        @Override protected void updateItem(Pullback row, boolean empty) {
            super.updateItem(row, empty);
            if (!empty && row != null) tip(row.verdict() == null ? "" : capital(row.verdict().text()));
        }
    }

    private final class Row extends TableRow<Line> {
        private final InvalidationListener follow = changed -> look();
        /** A line outlives the rows that showed it. */
        private final WeakInvalidationListener following = new WeakInvalidationListener(follow);
        private ContextMenu menu;

        Row() {
            itemProperty().addListener((observable, before, now) -> {
                if (before != null) before.removeListener(following);
                if (now != null) now.addListener(following);
            });
            setOnContextMenuRequested(event -> {
                if (getItem() == null) return;
                if (menu != null) menu.hide();
                menu = acts.menu(getItem().getValue());
                menu.show(this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            look();
        }

        private void look() {
            Pullback row = isEmpty() || getItem() == null ? null : getItem().getValue();
            pseudoClassStateChanged(UNSEEN, row != null && row.mark() == null);
            pseudoClassStateChanged(DISMISSED, row != null && row.dismissed());
        }
    }

    /** Calls with the rows on screen once the user has scrolled or other rows came. */
    void onVisible(Consumer<List<Pullback>> listener) {
        settled.setOnFinished(event -> listener.accept(visible()));
        table.heightProperty().addListener(observable -> settled.playFromStart());
        table.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, event -> settled.playFromStart());
        table.getSelectionModel().selectedIndexProperty().addListener(observable -> settled.playFromStart());
    }
}
