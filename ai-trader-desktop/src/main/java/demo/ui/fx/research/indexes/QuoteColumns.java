package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.application.today.TodayText;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * The columns the indexes and the companies have in common: what they cost, what they did on their trading day and in the time
 * before. Every column looks at its own part of a row, so a running price draws two cells anew and not the list.
 *
 * @param <L> a line of the list; a heading has no security and leaves these columns empty
 */
final class QuoteColumns<L> {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** In a list narrower than this a name may be a little shorter, so that a price has room beside it. */
    private static final double NARROW = 320, NAME = 190, SHORT_NAME = 130;

    private final TableView<L> table;
    private final Function<L, Quoted> security;
    private final Clock clock;
    private final Map<TableColumnBase<?, ?>, ToDoubleFunction<Quoted>> numbers = new IdentityHashMap<>();
    private final Map<TableColumnBase<?, ?>, Function<Quoted, ? extends Comparable<?>>> words = new IdentityHashMap<>();

    /** @param security of a line; null for one without */
    QuoteColumns(TableView<L> table, Function<L, Quoted> security, Clock clock) {
        this.table = table;
        this.security = security;
        this.clock = clock;
    }

    // ── The columns ─────────────────────────────────────────────

    /** @param level whether it is a number of points, which needs no decimals above a thousand */
    TableColumn<L, DayPrice> price(String id, boolean level) {
        TableColumn<L, DayPrice> column = number(id, "Kurs", row -> row.price().get().price(), Quoted::price);
        column.setCellFactory(cells -> new PriceCell<>(security, this::told) {
            @Override void draw(Quoted row, DayPrice price) {
                setText(price.known() ? amount(price.price(), level) : row.missing() ? Change.NONE : "");
            }
        });
        return column;
    }

    TableColumn<L, DayPrice> change(String id) {
        TableColumn<L, DayPrice> column = number(id, "Heute", row -> row.price().get().change(), Quoted::price);
        column.setCellFactory(cells -> new PriceCell<>(security, this::told) {
            @Override void draw(Quoted row, DayPrice price) {
                setText(price.known() && !Double.isNaN(price.change()) ? Change.percent(price.change(), 2) : "");
                Change.colour(this, price.change(), 2);
            }
        });
        return column;
    }

    /** When the price was made. */
    TableColumn<L, DayPrice> time(String id) {
        TableColumn<L, DayPrice> column = number(id, "Stand", row -> row.price().get().at() == null ? Double.NaN : row.price().get().at().toEpochMilli(), Quoted::price);
        column.setCellFactory(cells -> new PriceCell<>(security, this::told) {
            @Override void draw(Quoted row, DayPrice price) {
                setText(when(price));
            }
        });
        return column;
    }

    /** @param moved whether the number says where the price went, which alone is green or red */
    TableColumn<L, Stored> percent(String id, String title, ToDoubleFunction<Stored> value, boolean moved) {
        TableColumn<L, Stored> column = number(id, title, row -> value.applyAsDouble(row.stored().get()), Quoted::stored);
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Stored stored, boolean empty) {
                super.updateItem(stored, empty);
                double change = empty || stored == null ? Double.NaN : value.applyAsDouble(stored);
                setText(Double.isNaN(change) ? null : Change.percent(change, 1));
                if (moved) Change.colour(this, change, 1);
            }
        });
        return column;
    }

    /** The last three months as a small line. */
    TableColumn<L, Stored> line(String id) {
        TableColumn<L, Stored> column = number(id, "3 Monate", row -> {
            double[] closes = row.stored().get().line();
            return closes.length < 2 ? Double.NaN : closes[closes.length - 1] / closes[0];
        }, Quoted::stored);
        column.setCellFactory(cells -> new LineCell<>());
        return column;
    }

    /** @param order what the column is sorted by */
    <C extends Comparable<C>> TableColumn<L, L> text(String id, String title, Function<Quoted, String> text, Function<Quoted, C> order) {
        TableColumn<L, L> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(L line, boolean empty) {
                super.updateItem(line, empty);
                Quoted row = empty || line == null ? null : security.apply(line);
                setText(row == null ? null : text.apply(row));
            }
        });
        words.put(column, order);
        return column;
    }

    private <V> TableColumn<L, V> number(String id, String title, ToDoubleFunction<Quoted> value, Function<Quoted, ObservableValue<V>> part) {
        TableColumn<L, V> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> {
            Quoted row = security.apply(cell.getValue());
            return row == null ? null : part.apply(row);
        });
        numbers.put(column, value);
        return column;
    }

    /** The column that says what a row is about is a matter of each list; this only makes it one to sort by. */
    void byName(TableColumn<L, ?> column) {
        words.put(column, Quoted::key);
    }

    /** The name takes the room and is read whole: before it is cut, the other columns leave, at last the price as well. */
    TableColumns filledByName(TableColumns columns, TableColumn<L, ?> name) {
        table.widthProperty().map(width -> width.doubleValue() < NARROW ? SHORT_NAME : NAME).addListener((observable, before, comfort) -> columns.fills(name, comfort));
        return columns.fills(name, NAME);
    }

    // ── The order ───────────────────────────────────────────────

    /** The order the user has asked for with clicks on the titles; null without one. What nobody knows stands last either way. */
    Comparator<Quoted> order() {
        Comparator<Quoted> order = null;
        for (TableColumn<L, ?> column : table.getSortOrder()) {
            Comparator<Quoted> next = order(column, column.getSortType() == TableColumn.SortType.DESCENDING);
            if (next != null) order = order == null ? next : order.thenComparing(next);
        }
        return order;
    }

    private Comparator<Quoted> order(TableColumnBase<?, ?> column, boolean falling) {
        ToDoubleFunction<Quoted> number = numbers.get(column);
        if (number != null) {
            return (one, other) -> {
                double a = number.applyAsDouble(one), b = number.applyAsDouble(other);
                if (Double.isNaN(a) || Double.isNaN(b)) return Boolean.compare(Double.isNaN(a), Double.isNaN(b));
                return falling ? Double.compare(b, a) : Double.compare(a, b);
            };
        }
        @SuppressWarnings("unchecked") Function<Quoted, Comparable<Object>> word = (Function<Quoted, Comparable<Object>>) (Function<?, ?>) words.get(column);
        if (word == null) return null;
        return falling ? (one, other) -> word.apply(other).compareTo(word.apply(one)) : (one, other) -> word.apply(one).compareTo(word.apply(other));
    }

    // ── What is written ─────────────────────────────────────────

    static String amount(double price, boolean level) {
        return String.format(Locale.GERMANY, level && price >= 1000 ? "%,.0f" : "%,.2f", price);
    }

    /** "15:42" for a price of today, "gestern" for one of a day that is over. */
    private String when(DayPrice price) {
        if (!price.known() || price.day() == null) return "";
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        return price.at() != null && price.at().atZone(BERLIN).toLocalDate().equals(today) ? TodayText.time(price.at()) : TodayText.ago(price.day(), today);
    }

    /** What the price is about, for whoever wants to know more. */
    private String told(Quoted row) {
        DayPrice price = row.price().get();
        if (!price.known()) return row.missing() ? "comdirect führt keinen Kurs dafür." : "Der Kurs wird noch gelesen.";
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        String currency = row.paper().map(paper -> paper.listing().currency()).filter(sign -> sign.length() == 3 && !sign.startsWith("P")).orElse("");
        String amount = amount(price.price(), false) + (currency.isEmpty() ? "" : " " + currency);
        String day = price.day() == null ? "" : TodayText.ago(price.day(), today);
        String made = price.at() == null ? "Schlusskurs von " + day : "Kurs von " + day + ", " + TodayText.time(price.at()) + " Uhr";
        String before = Double.isNaN(price.change()) ? "" : "\nHandelstag davor: " + amount(price.price() / (1 + price.change() / 100), false);
        return amount + "\n" + (day.isEmpty() ? "" : made) + before;
    }

    // ── Cells ───────────────────────────────────────────────────

    /** Shows something about the running price; more about it stands in the tooltip. */
    private abstract static class PriceCell<L> extends TableCell<L, DayPrice> {
        private final Function<L, Quoted> security;
        private final Tooltip tip = new Tooltip();

        PriceCell(Function<L, Quoted> security, Function<Quoted, String> told) {
            this.security = security;
            // The price runs; what the tooltip says is looked up when somebody wants to know it.
            tip.setOnShowing(event -> {
                Quoted row = row();
                tip.setText(row == null ? "" : told.apply(row));
            });
        }

        private Quoted row() {
            L line = getTableRow() == null ? null : getTableRow().getItem();
            return line == null ? null : security.apply(line);
        }

        abstract void draw(Quoted row, DayPrice price);

        @Override protected void updateItem(DayPrice price, boolean empty) {
            super.updateItem(price, empty);
            getStyleClass().removeAll("price-up", "price-down");
            int at = getIndex();
            L line = empty || price == null || at < 0 || at >= getTableView().getItems().size() ? null : getTableView().getItems().get(at);
            Quoted row = line == null ? null : security.apply(line);
            if (row == null) {
                setText(null);
                setTooltip(null);
                return;
            }
            draw(row, price);
            setTooltip(tip);
        }
    }

    private static final class LineCell<L> extends TableCell<L, Stored> {
        private final Sparkline line = new Sparkline();

        LineCell() {
            line.setPrefSize(64, 18);
            line.setMaxHeight(18);
            setGraphic(line);
        }

        @Override protected void updateItem(Stored stored, boolean empty) {
            super.updateItem(stored, empty);
            double[] closes = empty || stored == null ? new double[0] : stored.line();
            line.setVisible(closes.length > 1);
            if (closes.length > 1) line.show(Arrays.stream(closes).boxed().toList(), closes[0]);
            else line.clear();
        }
    }
}
