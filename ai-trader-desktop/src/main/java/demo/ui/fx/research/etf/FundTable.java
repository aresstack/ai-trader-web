package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.scene.Cursor;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * The funds of an area or of a search: what they are called, what they cost, how large they are, what they earned in a year and
 * whether they pay out. The box before a name puts the fund into the comparison beside the list and has the colour of its line.
 */
final class FundTable extends TableView<Fund> {
    /** The days of the small line. */
    private static final int LINE = 252;

    private final Lineup lineup;
    private final ObservableList<Fund> rows = FXCollections.observableArrayList();
    private final Set<NameCell> names = Collections.newSetFromMap(new WeakHashMap<>());
    private final TableColumns columns;
    private Consumer<Fund> onShown = fund -> { };
    private Consumer<Fund> onMarked = fund -> { };
    private Consumer<Fund> onOwnChart = fund -> { };
    private Consumer<Fund> onTicked = fund -> { };
    private boolean updating;

    FundTable(DesktopContext context, Lineup lineup) {
        this.lineup = lineup;
        setId("etf-funds");
        getStyleClass().add("fund-table");
        setAccessibleText("ETFs");
        fixedCellSizeProperty().bind(ThemeManager.get().row(27, 24));
        SortedList<Fund> sorted = new SortedList<>(rows);
        sorted.comparatorProperty().bind(comparatorProperty());
        setItems(sorted);

        TableColumn<Fund, Fund> name = column("fund-name", "ETF", Comparator.comparing(fund -> fund.about().shortName(), String.CASE_INSENSITIVE_ORDER));
        name.setCellFactory(cells -> new NameCell());
        TableColumn<Fund, Fund> charges = number("fund-charges", "Kosten", fund -> Double.isNaN(fund.charges()) ? Double.POSITIVE_INFINITY : fund.charges(),
                fund -> EtfText.charges(fund.about().charges()), FundTable::yearly);
        TableColumn<Fund, Fund> size = number("fund-size", "Größe", Fund::size, fund -> EtfText.size(fund.about().size()),
                fund -> fund.about().asOf() == null ? "" : "Stand " + EtfText.day(fund.about().asOf()));
        TableColumn<Fund, Fund> year = change("fund-year", "1 Jahr", fund -> fund.change(Span.YEAR), 1,
                fund -> fund.priced() && Double.isNaN(fund.change(Span.YEAR)) ? "Den ETF gibt es noch kein ganzes Jahr." : "");
        TableColumn<Fund, Fund> payout = text("fund-payout", "Ausschüttung", fund -> EtfText.payout(fund.about().distribution()),
                fund -> EtfText.payoutMeaning(fund.about().distribution()));
        TableColumn<Fund, Fund> line = column("fund-line", "Verlauf", Comparator.comparingDouble(fund -> known(fund.change(Span.YEAR))));
        line.setCellFactory(cells -> new LineCell());
        TableColumn<Fund, Fund> price = number("fund-price", "Kurs", fund -> fund.priced() ? fund.facts().close(0) : Double.NaN, FundTable::price, fund -> "");
        TableColumn<Fund, Fund> today = change("fund-today", "Heute", fund -> fund.priced() ? fund.facts().change(1, 0) : Double.NaN, 2, fund -> "");
        TableColumn<Fund, Fund> index = text("fund-index", "Index", fund -> fund.about().index(), fund -> "");
        TableColumn<Fund, Fund> replication = text("fund-replication", "Abbildung", fund -> EtfText.replication(fund.about().replication()),
                fund -> EtfText.replicationMeaning(fund.about().replication()));
        TableColumn<Fund, Fund> isin = text("fund-isin", "ISIN", Fund::isin, fund -> "");
        TableColumn<Fund, Fund> wkn = text("fund-wkn", "WKN", fund -> fund.priced() ? fund.facts().wkn() : "", fund -> "");
        getColumns().setAll(List.of(name, charges, size, year, payout, line, price, today, index, replication, isin, wkn));

        columns = TableColumns.of(this, "etf-funds").always(name, charges).fills(name, 230)
                .optional(year, size, payout, line, price, today, index, replication, isin, wkn)
                .numbers(charges, size, year, price, today)
                .offAtFirst(line, price, today, index, replication, isin, wkn)
                .explain(charges, "Laufende Kosten im Jahr. Sie stecken schon im Kurs und werden nicht extra abgebucht.")
                .explain(size, "Wie viel Geld im ETF steckt. Kleine ETFs werden eher geschlossen, bei großen sind Kauf und Verkauf oft günstiger.")
                .explain(year, "Kursveränderung der letzten zwölf Monate. Ausschüttungen sind nicht enthalten.")
                .explain(payout, "„ja“: Der ETF zahlt Dividenden aus. „nein“: Er legt sie selbst wieder an (thesaurierend).")
                .explain(line, "Schlusskurse der letzten zwölf Monate.")
                .explain(replication, "„direkt“: Der ETF kauft die Werte des Index. „Auswahl“: nur die wichtigsten. „Swap“: Eine Bank sichert ihm die Entwicklung des Index zu.")
                .install();

        setRowFactory(table -> row(context));
        getSelectionModel().selectedItemProperty().addListener((observable, before, fund) -> {
            if (fund == null) return;
            onShown.accept(fund);
            if (!updating) onMarked.accept(fund);
        });
        setOnKeyPressed(event -> {
            Fund fund = getSelectionModel().getSelectedItem();
            if (fund == null || event.getCode() != KeyCode.SPACE) return;
            onTicked.accept(fund);
            event.consume();
        });
        InstrumentDrag.source(this, () -> Optional.ofNullable(getSelectionModel().getSelectedItem()).map(FundTable::transfer));
    }

    /** The fund of a row, for a drag or the windows that go by the list; without prices only its ISIN is known. */
    static InstrumentTransfer transfer(Fund fund) {
        return fund.priced() ? StockInstruments.dragged(fund.facts()) : InstrumentTransfer.byId(fund.isin(), fund.about().shortName());
    }

    private TableRow<Fund> row(DesktopContext context) {
        TableRow<Fund> row = new TableRow<>();
        // A menu needs an entry to open at all; what it offers depends on the fund.
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> menu.getItems().setAll(row.getItem() == null ? List.of() : actions(row.getItem())));
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem()).filter(Fund::priced)
                    .map(fund -> StockInstruments.target(fund.facts(), "Fonds", PanelKind.ETF_SCREENER, row)));
        }
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        return row;
    }

    private List<MenuItem> actions(Fund fund) {
        MenuItem chart = new MenuItem("Im neuen Chart zeigen");
        chart.setOnAction(event -> onOwnChart.accept(fund));
        boolean ticked = lineup.ticked(fund.isin());
        MenuItem compare = new MenuItem(ticked ? "Nicht mehr vergleichen" : "Vergleichen");
        compare.setDisable(!ticked && lineup.full());
        compare.setOnAction(event -> onTicked.accept(fund));
        return new ArrayList<>(List.of(chart, compare));
    }

    TableColumns columns() {
        return columns;
    }

    /** The fund that is selected now, whether by the user or by a new list. */
    void onShown(Consumer<Fund> listener) {
        onShown = listener;
    }

    /** The user has marked a fund. */
    void onMarked(Consumer<Fund> listener) {
        onMarked = listener;
    }

    /** The user wants another chart, for this fund alone. */
    void onOwnChart(Consumer<Fund> listener) {
        onOwnChart = listener;
    }

    /** The user wants to compare the fund, or not any more. */
    void onTicked(Consumer<Fund> listener) {
        onTicked = listener;
    }

    /**
     * Shows these funds.
     *
     * @param isin the one to select; when it is not among them, or null, the one that was selected stays, else the first is
     */
    void show(List<Fund> next, String isin) {
        Fund before = getSelectionModel().getSelectedItem();
        updating = true;
        try {
            boolean same = next.size() == rows.size();
            for (int i = 0; same && i < next.size(); i++) same = next.get(i).isin().equals(rows.get(i).isin());
            if (same) {
                for (int i = 0; i < next.size(); i++) if (!next.get(i).equals(rows.get(i))) rows.set(i, next.get(i));
            } else {
                rows.setAll(next);
            }
            if (next.isEmpty()) getSelectionModel().clearSelection();
            else if (!select(isin, !same) && !select(before == null ? null : before.isin(), !same)) {
                getSelectionModel().clearAndSelect(0);
                scrollTo(0);
            }
        } finally {
            updating = false;
        }
        marks();
        columns.refresh();
    }

    private boolean select(String isin, boolean moved) {
        for (int i = 0; i < getItems().size(); i++) {
            if (!getItems().get(i).isin().equals(isin)) continue;
            getSelectionModel().clearAndSelect(i);
            if (moved) scrollTo(Math.max(0, i - 2));
            return true;
        }
        return false;
    }

    /** Selects a fund as if the user had; false when it is not in the list. */
    boolean pick(String isin) {
        return select(isin, true);
    }

    Optional<Fund> selected() {
        return Optional.ofNullable(getSelectionModel().getSelectedItem());
    }

    /** What is compared has changed: the boxes show it. */
    void marks() {
        names.forEach(NameCell::mark);
    }

    // ── Columns ─────────────────────────────────────────────────

    private static String yearly(Fund fund) {
        return fund.about().chargesFor(com.aresstack.aitrader.domain.trading.Money.eur("10000"))
                .map(money -> "Bei 10.000 € sind das " + EtfText.quantity(money.amount().setScale(0, java.math.RoundingMode.HALF_UP)) + " € im Jahr.").orElse("");
    }

    private static String price(Fund fund) {
        return fund.priced() ? EtfText.price(java.math.BigDecimal.valueOf(fund.facts().close(0)).setScale(2, java.math.RoundingMode.HALF_UP)) : "";
    }

    private static double known(double value) {
        return Double.isNaN(value) ? Double.NEGATIVE_INFINITY : value;
    }

    private static TableColumn<Fund, Fund> column(String id, String title, Comparator<Fund> order) {
        TableColumn<Fund, Fund> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setComparator(order);
        return column;
    }

    private static TableColumn<Fund, Fund> text(String id, String title, Function<Fund, String> text, Function<Fund, String> tip) {
        TableColumn<Fund, Fund> column = column(id, title, Comparator.comparing(text, String.CASE_INSENSITIVE_ORDER));
        column.setCellFactory(cells -> new TextCell(text, tip, false));
        return column;
    }

    private static TableColumn<Fund, Fund> number(String id, String title, ToDoubleFunction<Fund> value, Function<Fund, String> text, Function<Fund, String> tip) {
        TableColumn<Fund, Fund> column = column(id, title, Comparator.comparingDouble(fund -> known(value.applyAsDouble(fund))));
        column.setCellFactory(cells -> new TextCell(text, tip, false));
        return column;
    }

    /** A change of the price: the only numbers in green and red. Nothing while the prices are not there yet. */
    private static TableColumn<Fund, Fund> change(String id, String title, ToDoubleFunction<Fund> value, int decimals, Function<Fund, String> tip) {
        TableColumn<Fund, Fund> column = number(id, title, value, fund -> "", fund -> "");
        column.setCellFactory(cells -> new TextCell(fund -> fund.priced() ? Change.percent(value.applyAsDouble(fund), decimals) : "", tip, true));
        return column;
    }

    private static final class TextCell extends TableCell<Fund, Fund> {
        private final Function<Fund, String> text, tip;
        private final boolean coloured;

        TextCell(Function<Fund, String> text, Function<Fund, String> tip, boolean coloured) {
            this.text = text;
            this.tip = tip;
            this.coloured = coloured;
        }

        @Override protected void updateItem(Fund fund, boolean empty) {
            super.updateItem(fund, empty);
            getStyleClass().removeAll("price-up", "price-down");
            if (empty || fund == null) {
                setText(null);
                setTooltip(null);
                return;
            }
            String value = text.apply(fund), more = tip.apply(fund);
            setText(value);
            setTooltip(more.isBlank() ? null : new Tooltip(more));
            if (coloured && value.startsWith("+")) getStyleClass().add("price-up");
            if (coloured && value.startsWith("−")) getStyleClass().add("price-down");
        }
    }

    private static final class LineCell extends TableCell<Fund, Fund> {
        private final Sparkline line = new Sparkline();

        LineCell() {
            line.setPrefSize(64, 18);
            line.setMaxHeight(18);
            setGraphic(line);
        }

        @Override protected void updateItem(Fund fund, boolean empty) {
            super.updateItem(fund, empty);
            boolean drawn = !empty && fund != null && fund.priced();
            line.setVisible(drawn);
            if (!drawn) {
                line.clear();
                return;
            }
            double[] closes = fund.course().recent(LINE);
            line.show(Arrays.stream(closes).boxed().toList(), closes.length == 0 ? null : closes[0]);
        }
    }

    /** The name of the fund, and before it the box that puts it into the comparison. */
    private final class NameCell extends TableCell<Fund, Fund> {
        private static final PseudoClass TICKED = PseudoClass.getPseudoClass("ticked"), COMPARED = PseudoClass.getPseudoClass("compared"),
                FULL = PseudoClass.getPseudoClass("full");
        private final StackPane box = new StackPane(Icons.of(Icons.CHECK, 9));
        private final Tooltip tip = new Tooltip(), purpose = new Tooltip();

        NameCell() {
            getStyleClass().add("fund-title");
            box.setCursor(Cursor.HAND);
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            purpose.setWrapText(true);
            purpose.setMaxWidth(300);
            Tooltip.install(box, purpose);
            // A click on the box is about the comparison, the row stays as it is.
            box.addEventHandler(MouseEvent.ANY, event -> {
                if (event.getEventType() == MouseEvent.MOUSE_CLICKED && event.getButton() == MouseButton.PRIMARY && getItem() != null) onTicked.accept(getItem());
                if (event.getButton() == MouseButton.PRIMARY) event.consume();
            });
            names.add(this);
        }

        @Override protected void updateItem(Fund fund, boolean empty) {
            super.updateItem(fund, empty);
            if (empty || fund == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }
            EtfFund about = fund.about();
            setText(about.shortName());
            setGraphic(box);
            tip.setText(about.name() + "\nISIN " + about.isin() + (about.index().isEmpty() ? "" : "\nIndex: " + about.index()));
            setTooltip(tip);
            mark();
        }

        void mark() {
            Fund fund = getItem();
            if (fund == null || isEmpty()) return;
            boolean ticked = lineup.ticked(fund.isin()), full = !ticked && lineup.full();
            int colour = lineup.colour(fund.isin());
            box.getStyleClass().setAll("fund-box", "fund-" + Math.max(0, colour));
            box.pseudoClassStateChanged(TICKED, ticked);
            box.pseudoClassStateChanged(COMPARED, colour >= 0);
            box.pseudoClassStateChanged(FULL, full);
            purpose.setText(ticked ? "Aus dem Vergleich nehmen" : full ? "Mehr als vier ETFs auf einmal werden unübersichtlich. Erst einen anderen abwählen." : "Vergleichen");
        }
    }
}
