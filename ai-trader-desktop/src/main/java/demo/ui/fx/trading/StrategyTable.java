package demo.ui.fx.trading;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import demo.ui.fx.ui.TableColumns;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.layout.Region;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** The list of strategies: name and one sentence, what each says now, and how it did at this security. */
final class StrategyTable {
    private static final PseudoClass UNUSABLE = PseudoClass.getPseudoClass("unusable"), RARE = PseudoClass.getPseudoClass("rare"), SIGNAL = PseudoClass.getPseudoClass("signal"),
            OTHER_SETTINGS = PseudoClass.getPseudoClass("other-settings");
    /** So wide that every name can be read; the figures begin right of it. */
    private static final double NAME = 250;

    private final TableView<StrategyRow> table = new TableView<>();
    private final TableColumns columns;
    private final Function<StrategyRow, Optional<HitRate>> hitRate;
    private final TableColumn<StrategyRow, Double> hits = new TableColumn<>("Trefferquote");

    StrategyTable(String id, boolean selling, Function<StrategyRow, Optional<HitRate>> hitRate) {
        this.hitRate = hitRate;
        table.setId(id);
        table.setAccessibleText(selling ? "Strategien zum Verkaufen" : "Strategien zum Kaufen");
        table.getStyleClass().add("strategy-table");
        TableColumn<StrategyRow, StrategyRow> name = new TableColumn<>("Strategie");
        name.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        name.setComparator(Comparator.comparing(StrategyRow::name));
        name.setCellFactory(column -> new NameCell());
        name.setPrefWidth(NAME);
        TableColumn<StrategyRow, StrategyRow> now = new TableColumn<>("Jetzt");
        now.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        now.setComparator(Comparator.comparing((StrategyRow row) -> !row.convincing()).thenComparing(row -> !row.signal()).thenComparing(row -> row.now().isEmpty()).thenComparing(StrategyRow::now));
        now.setCellFactory(column -> new NowCell());
        TableColumn<StrategyRow, Double> result = percent("Ergebnis", StrategyRow::result, true);
        TableColumn<StrategyRow, Double> ahead = percent("Gegen Halten", row -> row.holding() ? null : row.ahead(), false);
        TableColumn<StrategyRow, String> won = new TableColumn<>("Mit Gewinn");
        won.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().won()));
        won.setComparator(Comparator.comparing(StrategyTable::share));
        TableColumn<StrategyRow, Double> setback = percent("Rückschlag", row -> row.trial().filter(trial -> row.result() != null).map(trial -> -trial.setback()).orElse(null), false);
        TableColumn<StrategyRow, Double> invested = percent("Zeit investiert", row -> row.trial().filter(trial -> row.result() != null).map(StrategyTrial::invested).orElse(null), false);
        invested.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(Double value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? "" : TradingText.wholePercent(value));
            }
        });
        hits.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(measured(cell.getValue()).map(rate -> rate.report().headline().hits(rate.report().subject().expectation())).orElse(null)));
        hits.setComparator(Comparator.nullsLast(Comparator.<Double>naturalOrder().reversed()));
        hits.setCellFactory(column -> new HitsCell());
        TableColumn<StrategyRow, String> inPlan = new TableColumn<>("Im Plan");
        inPlan.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().inPlan() ? "ja" : ""));

        table.getColumns().add(name);
        table.getColumns().add(now);
        if (selling) {
            table.getColumns().add(inPlan);
            table.getColumns().add(hits);
            columns = TableColumns.of(table, id).names(name).scrolls().always(now).fills(name, NAME).optional(inPlan, hits);
        } else {
            // In a narrow window the table is scrolled sideways, so what is worth most stands first.
            table.getColumns().add(result);
            table.getColumns().add(hits);
            table.getColumns().add(won);
            table.getColumns().add(ahead);
            table.getColumns().add(setback);
            table.getColumns().add(invested);
            // Figures that rest on a handful of purchases stand paler.
            for (TableColumn<?, ?> figure : List.of(result, won, ahead, setback, invested)) figure.getStyleClass().add("strategy-figure");
            columns = TableColumns.of(table, id).names(name).scrolls().always(now, result).fills(name, NAME).optional(hits, won, ahead, setback, invested)
                    .numbers(result, won, ahead, setback, invested).offAtFirst(setback, invested)
                    .explain(result, "Was aus dem Einsatz geworden wäre, nach Kosten")
                    .explain(won, "Beendete Käufe, die nach Kosten im Plus lagen. Weniger als " + StrategyTrial.FEW + " beweisen nichts und stehen blass da.")
                    .explain(ahead, "Prozentpunkte besser oder schlechter, als am ersten Tag zu kaufen und zu behalten")
                    .explain(setback, "Größter Fall vom Höchststand auf dem Weg")
                    .explain(invested, "An so vielen Tagen war etwas gekauft");
        }
        columns.explain(now, "Was die Strategie nach dem letzten fertigen Börsentag sagt")
                .explain(hits, "Wie oft der Kurs bei allen gemessenen Aktien nach zehn Tagen so lief, wie das Signal erwarten lässt").numbers(hits).install();
        table.setRowFactory(view -> new Row());
        // Rows that were laid out before a column left stay as wide as they were and offer to be scrolled sideways to nothing.
        table.getVisibleLeafColumns().addListener((InvalidationListener) left -> Platform.runLater(table::refresh));
        table.setPlaceholder(new Label("Die Strategien sind hier nicht verfügbar."));
    }

    TableView<StrategyRow> view() {
        return table;
    }

    TableColumns columns() {
        return columns;
    }

    /** Other figures for the same list: the selection is the caller's business, the scroll position stays. */
    void show(List<StrategyRow> rows, boolean measured) {
        columns.show(hits, measured);
        boolean sorted = !table.getSortOrder().isEmpty();
        table.getItems().setAll(rows);
        if (sorted) table.sort();
        columns.refresh();
    }

    /** Bring the chosen line back into sight after it slipped out of it; one that can be seen stays where it is. */
    void reveal() {
        int index = table.getSelectionModel().getSelectedIndex();
        if (index < 0 || !(table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow)) return;
        IndexedCell<?> first = flow.getFirstVisibleCell(), last = flow.getLastVisibleCell();
        if (first == null || last == null || index <= first.getIndex() || index >= last.getIndex()) table.scrollTo(Math.max(0, index - 1));
    }

    /** What to look at when nothing was picked before: a strategy whose signal is worth something, else the best one. */
    StrategyRow firstPick() {
        return table.getItems().stream().filter(StrategyRow::convincing).findFirst()
                .or(() -> table.getItems().stream().filter(row -> !row.holding() && row.usable()).findFirst())
                .orElse(table.getItems().isEmpty() ? null : table.getItems().get(0));
    }

    private static double share(String won) {
        if (won.isEmpty()) return -1;
        String[] parts = won.split(" von ");
        return Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]);
    }

    private Optional<HitRate> measured(StrategyRow row) {
        return hitRate.apply(row).filter(rate -> rate.report().headline().enough());
    }

    private static TableColumn<StrategyRow, Double> percent(String title, Function<StrategyRow, Double> value, boolean coloured) {
        TableColumn<StrategyRow, Double> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        // The best one first with the first click; what has no figure stays below either way.
        column.setComparator(Comparator.nullsLast(Comparator.<Double>naturalOrder().reversed()));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Double figure, boolean empty) {
                super.updateItem(figure, empty);
                setText(empty || figure == null ? "" : TradingText.signedPercent(figure));
                getStyleClass().removeAll("price-up", "price-down");
                if (coloured && !empty && figure != null && Math.abs(figure) >= 0.05) getStyleClass().add(figure > 0 ? "price-up" : "price-down");
            }
        });
        return column;
    }

    private final class HitsCell extends TableCell<StrategyRow, Double> {
        @Override protected void updateItem(Double figure, boolean empty) {
            super.updateItem(figure, empty);
            StrategyRow row = empty || getIndex() < 0 || getIndex() >= table.getItems().size() ? null : table.getItems().get(getIndex());
            Optional<HitRate> rate = row == null || figure == null ? Optional.empty() : measured(row);
            pseudoClassStateChanged(OTHER_SETTINGS, rate.isPresent() && !rate.get().asSet());
            if (rate.isEmpty()) {
                setText("");
                setTooltip(null);
                return;
            }
            Outcome outcome = rate.get().report().headline();
            Expectation expectation = rate.get().report().subject().expectation();
            setText(EvidenceText.share(figure) + " (sonst " + EvidenceText.share(outcome.usualHits(expectation)) + ")");
            Tooltip tip = new Tooltip(rate.get().more());
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            setTooltip(tip);
        }
    }

    /** Name above its sentence; where the room does not suffice, only the sentence is cut. */
    private static final class NameCell extends TableCell<StrategyRow, StrategyRow> {
        private final Label name = new Label();
        private final Label sentence = new Label();
        private final Region both = new Region() {
            {
                getChildren().addAll(name, sentence);
            }

            @Override protected double computePrefWidth(double height) {
                return Math.max(name.prefWidth(-1), sentence.prefWidth(-1));
            }

            @Override protected double computeMinWidth(double height) {
                return 0;
            }

            @Override protected double computePrefHeight(double width) {
                return name.prefHeight(-1) + sentence.prefHeight(-1);
            }

            @Override protected void layoutChildren() {
                double top = name.prefHeight(-1);
                name.resizeRelocate(0, 0, getWidth(), top);
                sentence.resizeRelocate(0, top, getWidth(), sentence.prefHeight(-1));
            }

            @Override protected double computeMaxWidth(double height) {
                return Double.MAX_VALUE;
            }
        };

        NameCell() {
            name.getStyleClass().add("strategy-row-name");
            sentence.getStyleClass().add("strategy-row-sentence");
            setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(StrategyRow row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            name.setText(row.name());
            sentence.setText(row.summary());
            setGraphic(both);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() == both) {
                double left = snappedLeftInset(), width = getWidth() - left - snappedRightInset();
                both.resizeRelocate(left, (getHeight() - both.prefHeight(-1)) / 2, Math.max(0, width), both.prefHeight(-1));
            }
        }
    }

    private static final class NowCell extends TableCell<StrategyRow, StrategyRow> {
        @Override protected void updateItem(StrategyRow row, boolean empty) {
            super.updateItem(row, empty);
            boolean signal = !empty && row != null && row.convincing();
            setText(empty || row == null ? null : row.now());
            pseudoClassStateChanged(SIGNAL, signal);
            if (!getStyleClass().contains("strategy-now")) getStyleClass().add("strategy-now");
        }
    }

    private static final class Row extends TableRow<StrategyRow> {
        private final Tooltip tip = new Tooltip();

        Row() {
            tip.setWrapText(true);
            tip.setMaxWidth(420);
        }

        @Override protected void updateItem(StrategyRow row, boolean empty) {
            super.updateItem(row, empty);
            pseudoClassStateChanged(UNUSABLE, !empty && row != null && !row.usable());
            pseudoClassStateChanged(RARE, !empty && row != null && row.rare());
            if (empty || row == null) {
                setTooltip(null);
                return;
            }
            String code = row.strategy() == null || row.strategy().code().isBlank() ? "" : "\nAuch bekannt als " + row.strategy().code();
            tip.setText(row.summary() + (row.tip().isBlank() || row.tip().equals(row.summary()) ? "" : "\n" + row.tip())
                    + (row.doubt().isEmpty() ? "" : "\n" + row.doubt()) + code);
            setTooltip(tip);
        }
    }
}
