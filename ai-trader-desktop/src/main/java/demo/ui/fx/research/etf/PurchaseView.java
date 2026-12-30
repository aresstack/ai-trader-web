package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfVariants.Variant;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Folds out below the comparison: what the selected fund costs at each venue for an amount the user types, and from which price
 * on the purchase has paid off. Quotes are only read while it is open, again every half minute, and nothing here can place an order.
 */
final class PurchaseView extends TitledPane implements AutoCloseable {
    private static final Duration AGAIN = Duration.seconds(30);
    private static final double ROW = 24;
    /** The columns that depend on the results the user wishes for. */
    private static final String TARGET = "venue-target-";
    private static final PseudoClass BEST = PseudoClass.getPseudoClass("best");

    private final DesktopContext context;
    private final EtfDesk desk;
    private final EtfWorkbench bench;
    private final PurchaseDesk purchases;
    private final BooleanSupplier online;
    private final TextField amount = new TextField();
    private final TableView<Variant> table = new TableView<>();
    private final EmptyState empty = new EmptyState(null, "");
    private final TableColumns columns;
    private final PauseTransition typing = new PauseTransition(Duration.millis(600));
    private final Timeline again = new Timeline(new KeyFrame(AGAIN, event -> {
        if (OnScreen.seen(this)) read();
    }));
    private BiConsumer<Instrument, Listing> onOwnChart = (instrument, listing) -> { };
    private Fund fund;
    private EtfProduct product;
    private Variant best;
    private volatile long version;
    private volatile boolean closed;

    /**
     * @param workspace gets the venue a double click picks; null for a view shown by itself
     * @param online    whether the broker can be asked right now
     */
    PurchaseView(DesktopContext context, FxWorkspace workspace, EtfDesk desk, BooleanSupplier online) {
        this.context = context;
        this.desk = desk;
        this.online = online;
        bench = desk.bench();
        purchases = new PurchaseDesk(bench);
        getStyleClass().add("fund-purchase");
        setId("etf-purchase");
        setAnimated(false);
        setExpanded(false);
        setTooltip(new Tooltip("Was der Kauf des ausgewählten ETF an jedem Handelsplatz kostet"));

        amount.setId("etf-amount");
        amount.setAccessibleText("Betrag in Euro");
        amount.setText(typed(bench.files().settings().budget()));
        amount.setPrefColumnCount(6);
        amount.setMinHeight(Ui.CONTROL_HEIGHT);
        amount.setPrefHeight(Ui.CONTROL_HEIGHT);
        amount.setMaxHeight(Ui.CONTROL_HEIGHT);
        amount.setAlignment(Pos.CENTER_RIGHT);
        amount.setTooltip(new Tooltip("So viel soll der Kauf zusammen mit seinen Kosten höchstens kosten."));
        amount.textProperty().addListener((observable, before, now) -> typing.playFromStart());
        typing.setOnFinished(event -> takeAmount());
        amount.setOnAction(event -> takeAmount());
        amount.focusedProperty().addListener((observable, before, focused) -> {
            if (focused) return;
            takeAmount();
            amount.setText(typed(bench.files().settings().budget()));
            typing.stop();
        });

        columns = columns();
        table.setId("etf-venues");
        table.setAccessibleText("Kaufkosten je Handelsplatz");
        table.getStyleClass().add("fund-venues");
        table.setPlaceholder(empty);
        table.setFixedCellSize(ROW);
        table.setRowFactory(view -> row());
        ListPick.in(table, workspace, row -> instrument().map(instrument -> InstrumentTransfer.of(instrument, row.listing())).orElse(null));
        height();

        IconButton more = new IconButton(Icons.MORE, "Eigene Kosten, Gewinnziele und ETF-Aktionen");
        AdvisorMay.open(more, this::commands);
        more.setOnAction(event -> {
            ContextMenu menu = new ContextMenu();
            menu.getItems().setAll(commands());
            menu.show(more, Side.BOTTOM, 0, 2);
        });
        Label name = new Label("Betrag"), euro = new Label("€");
        for (Label label : List.of(name, euro)) label.getStyleClass().add("caption");
        name.setLabelFor(amount);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(6, name, amount, euro, gap, more);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(4, bar, table);
        content.setPadding(new Insets(4, 0, 4, 0));
        setContent(content);

        again.setCycleCount(Animation.INDEFINITE);
        expandedProperty().addListener((observable, before, open) -> {
            if (open) {
                read();
                again.playFromStart();
            } else {
                version++;
                again.stop();
            }
        });
        show(null);
    }

    /** The user wants another chart, for the fund at this venue alone. */
    void onOwnChart(BiConsumer<Instrument, Listing> listener) {
        onOwnChart = listener;
    }

    private Optional<Instrument> instrument() {
        return Optional.ofNullable(product).flatMap(EtfProduct::instrument);
    }

    TableView<Variant> table() {
        return table;
    }

    TextField amount() {
        return amount;
    }

    // ── What is shown ───────────────────────────────────────────

    /** @param next null for none */
    void show(Fund next) {
        boolean other = fund == null || next == null || !fund.isin().equals(next.isin());
        fund = next;
        setVisible(next != null);
        setManaged(next != null);
        setText(next == null ? "Kaufkosten" : "Kaufkosten: " + next.about().shortName());
        if (!other) return;
        version++;
        product = null;
        table.getItems().clear();
        height();
        read();
    }

    /** Reads the quotes again, e.g. because the connection is back. */
    void read() {
        if (closed || fund == null || !isExpanded()) return;
        if (!online.getAsBoolean()) {
            if (table.getItems().isEmpty()) {
                empty.show(Icons.PLUG, "Nach der Anmeldung stehen hier die Kurse.")
                        .action("Anmelden", context == null || context.connection() == null ? null : () -> context.connection().connect());
            }
            return;
        }
        if (table.getItems().isEmpty()) empty.loading("Kurse werden gelesen …").action(null, null);
        Fund asked = fund;
        EtfProduct known = product;
        long request = ++version;
        later(() -> {
            try {
                EtfProduct found = known != null ? known : desk.product(asked).orElse(null);
                if (found == null) tell(request, () -> empty.show(Icons.SEARCH, "comdirect handelt diesen ETF nicht.").action(null, null));
                else purchases.read(found, bench.plan(), rows -> tell(request, () -> show(found, rows)), () -> request == version && !closed);
            } catch (RuntimeException failure) {
                tell(request, () -> empty.show(null, "Die Kurse sind gerade nicht zu bekommen.").reason(failure.getMessage()).action("Noch einmal", this::read));
            }
        });
    }

    /** Prices the quotes that are there with another plan. */
    private void price() {
        if (product == null || table.getItems().isEmpty()) {
            read();
            return;
        }
        EtfProduct found = product;
        List<Variant> quotes = List.copyOf(table.getItems());
        long request = ++version;
        later(() -> purchases.price(found, quotes, bench.plan(), rows -> tell(request, () -> show(found, rows)), () -> request == version && !closed));
    }

    private void tell(long request, Runnable shown) {
        Platform.runLater(() -> {
            if (!closed && request == version) shown.run();
        });
    }

    private void later(Runnable task) {
        try {
            context.worker().execute(task);
        } catch (RejectedExecutionException ending) {
            // The program ends.
        }
    }

    private void show(EtfProduct found, List<Variant> rows) {
        product = found;
        best = rows.size() < 2 ? null : PurchaseDesk.best(rows);
        targets();
        Listing selected = chosen();
        table.getItems().setAll(rows);
        // New quotes come every half minute: the order the user chose and the row they look at stay.
        if (!table.getSortOrder().isEmpty()) table.sort();
        table.getItems().stream().filter(row -> selected != null && row.listing().id().equals(selected.id())).findFirst().ifPresent(table.getSelectionModel()::select);
        if (rows.isEmpty()) empty.show(Icons.SEARCH, "comdirect nennt für diesen ETF keinen Handelsplatz.").action(null, null);
        height();
        columns.refresh();
        // A row whose own figures are the same as before does not notice that another venue is the best one now.
        table.refresh();
    }

    /** As high as its rows: what is around it is scrolled, not the table. */
    private void height() {
        double height = table.getItems().isEmpty() ? 110 : 26 + ROW * table.getItems().size() + 2;
        table.setMinHeight(height);
        table.setPrefHeight(height);
        table.setMaxHeight(height);
    }

    // ── What the user plans ─────────────────────────────────────

    private static String typed(String amount) {
        BigDecimal value = EtfText.number(amount);
        return value == null ? "" : EtfText.quantity(value);
    }

    private void takeAmount() {
        typing.stop();
        BigDecimal value = EtfText.number(amount.getText());
        EtfFiles.Settings before = bench.files().settings();
        BigDecimal kept = EtfText.number(before.budget());
        if (value == null || value.signum() <= 0 || kept != null && kept.compareTo(value) == 0) return;
        bench.files().saveSettings(before.withBudget(value.toPlainString()));
        price();
    }

    private List<MenuItem> commands() {
        MenuItem costs = new MenuItem("Kosten und Ziele anpassen …");
        costs.setOnAction(event -> PurchaseDialogs.plan(bench.files().settings()).ifPresent(next -> {
            bench.files().saveSettings(next);
            price();
        }));
        MenuItem special = new MenuItem("ETF-Aktion eintragen …");
        special.setDisable(fund == null);
        special.setOnAction(event -> PurchaseDialogs.special(fund.about(), chosen(), bench).ifPresent(entered -> {
            bench.saveSpecial(entered);
            price();
        }));
        boolean entered = fund != null && bench.files().specials().stream().anyMatch(one -> one.includes(fund.isin()));
        MenuItem remove = new MenuItem("ETF-Aktion entfernen");
        remove.setDisable(!entered);
        remove.setOnAction(event -> {
            bench.removeSpecials(fund.isin());
            price();
        });
        return List.of(costs, special, remove, columns.menu());
    }

    private Listing chosen() {
        Variant selected = table.getSelectionModel().getSelectedItem();
        return selected == null ? null : selected.listing();
    }

    // ── The table ───────────────────────────────────────────────

    private TableRow<Variant> row() {
        TableRow<Variant> row = new TableRow<>() {
            @Override protected void updateItem(Variant item, boolean none) {
                super.updateItem(item, none);
                pseudoClassStateChanged(BEST, !none && item != null && best != null && item.listing().id().equals(best.listing().id()));
            }
        };
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        MenuItem chart = new MenuItem("Im neuen Chart zeigen");
        chart.setOnAction(event -> Optional.ofNullable(row.getItem()).ifPresent(item -> instrument().ifPresent(instrument -> onOwnChart.accept(instrument, item.listing()))));
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> menu.getItems().setAll(chart));
        if (context != null && context.research() != null) {
            InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(row.getItem()).flatMap(item -> instrument()
                    .map(instrument -> new InstrumentActions.Target(instrument, item.listing(), item.ask().orElse(null), PanelKind.ETF_SCREENER, row))));
        }
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        return row;
    }

    private TableColumns columns() {
        TableColumn<Variant, Variant> venue = column("venue-name", "Handelsplatz", row -> row.listing().venue(), row -> row.costs().isEmpty() ? row.note() : "");
        TableColumn<Variant, Variant> bid = column("venue-bid", "Geld", row -> price(row, row.bid()), this::stand);
        TableColumn<Variant, Variant> ask = column("venue-ask", "Brief", row -> price(row, row.ask()), this::stand);
        TableColumn<Variant, Variant> costs = column("venue-costs", "Kaufkosten", this::costs, this::costsMeaning);
        TableColumn<Variant, Variant> even = column("venue-even", "Im Plus ab", row -> of(row, order -> target(row, order.breakEven())),
                row -> row.costs().map(order -> order.breakEven().bid().isEmpty() ? "" : "Zu diesem Geldkurs sind Kauf und Verkauf bezahlt. Steuern sind nicht gerechnet.").orElse(""));
        TableColumn<Variant, Variant> time = column("venue-time", "Zeit", row -> EtfText.time(row.quoteTime(), bench.clock().instant()), row -> "");
        TableColumn<Variant, Variant> pieces = column("venue-pieces", "Stück", row -> of(row, order -> EtfText.quantity(order.quantity())), row -> "");
        TableColumn<Variant, Variant> spread = column("venue-spread", "Spanne", row -> price(row, row.spread()), row -> "");
        TableColumn<Variant, Variant> rest = column("venue-rest", "Restbetrag", row -> of(row, order -> EtfText.money(order.remainingBudget())), row -> "");
        TableColumn<Variant, Variant> sale = column("venue-sale", "Verkaufskosten", row -> of(row, order -> EtfText.fee(order.saleFeeNow())),
                row -> row.costs().map(order -> notes(order.saleFeeNow())).orElse(""));
        TableColumn<Variant, Variant> now = column("venue-now", "Sofort verkauft", row -> of(row, order -> EtfText.money(order.immediateExit())), row -> "");
        table.getColumns().setAll(List.of(venue, bid, ask, costs, even, time, pieces, spread, rest, sale, now));
        return TableColumns.of(table, "etf-venues").always(venue, ask, costs).optional(even, bid, time, pieces, spread, rest, sale, now)
                .numbers(bid, ask, costs, even, time, pieces, spread, rest, sale, now).fills(venue).offAtFirst(spread, rest, sale, now)
                .explain(bid, "Dafür kann man den ETF dort gerade verkaufen.")
                .explain(ask, "Dafür kann man den ETF dort gerade kaufen.")
                .explain(costs, "Was der Kauf für diesen Betrag kostet, zusätzlich zum Kurs.")
                .explain(even, "Auf diesen Geldkurs muss der ETF steigen, bis Kauf und Verkauf bezahlt sind, vor Steuern.")
                .explain(pieces, "So viele ganze Stücke gibt es für den Betrag.")
                .explain(spread, "Abstand zwischen Geld und Brief. Je kleiner, desto günstiger.")
                .explain(rest, "Was vom Betrag übrig bleibt.")
                .explain(now, "Was es bringt oder kostet, den Kauf sofort wieder rückgängig zu machen.")
                .install();
    }

    /** One more column for each result the user wishes for. */
    private void targets() {
        List<BigDecimal> wanted = bench.plan().profitTargets();
        List<String> ids = wanted.stream().map(target -> TARGET + target.toPlainString()).toList();
        table.getColumns().removeIf(column -> column.getId().startsWith(TARGET) && !ids.contains(column.getId()));
        for (BigDecimal target : wanted) {
            String id = TARGET + target.toPlainString();
            if (table.getColumns().stream().anyMatch(column -> column.getId().equals(id))) continue;
            TableColumn<Variant, Variant> column = column(id, "+" + EtfText.quantity(target) + " €", row -> of(row, order -> order.targets().stream()
                    .filter(one -> one.profit().amount().compareTo(target) == 0).findFirst().map(one -> target(row, one)).orElse(EtfText.NONE)),
                    row -> "Zu diesem Geldkurs bleiben nach allen Kosten " + EtfText.quantity(target) + " € übrig, vor Steuern.");
            columns.numbers(column);
            table.getColumns().add(column);
        }
    }

    private static String of(Variant row, Function<EtfCostComparison, String> text) {
        return row.costs().map(text).orElse(EtfText.NONE);
    }

    private static String price(Variant row, Optional<BigDecimal> price) {
        return price.map(value -> price(row, value)).orElse(EtfText.NONE);
    }

    /** The currency only where it is not the euro. */
    private static String price(Variant row, BigDecimal value) {
        String currency = row.listing().currency();
        return EtfText.price(value) + (currency.isBlank() || currency.equals("EUR") ? "" : " " + EtfText.sign(currency));
    }

    /** The price that is needed and how far it is away, e.g. "100,62 (+0,7 %)". */
    private static String target(Variant row, EtfCostComparison.PriceTarget target) {
        return target.bid().map(bid -> price(row, bid) + target.moveFromBid().map(move -> " (" + EtfText.percent(move.setScale(1, RoundingMode.HALF_UP), 1) + ")").orElse(""))
                .orElse(EtfText.NONE);
    }

    private String stand(Variant row) {
        return row.quoteTime().isEmpty() ? "" : "Kurs von " + EtfText.time(row.quoteTime(), bench.clock().instant());
    }

    private String costs(Variant row) {
        EtfCostComparison order = row.costs().orElse(null);
        if (order == null) return EtfText.NONE;
        if (order.quantity().signum() <= 0) return EtfText.NONE;
        boolean open = order.purchaseFee().total().isEmpty();
        return open && purchases.reason(row).isEmpty() ? "…" : EtfText.fee(order.purchaseFee());
    }

    /** What the costs are made of, and who says so. */
    private String costsMeaning(Variant row) {
        EtfCostComparison order = row.costs().orElse(null);
        if (order == null) return row.note();
        if (order.quantity().signum() <= 0) return "Der Betrag reicht nicht für ein ganzes Stück.";
        List<String> lines = new ArrayList<>();
        lines.add(EtfText.quantity(order.quantity()) + " Stück kosten " + EtfText.money(order.purchaseVolume())
                + order.purchaseFee().total().map(fee -> ", dazu " + EtfText.fee(order.purchaseFee()) + " Kosten").orElse("") + ".");
        if (order.purchaseFee().total().isEmpty()) lines.add(purchases.reason(row));
        else lines.add(notes(order.purchaseFee()));
        if (order.purchasePromotion().special().isPresent()) lines.add(order.purchasePromotion().summary() + ".");
        order.findings().stream().filter(finding -> finding.code().equals(com.aresstack.aitrader.analysis.research.etf.EtfTradeCosts.PREVIEW_DEVIATION))
                .map(Finding::message).forEach(lines::add);
        return String.join("\n", lines.stream().filter(line -> !line.isBlank()).distinct().toList());
    }

    private static String notes(FeeQuote fee) {
        List<String> notes = new ArrayList<>(fee.notes().stream().map(Finding::message).toList());
        if (fee.total().isPresent() && !fee.complete()) notes.add("Dazu kann kommen, was der Handelsplatz nimmt; die Preisliste nennt es nicht.");
        return String.join("\n", notes);
    }

    private static TableColumn<Variant, Variant> column(String id, String title, Function<Variant, String> text, Function<Variant, String> tip) {
        TableColumn<Variant, Variant> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        // The venues stand in the broker's order; the best one is bold.
        column.setSortable(false);
        column.setComparator(Comparator.comparing(text));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Variant row, boolean none) {
                super.updateItem(row, none);
                setText(none || row == null ? null : text.apply(row));
                String more = none || row == null ? "" : tip.apply(row);
                setTooltip(more.isBlank() ? null : wide(more));
            }
        });
        return column;
    }

    private static Tooltip wide(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }

    @Override public void close() {
        closed = true;
        again.stop();
        typing.stop();
    }
}
