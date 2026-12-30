package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.Operand;
import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * The hits of a search. A row has two lines: name, price line and numbers above, the reason why the share is a hit below, right
 * across the row. Further numbers can be added from the menu of the titles.
 */
final class HitTable extends TableView<HitTable.Row> {
    /** One share in the list; the numbers are looked up when they are drawn. */
    record Row(Hit hit, MarketFacts market) {
        StockFacts stock() {
            return hit.stock();
        }

        double value(Measure measure) {
            return market.value(hit.stock(), measure, 0);
        }
    }

    private static final Operand RSI = Operand.of(IndicatorSpec.of(IndicatorType.RSI).with("period", 14));
    private static final double UPPER = 21, LOWER = 16;

    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableColumns columns;
    private Consumer<Row> onShown = row -> { };
    private Consumer<Row> onPicked = row -> { };
    private Consumer<Row> onOpened = row -> { };
    private boolean updating;

    HitTable(DesktopContext context) {
        setId("search-hits");
        getStyleClass().add("hit-table");
        setAccessibleText("Treffer");
        fixedCellSizeProperty().bind(demo.ui.fx.theme.ThemeManager.get().row(UPPER + LOWER + 5, UPPER + LOWER + 1));
        SortedList<Row> sorted = new SortedList<>(rows);
        sorted.comparatorProperty().bind(comparatorProperty());
        setItems(sorted);

        TableColumn<Row, Row> name = column("Aktie", Comparator.comparing(row -> row.stock().name(), String.CASE_INSENSITIVE_ORDER));
        name.setId("hit-name");
        TableColumn<Row, Row> line = column("3 Monate", Comparator.comparingDouble(row -> known(row.value(Measure.CHANGE_QUARTER))));
        line.setId("hit-line");
        line.setCellFactory(column -> new LineCell());
        TableColumn<Row, Row> price = number("hit-price", "Kurs", row -> row.stock().close(0), HitTable::price);
        name.setCellFactory(column -> new NameCell(price));
        TableColumn<Row, Row> change = change("hit-change", "Heute", Measure.CHANGE);
        TableColumn<Row, Row> sector = number("hit-sector", "Zur Branche", row -> row.value(Measure.AGAINST_SECTOR), row -> points(row.value(Measure.AGAINST_SECTOR)));
        TableColumn<Row, Row> week = change("hit-week", "Woche", Measure.CHANGE_WEEK);
        TableColumn<Row, Row> month = change("hit-month", "Monat", Measure.CHANGE_MONTH);
        TableColumn<Row, Row> quarter = change("hit-quarter", "Quartal", Measure.CHANGE_QUARTER);
        TableColumn<Row, Row> year = change("hit-year", "Jahr", Measure.CHANGE_YEAR);
        TableColumn<Row, Row> high = measure("hit-high", "Zum Jahreshoch", Measure.FROM_YEAR_HIGH);
        TableColumn<Row, Row> busy = measure("hit-volume", "Umsatz", Measure.VOLUME_RATIO);
        TableColumn<Row, Row> strength = number("hit-rsi", "RSI", HitTable::rsi, row -> Double.isNaN(rsi(row)) ? "" : BriefingText.number(rsi(row), 0));
        TableColumn<Row, Row> size = measure("hit-size", "Börsenwert", Measure.MARKET_CAP);
        TableColumn<Row, Row> earnings = measure("hit-pe", "KGV", Measure.PE);
        TableColumn<Row, Row> dividend = measure("hit-dividend", "Dividende", Measure.DIVIDEND_YIELD);
        TableColumn<Row, Row> report = number("hit-report", "Zahlen", row -> row.value(Measure.EARNINGS_IN),
                row -> row.market().reports(row.stock()).map(BriefingText::shortDay).orElse(""));
        TableColumn<Row, Row> industry = column("Branche", Comparator.comparing(row -> row.stock().industry(), String.CASE_INSENSITIVE_ORDER));
        industry.setId("hit-industry");
        industry.setCellFactory(column -> new TextCell(row -> row.stock().industry(), row -> row.stock().sector().map(found -> found.label()).orElse(""), false));
        getColumns().setAll(List.of(name, line, price, change, sector, week, month, quarter, year, high, busy, strength, size, earnings, dividend, report, industry));

        columns = TableColumns.of(this, "search-hits").always(name, change).fills(name, 230)
                .optional(price, line, sector, week, month, quarter, year, high, busy, strength, size, earnings, dividend, report, industry)
                .numbers(price, change, sector, week, month, quarter, year, high, busy, strength, size, earnings, dividend, report)
                .offAtFirst(week, month, quarter, year, high, busy, strength, size, earnings, dividend, report, industry)
                .explain(line, "Schlusskurse der letzten drei Monate. Grün heißt höher als am Anfang, rot tiefer.")
                .explain(change, "Gegen den Schluss des Handelstags davor.")
                .explain(sector, "Veränderung der Aktie minus Veränderung ihrer Branche an diesem Tag, in Prozentpunkten. −2 heißt: zwei Punkte schlechter als die Branche.")
                .explain(high, Measure.FROM_YEAR_HIGH.help()).explain(busy, Measure.VOLUME_RATIO.help())
                .explain(strength, "Relative-Stärke-Index über 14 Tage: unter 30 gilt als überverkauft, über 70 als überkauft.")
                .explain(size, Measure.MARKET_CAP.help()).explain(earnings, Measure.PE.help()).explain(dividend, Measure.DIVIDEND_YIELD.help())
                .explain(report, "Tag der nächsten Quartalszahlen, soweit bekannt.").install();

        setRowFactory(table -> row(context));
        getSelectionModel().selectedItemProperty().addListener((observable, before, row) -> {
            if (row == null) return;
            onShown.accept(row);
            if (!updating) onPicked.accept(row);
        });
        setOnKeyPressed(event -> {
            Row row = getSelectionModel().getSelectedItem();
            if (event.getCode() != KeyCode.ENTER || row == null) return;
            onOpened.accept(row);
            event.consume();
        });
        InstrumentDrag.source(this, () -> Optional.ofNullable(getSelectionModel().getSelectedItem()).map(row -> StockInstruments.dragged(row.stock())));
    }

    private TableRow<Row> row(DesktopContext context) {
        TableRow<Row> row = new TableRow<>();
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && row.getItem() != null) onOpened.accept(row.getItem());
        });
        ContextMenu menu = new ContextMenu();
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem())
                    .map(item -> StockInstruments.target(item.stock(), PanelKind.SCREENER, row)));
        }
        // A menu needs an entry to open at all; the common ones are put in when it does.
        javafx.scene.control.MenuItem chart = new javafx.scene.control.MenuItem("Chart öffnen");
        chart.setOnAction(event -> Optional.ofNullable(row.getItem()).ifPresent(onOpened));
        menu.getItems().add(chart);
        row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        return row;
    }

    TableColumns columns() {
        return columns;
    }

    /** The row that is selected now, whether by the user or by a new list. */
    void onShown(Consumer<Row> listener) {
        onShown = listener;
    }

    /** The user has selected a row. */
    void onPicked(Consumer<Row> listener) {
        onPicked = listener;
    }

    void onOpened(Consumer<Row> listener) {
        onOpened = listener;
    }

    /** Shows these rows; the selected share stays selected while it is among them, otherwise the first one is. */
    void show(List<Row> next) {
        Row before = getSelectionModel().getSelectedItem();
        updating = true;
        try {
            boolean same = next.size() == rows.size();
            for (int i = 0; same && i < next.size(); i++) same = next.get(i).stock().isin().equals(rows.get(i).stock().isin());
            if (same) {
                for (int i = 0; i < next.size(); i++) if (!next.get(i).equals(rows.get(i))) rows.set(i, next.get(i));
            } else {
                rows.setAll(next);
            }
            if (next.isEmpty()) {
                getSelectionModel().clearSelection();
                return;
            }
            select(before == null ? null : before.stock().isin(), !same);
        } finally {
            updating = false;
        }
        columns.refresh();
    }

    private void select(String isin, boolean moved) {
        int index = -1;
        for (int i = 0; i < getItems().size(); i++) if (getItems().get(i).stock().isin().equals(isin)) index = i;
        boolean found = index >= 0;
        if (!found) index = 0;
        getSelectionModel().clearAndSelect(index);
        if (moved) scrollTo(found ? Math.max(0, index - 2) : 0);
    }

    List<Row> rows() {
        return List.copyOf(getItems());
    }

    // ── Columns ─────────────────────────────────────────────────

    private static String price(Row row) {
        return ConditionText.value(Measure.PRICE, row.stock().close(0), row.stock().currency());
    }

    private static double known(double value) {
        return Double.isNaN(value) ? Double.NEGATIVE_INFINITY : value;
    }

    private static double rsi(Row row) {
        IndicatorSpec spec = ((Operand.OfIndicator) RSI).spec();
        return row.stock().indicator(spec, "", 0);
    }

    private static String points(double value) {
        return Double.isNaN(value) ? "" : signed(value, 1);
    }

    /** Always the same number of decimals, so that a column can be read from top to bottom. */
    static String signed(double value, int decimals) {
        String text = String.format(Locale.GERMANY, "%,." + decimals + "f", Math.abs(value));
        boolean none = text.chars().noneMatch(digit -> digit >= '1' && digit <= '9');
        return (none ? "" : value < 0 ? "−" : "+") + text;
    }

    private static TableColumn<Row, Row> column(String title, Comparator<Row> order) {
        TableColumn<Row, Row> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setComparator(order);
        return column;
    }

    private static TableColumn<Row, Row> number(String id, String title, ToDoubleFunction<Row> value, Function<Row, String> text) {
        TableColumn<Row, Row> column = column(title, Comparator.comparingDouble(row -> known(value.applyAsDouble(row))));
        column.setId(id);
        column.setCellFactory(cells -> new TextCell(text, row -> "", false));
        return column;
    }

    private static TableColumn<Row, Row> measure(String id, String title, Measure measure) {
        return number(id, title, row -> row.value(measure), row -> {
            double value = row.value(measure);
            return Double.isNaN(value) ? "" : ConditionText.value(measure, value, row.stock().currency());
        });
    }

    /** A change of the price: the only numbers in green and red. */
    private static TableColumn<Row, Row> change(String id, String title, Measure measure) {
        TableColumn<Row, Row> column = measure(id, title, measure);
        column.setCellFactory(cells -> new TextCell(row -> {
            double value = row.value(measure);
            return Double.isNaN(value) ? "" : signed(value, 2) + " %";
        }, row -> "", true));
        return column;
    }

    private static final class TextCell extends TableCell<Row, Row> {
        private final Function<Row, String> text;
        private final Function<Row, String> tip;
        private final boolean coloured;

        TextCell(Function<Row, String> text, Function<Row, String> tip, boolean coloured) {
            this.text = text;
            this.tip = tip;
            this.coloured = coloured;
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("price-up", "price-down");
            if (empty || row == null) {
                setText(null);
                setTooltip(null);
                return;
            }
            String value = text.apply(row);
            setText(value);
            String more = tip.apply(row);
            setTooltip(more.isBlank() || more.equals(value) ? null : new Tooltip(more));
            if (coloured && value.startsWith("+")) getStyleClass().add("price-up");
            if (coloured && value.startsWith("−")) getStyleClass().add("price-down");
        }
    }

    private static final class LineCell extends TableCell<Row, Row> {
        private final Sparkline line = new Sparkline();

        LineCell() {
            line.setPrefSize(64, 18);
            line.setMaxHeight(18);
            setGraphic(line);
            setText(null);
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            line.setVisible(!empty && row != null);
            if (empty || row == null) {
                line.clear();
                return;
            }
            double[] closes = row.stock().closes(StockFacts.QUARTER);
            line.show(Arrays.stream(closes).boxed().toList(), closes.length == 0 ? null : closes[0]);
        }
    }

    /**
     * Name and the sign for a new hit in the upper line; the reason runs below them across the whole row. Where there is no
     * room for the column of the prices, the price ends the lower line.
     */
    private static final class NameCell extends TableCell<Row, Row> {
        private final Name name;

        NameCell(TableColumn<Row, Row> price) {
            name = new Name(this, price);
            getStyleClass().add("hit-name");
            setText(null);
            // A cell cuts off what is wider than itself; the reason is meant to be.
            skinProperty().addListener((observable, before, skin) -> setClip(null));
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            name.show(row);
            setGraphic(name);
        }
    }

    private static final class Name extends Region {
        private final TableCell<Row, Row> cell;
        private final Label name = new Label();
        private final Label fresh = new Label("neu");
        private final Label reason = new Label();
        private final Label price = new Label();
        private final TableColumn<Row, Row> prices;
        private final Tooltip whole = new Tooltip();

        Name(TableCell<Row, Row> cell, TableColumn<Row, Row> prices) {
            this.cell = cell;
            this.prices = prices;
            price.getStyleClass().add("hit-price");
            prices.visibleProperty().addListener((observable, before, shown) -> requestLayout());
            name.getStyleClass().add("hit-title");
            fresh.getStyleClass().add("hit-new");
            fresh.setTooltip(new Tooltip("Gestern war die Aktie noch kein Treffer."));
            reason.getStyleClass().addAll("caption", "hit-reason");
            whole.setWrapText(true);
            whole.setMaxWidth(420);
            reason.setTooltip(whole);
            getChildren().addAll(name, fresh, reason, price);
            cell.tableRowProperty().addListener((observable, before, row) -> {
                if (row != null) row.widthProperty().addListener((width, old, now) -> requestLayout());
            });
            cell.layoutXProperty().addListener((observable, before, now) -> requestLayout());
        }

        void show(Row row) {
            name.setText(row.stock().name());
            fresh.setVisible(row.hit().fresh());
            reason.setText(row.hit().reason());
            whole.setText(row.hit().reason());
            price.setText(price(row));
            requestLayout();
        }

        private double badge() {
            return fresh.isVisible() ? fresh.prefWidth(-1) + 6 : 0;
        }

        @Override protected double computePrefWidth(double height) {
            return Math.ceil(name.prefWidth(-1)) + badge();
        }

        @Override protected double computeMinWidth(double height) {
            return 0;
        }

        @Override protected double computePrefHeight(double width) {
            return UPPER + LOWER;
        }

        @Override protected void layoutChildren() {
            double own = Math.min(Math.ceil(name.prefWidth(-1)), Math.max(0, getWidth() - badge()));
            double height = name.prefHeight(-1);
            name.resizeRelocate(0, Math.round((UPPER - height) / 2) + 1, own, height);
            double low = fresh.prefHeight(-1);
            fresh.resizeRelocate(own + 6, Math.round((UPPER - low) / 2) + 1, fresh.prefWidth(-1), low);
            // The lower line belongs to nobody else, so it may leave the cell.
            double left = cell.getLayoutX() + getLayoutX();
            double room = cell.getTableRow() == null ? getWidth() : cell.getTableRow().getWidth() - left - 6;
            price.setVisible(!prices.isVisible());
            if (price.isVisible()) {
                double wide = Math.ceil(price.prefWidth(-1));
                price.resizeRelocate(room - wide, UPPER, wide, LOWER);
                room -= wide + 8;
            }
            reason.resizeRelocate(0, UPPER, Math.max(0, room), LOWER);
        }
    }
}
