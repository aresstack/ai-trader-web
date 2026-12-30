package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Direction;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Row;
import com.aresstack.aitrader.application.timesales.TradeSide;
import com.aresstack.aitrader.application.timesales.TradeText;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Single trades, the newest first: an arrow for where the price went, a bar for the pieces, blue where a buyer was in a hurry and
 * grey where a seller was. The few large ones stand out. New trades push the list down only while its top is on screen; who
 * reads further below keeps his place.
 */
final class TradeTable {
    private static final String UP = "▲ ", DOWN = "▼ ";

    private final TableView<Row> table = new TableView<>();
    private final TableColumns columns;
    private final ZoneId zone;
    private Consumer<Optional<Row>> onMarked = row -> { };
    private TimeAndSalesView view;
    private String currency = "EUR";
    private Instant now = Instant.EPOCH;
    private int decimals = 2;
    private boolean updating;
    /** The trade that was marked before the button went down: a click on it takes the mark away. */
    private Row pressed;

    /** @param menu the menu of a trade; the one it was opened on is {@link #marked()} */
    TradeTable(Node placeholder, ContextMenu menu, ZoneId zone) {
        this.zone = zone;
        table.setId("trades");
        table.getStyleClass().add("trade-table");
        table.setPlaceholder(placeholder);
        TableColumn<Row, String> time = column("time", "Zeit", row -> TradeText.time(row.time(), now, zone), null);
        TableColumn<Row, String> price = column("price", "Kurs", row -> arrow(row) + QuoteText.price(row.price(), decimals), TradeTable::moved);
        TableColumn<Row, String> size = column("size", "Stück", row -> row.size() == null ? QuoteText.MISSING : QuoteText.pieces(row.size()), this::bar);
        TableColumn<Row, String> side = column("side", "Art", row -> TradeText.side(row.side()), null);
        TableColumn<Row, String> change = column("change", "Änderung", TradeTable::change, TradeTable::moved);
        TableColumn<Row, String> value = column("value", "Wert", row -> row.size() == null ? QuoteText.MISSING : TradeText.worth(row.value(), currency), null);
        TableColumn<Row, String> average = column("average", "Tagesschnitt", row -> row.vwap() == null ? QuoteText.MISSING
                : QuoteText.price(row.vwap().setScale(decimals + 1, RoundingMode.HALF_UP), decimals + 1), null);
        size.getStyleClass().add("trade-size");
        table.getColumns().addAll(List.of(time, price, size, side, value, change, average));
        table.setSortPolicy(ignored -> false);
        columns = TableColumns.of(table, "trades").always(time, price, size).optional(side, value, change, average).offAtFirst(average)
                .numbers(price, size, value, change, average)
                .explain(price, "Zu diesem Kurs wurde gehandelt. ▲ heißt höher als beim Umsatz davor, ▼ heißt tiefer.")
                .explain(size, "So viele Stücke. Der Balken ist blau, wenn es ein Käufer eilig hatte, und grau bei einem Verkäufer.")
                .explain(side, "Kauf: Jemand hat den Briefkurs bezahlt. Verkauf: Jemand hat den Geldkurs genommen. Geschätzt aus dem Kurs.")
                .explain(value, "Kurs mal Stück").explain(change, "Veränderung gegenüber dem Umsatz davor")
                .explain(average, "Durchschnittskurs aller Umsätze bis hierher, nach Stückzahl gewichtet")
                .install();
        table.setRowFactory(ignored -> new TradeRow(menu));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, row) -> {
            if (!updating) onMarked.accept(Optional.ofNullable(row));
        });
        table.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> pressed = table.getSelectionModel().getSelectedItem());
    }

    private final class TradeRow extends TableRow<Row> {
        private final Tooltip more = new Tooltip();

        private TradeRow(ContextMenu menu) {
            setContextMenu(menu);
            more.setWrapText(true);
            more.setMaxWidth(360);
            more.setOnShowing(event -> more.setText(getItem() == null ? "" : details(getItem())));
            setOnMouseClicked(event -> {
                boolean again = event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1 && getItem() != null && pressed != null && same(getItem(), pressed);
                if (again) table.getSelectionModel().clearSelection();
            });
        }

        @Override protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().remove("trade-large");
            if (!empty && row != null && view != null && view.large(row)) getStyleClass().add("trade-large");
            setTooltip(empty || row == null ? null : more);
        }
    }

    TableView<Row> node() {
        return table;
    }

    TableColumns columns() {
        return columns;
    }

    /** Told which trade the user has marked, or that the mark is gone. */
    void setOnMarked(Consumer<Optional<Row>> handler) {
        onMarked = handler;
    }

    Optional<Row> marked() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    void clear() {
        view = null;
        table.getItems().clear();
    }

    /**
     * @param all  every trade, for what is large among them
     * @param rows those to show
     */
    void show(TimeAndSalesView all, List<Row> rows, String traded, Instant at) {
        boolean day = !LocalDate.ofInstant(now, zone).equals(LocalDate.ofInstant(at, zone));
        boolean measure = view == null || !view.largeFrom().equals(all.largeFrom());
        int digits = QuoteText.decimals(all.rows().stream().map(Row::price).toList());
        boolean look = day || measure || digits != decimals || !traded.equals(currency);
        view = all;
        now = at;
        currency = traded;
        decimals = digits;
        if (!rows.equals(table.getItems())) exchange(rows);
        else if (look) table.refresh();
    }

    private void exchange(List<Row> rows) {
        ObservableList<Row> before = table.getItems();
        VirtualFlow<?> flow = table.lookup(".virtual-flow") instanceof VirtualFlow<?> found ? found : null;
        int first = flow == null || flow.getFirstVisibleCell() == null ? 0 : flow.getFirstVisibleCell().getIndex();
        Row read = first > 0 && first < before.size() ? before.get(first) : null, mark = table.getSelectionModel().getSelectedItem();
        boolean lost;
        updating = true;
        try {
            before.setAll(rows);
            int marked = find(rows, mark), at = find(rows, read);
            if (marked >= 0) table.getSelectionModel().select(marked);
            else table.getSelectionModel().clearSelection();
            if (at > 0) flow.scrollToTop(at);
            lost = mark != null && marked < 0;
        } finally {
            updating = false;
        }
        if (lost) onMarked.accept(Optional.empty());
    }

    /** The same trade in a newer list, or -1. */
    private static int find(List<Row> rows, Row wanted) {
        for (int i = 0; wanted != null && i < rows.size(); i++) if (same(rows.get(i), wanted)) return i;
        return -1;
    }

    private static boolean same(Row row, Row other) {
        return row.time().equals(other.time()) && row.price().equals(other.price()) && Objects.equals(row.size(), other.size());
    }

    // ---- what stands in the cells ----

    private static TableColumn<Row, String> column(String id, String title, Function<Row, String> text, BiConsumer<TableCell<Row, String>, Row> look) {
        TableColumn<Row, String> column = new TableColumn<>(title);
        column.setId(id);
        column.setSortable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                if (look != null) look.accept(this, empty || getTableRow() == null ? null : getTableRow().getItem());
            }
        });
        return column;
    }

    private static String arrow(Row row) {
        return row.direction() == Direction.UP ? UP : row.direction() == Direction.DOWN ? DOWN : "";
    }

    private static String change(Row row) {
        return switch (row.direction()) {
            case FIRST -> "";
            case UNCHANGED -> "0";
            case UP -> "+" + QuoteText.price(row.change());
            case DOWN -> "−" + QuoteText.price(row.change().abs());
        };
    }

    private static void moved(TableCell<Row, String> cell, Row row) {
        cell.getStyleClass().removeAll("price-up", "price-down");
        if (row != null && row.direction() == Direction.UP) cell.getStyleClass().add("price-up");
        if (row != null && row.direction() == Direction.DOWN) cell.getStyleClass().add("price-down");
    }

    /** The pieces as a bar behind their number, from the right like the number itself. */
    private void bar(TableCell<Row, String> cell, Row row) {
        long percent = row == null || view == null ? 0 : Math.round(view.weight(row) * 20) * 5;
        if (percent <= 0) {
            cell.setStyle(null);
            return;
        }
        String colour = (row.side() == TradeSide.BUYER ? "-trade-buyer" : "-trade-seller") + (view.large(row) ? "-large" : "");
        cell.setStyle(String.format(Locale.ROOT, "-fx-background-color: linear-gradient(to left, %s 0%%, %s %d%%, transparent %d%%, transparent 100%%);", colour, colour, percent, percent));
    }

    /** One trade in words, for its tooltip. */
    private String details(Row row) {
        StringBuilder text = new StringBuilder(TradeText.trade(row, currency));
        if (row.size() != null) text.append("\n").append(TradeText.explained(row.side()));
        if (view != null && view.large(row)) TradeText.large(view).ifPresent(large -> text.append("\n").append(large));
        return text.append(marked().filter(mark -> same(mark, row)).isPresent() ? "\nKlick: Linie im Chart wieder wegnehmen" : "\nKlick: Kurs als Linie im Chart zeigen").toString();
    }
}
