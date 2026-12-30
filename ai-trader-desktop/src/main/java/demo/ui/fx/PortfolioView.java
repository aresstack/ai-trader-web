package demo.ui.fx;

import com.aresstack.aitrader.application.currency.DepotCurrency;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.PriceStatus;
import com.aresstack.aitrader.domain.PositionValuation.ValueSource;
import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.practice.PracticeReport;
import demo.ui.fx.account.AccountChooser;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.PositionValuationModel;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeDialogs;
import demo.ui.fx.practice.PracticeStrip;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Depot of the account chosen here or in the status bar: positions with instrument, quantity,
 * cost, current price, position value and unrealised profit; cash separately per currency.
 */
public final class PortfolioView extends BorderPane implements AutoCloseable {
    /** Navigation targets for a position; the instrument may still be unresolved. */
    public record Actions(Consumer<PositionValuation> openChart, Consumer<PositionValuation> openNews,
                          Consumer<PositionValuation> addToWatchlist, Consumer<PositionValuation> prepareOrder,
                          Consumer<PositionValuation> prepareSale) {
        public static Actions none() {
            Consumer<PositionValuation> ignore = value -> { };
            return new Actions(ignore, ignore, ignore, ignore, ignore);
        }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private final AccountOverviewController overview;
    private final PositionValuationModel valuation;
    private final boolean ownsValuation;
    private final Actions actions;
    private final AccountChooser accounts;
    private final TableView<PositionValuation> positions = new TableView<PositionValuation>();
    private final Label netValue = new Label("Positionswert: –");
    private final Label cash = new Label("Verfügbares Guthaben: –");
    private final Label profit = new Label("");
    private final Label quality = new Label("");
    private final Label status = new Label();
    private final javafx.scene.layout.FlowPane values;
    private final IconButton options = new IconButton(Icons.MORE, "Übungskonto: neu, umbenennen, neu beginnen, Gebühren, Buchungen");
    private final PracticeStrip strip = new PracticeStrip();
    private PracticeDesk practice;
    /** Stop and target of the practice positions by instrument, read once for all rows. */
    private java.util.Map<String, PracticePosition> exits = java.util.Map.of();
    private TableColumns columns;
    private TableColumn<PositionValuation, String> exitColumn;
    /** What the exchange rates made of the results; null while nobody has attached it. */
    private DepotCurrency currencies;
    private Subscription currencyNews = () -> { };
    private TableColumn<PositionValuation, String> currencyColumn;
    private boolean foreign;
    private final Tooltip currencySum = new Tooltip();
    private final ListChangeListener<PositionValuation> rowsListener = change -> updateCurrency();
    private final ListChangeListener<AccountCash> cashListener = change -> updateCash();
    private final javafx.beans.value.ChangeListener<AccountId> selectedListener =
            (observable, oldValue, value) -> accountChanged();
    private final javafx.beans.value.ChangeListener<PracticeReport> reportListener =
            (observable, oldValue, value) -> showReport(value);
    private final javafx.beans.value.ChangeListener<AccountPortfolio> portfolioListener =
            (observable, oldValue, value) -> updatePortfolio(value);
    private final javafx.beans.value.ChangeListener<PortfolioSummary> summaryListener =
            (observable, oldValue, value) -> updateSummary(value);

    /** Broker values only, without quotes or navigation. */
    public PortfolioView(AccountOverviewController overview) {
        this(overview, new PositionValuationModel(overview), true, Actions.none());
    }

    public PortfolioView(AccountOverviewController overview, PositionValuationModel valuation, Actions actions) {
        this(overview, valuation, false, actions);
    }

    private PortfolioView(AccountOverviewController overview, PositionValuationModel valuation,
                          boolean ownsValuation, Actions actions) {
        this.overview = overview;
        this.valuation = valuation;
        this.ownsValuation = ownsValuation;
        this.actions = actions == null ? Actions.none() : actions;
        setPadding(new Insets(10));
        accounts = new AccountChooser(overview, "portfolio-accounts");
        accounts.setPrefWidth(240);
        netValue.setId("portfolio-net-value");
        cash.setId("portfolio-cash");
        profit.setId("portfolio-profit");
        quality.setId("portfolio-quality");
        quality.getStyleClass().add("caption");
        status.setId("portfolio-status");
        positions.setId("portfolio-positions");
        Button refresh = AdvisorMay.press(new IconButton(Icons.REFRESH, "Depot aktualisieren"));
        refresh.setOnAction(event -> overview.refreshAccounts());
        options.setId("portfolio-options");
        options.setVisible(false);
        options.managedProperty().bind(options.visibleProperty());
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(accounts, refresh, options).grow(accounts);
        // Wraps onto several lines in a narrow tool window instead of truncating the amounts.
        values = new javafx.scene.layout.FlowPane(20, 2, netValue, profit, cash);
        values.setPadding(new javafx.geometry.Insets(2, 6, 4, 6));
        values.managedProperty().bind(values.visibleProperty());
        for (Label label : List.of(quality, status)) label.managedProperty().bind(label.textProperty().isNotEmpty());
        setTop(new VBox(2, top, values, strip));
        configureColumns();
        showPlaceholder(null);
        // The model's rows are read-only; sorting happens on a projection bound to the table.
        javafx.collections.transformation.SortedList<PositionValuation> sorted =
                new javafx.collections.transformation.SortedList<PositionValuation>(valuation.rows());
        sorted.comparatorProperty().bind(positions.comparatorProperty());
        positions.setItems(sorted);
        positions.setRowFactory(table -> row());
        // A position goes into any instrument-bound window by drag-and-drop.
        demo.ui.fx.dnd.InstrumentDrag.source(positions, () -> java.util.Optional.ofNullable(
                positions.getSelectionModel().getSelectedItem()).map(PortfolioView::transfer));
        setCenter(positions);
        setBottom(new VBox(2, quality, status));
        status.textProperty().bind(overview.statusProperty());
        overview.cash().addListener(cashListener);
        overview.selectedProperty().addListener(selectedListener);
        overview.portfolioProperty().addListener(portfolioListener);
        valuation.summaryProperty().addListener(summaryListener);
        accountChanged();
        updatePortfolio(overview.portfolioProperty().get());
        updateSummary(valuation.summaryProperty().get());
        updateCash();
    }

    /** Show the practice accounts with their results and let the user look after them here. */
    public void attachPractice(PracticeDesk desk) {
        if (practice != null || desk == null) return;
        practice = desk;
        PracticeDialogs dialogs = new PracticeDialogs(desk.broker(), overview, () -> getScene() == null ? null : getScene().getWindow());
        ContextMenu menu = new ContextMenu();
        options.setOnAction(event -> {
            menu.getItems().setAll(dialogs.menu());
            menu.show(options, javafx.geometry.Side.BOTTOM, 0, 0);
        });
        AdvisorMay.open(options, dialogs::menu);
        options.setVisible(true);
        desk.reportProperty().addListener(reportListener);
        accountChanged();
    }

    /** Show how much of each result the exchange rate made, e.g. the dollar behind a US share. */
    public void attachCurrency(DepotCurrency service) {
        if (currencies != null || service == null) return;
        currencies = service;
        // Rates, underlyings and purchase days may arrive after the positions.
        currencyNews = service.onChange(() -> javafx.application.Platform.runLater(() -> {
            updateCurrency();
            positions.refresh();
        }));
        valuation.rows().addListener(rowsListener);
        updateCurrency();
        positions.refresh();
    }

    /** The column is there while a position depends on another currency; the sum stands behind the whole result. */
    private void updateCurrency() {
        AccountId account = overview.selectedProperty().get();
        boolean now = valuation.rows().stream().anyMatch(row -> currencies.of(account, row).concerned());
        if (now != foreign) columns.show(currencyColumn, now);
        foreign = now;
        String sum = now ? currencies.sum(account, valuation.rows()).map(PortfolioView::currencySum).orElse("") : "";
        strip.currency(sum);
        currencySum.setText(sum);
        profit.setTooltip(sum.isEmpty() ? null : currencySum);
    }

    private static String currencySum(DepotCurrency.Sum sum) {
        String part = "Davon hat der Wechselkurs " + CurrencyNotes.signed(sum.exchange()) + " ausgemacht.";
        return sum.open() == 0 ? part : part + (sum.open() == 1 ? " Ein Wert" : " " + sum.open() + " Werte") + " in fremder Währung "
                + (sum.open() == 1 ? "ist" : "sind") + " darin nicht enthalten.";
    }

    private DepotCurrency.Share share(PositionValuation row) {
        return currencies == null ? null : currencies.of(overview.selectedProperty().get(), row);
    }

    private String currencyPart(PositionValuation row) {
        DepotCurrency.Share share = share(row);
        return share == null || share.effect().isEmpty() ? "–" : signed(share.effect().get().exchange().toCents().amount());
    }

    /** What the row's tooltip says about the exchange rate; empty for a position without another currency. */
    private List<String> currencyNote(PositionValuation row) {
        DepotCurrency.Share share = share(row);
        if (share == null || share.effect().isEmpty()) return share == null || share.missing().isEmpty() ? List.of() : List.of("Währung: " + share.missing());
        CurrencyEffect effect = share.effect().get();
        return List.of(CurrencyNotes.effect(effect.price(), effect.exchange(), effect.foreign()).message(),
                CurrencyNotes.name(effect.foreign()) + " seit dem Kauf: " + percent(effect.changePercent()));
    }

    private boolean practising() {
        return practice != null && overview.practising();
    }

    private void accountChanged() {
        boolean practising = practising();
        values.setVisible(!practising);
        columns.show(exitColumn, practising);
        showReport(practising ? practice.reportProperty().get() : null);
        updatePortfolio(overview.portfolioProperty().get());
        updateSummary(valuation.summaryProperty().get());
    }

    private void showReport(PracticeReport report) {
        boolean practising = practising();
        if (practice != null) strip.show(practising ? report : null, practice.broker().now());
        java.util.Map<String, PracticePosition> found = new java.util.HashMap<>();
        if (practising && report != null) practice.broker().positions(report.account()).forEach(position -> found.put(position.instrument().id(), position));
        boolean changed = !found.equals(exits);
        exits = found;
        if (changed) positions.refresh();
    }

    /** Where a practice position is to be sold again, e.g. "110,00 / 140,00"; a dash for what is open. */
    private String exit(PositionValuation row) {
        PracticePosition position = exits.get(row.position().instrumentId());
        if (position == null || position.stop() == null && position.target() == null) return "–";
        return price(position.stop()) + " / " + price(position.target());
    }

    /** Why there are no rows, and what to do about it. */
    private void showPlaceholder(AccountPortfolio portfolio) {
        if (portfolio == null) {
            positions.setPlaceholder(new EmptyState(Icons.BRIEFCASE, overview.selectedProperty().get() == null && overview.accounts().isEmpty()
                    ? "Bitte mit dem Broker verbinden." : overview.selectedProperty().get() == null ? "Kein Depot ausgewählt." : "Noch keine Depotdaten geladen."));
        } else if (practising()) {
            positions.setPlaceholder(new EmptyState(Icons.BRIEFCASE, "Noch nichts gekauft.")
                    .reason("Rechtsklick auf ein Wertpapier, dann „Im Übungskonto kaufen“."));
        } else {
            positions.setPlaceholder(new EmptyState(Icons.BRIEFCASE, "Keine Positionen im Depot."));
        }
    }

    /** CSV export and print of the positions as shown, for the panel's options menu. */
    public List<javafx.scene.control.MenuItem> exportOptions() {
        return demo.ui.fx.export.ExportActions.table(positions, () -> {
            AccountId account = accounts.getValue();
            return account == null ? "Depot" : "Depot " + demo.ui.fx.account.AccountDisplay.identifier(account);
        });
    }

    private void configureColumns() {
        TableColumn<PositionValuation, String> name = column("Instrument", PositionValuation::displayName, 180);
        TableColumn<PositionValuation, String> wkn = column("WKN", value -> instrumentText(value, Instrument::wkn), 70);
        TableColumn<PositionValuation, String> isin = column("ISIN", value -> instrumentText(value, Instrument::isin), 110);
        TableColumn<PositionValuation, String> quantity = numeric("Menge", value -> quantity(value.position().quantity()));
        TableColumn<PositionValuation, String> averageCost = numeric("Einstand", value -> price(value.position().averageCost()));
        TableColumn<PositionValuation, String> costBasis = numeric("Einstandswert", value -> amount(value.costBasis()));
        TableColumn<PositionValuation, String> last = numeric("Kurs", PortfolioView::lastPrice);
        last.setCellFactory(ignored -> priceCell());
        TableColumn<PositionValuation, String> time = column("Kurszeit",
                value -> value.priceTime() == null ? "–" : TIME.format(value.priceTime()), 100);
        TableColumn<PositionValuation, String> value = numeric("Wert", PortfolioView::positionValue);
        value.setCellFactory(ignored -> valueCell());
        // Which price the broker's value corresponds to, read from the figures (see ValuationNote).
        TableColumn<PositionValuation, String> basis = numeric("Bewertet zu", demo.ui.fx.account.AmountText::basis);
        basis.setPrefWidth(120);
        TableColumn<PositionValuation, String> profitColumn = numeric("G/V", row -> signed(row.unrealisedProfit()));
        profitColumn.setCellFactory(ignored -> profitCell(PositionValuation::unrealisedProfit));
        TableColumn<PositionValuation, String> percent = numeric("G/V %", row -> percent(row.unrealisedProfitPercent()));
        percent.setCellFactory(ignored -> profitCell(PositionValuation::unrealisedProfitPercent));
        TableColumn<PositionValuation, String> currency = column("Währung", row -> text(row.currency()), 60);
        exitColumn = numeric("Stopp / Ziel", this::exit);
        currencyColumn = numeric("davon Währung", this::currencyPart);
        positions.getColumns().addAll(List.of(name, wkn, isin, quantity, averageCost, costBasis, last, time,
                value, basis, profitColumn, percent, currencyColumn, exitColumn, currency));
        // A narrow tool window keeps name, value and result; the rest returns with room.
        columns = TableColumns.of(positions, "depot").always(value, percent).fills(name)
                .optional(profitColumn, quantity, last, exitColumn, currencyColumn, averageCost, time, costBasis, basis, wkn, isin, currency)
                .numbers(quantity, averageCost, costBasis, last, value, basis, profitColumn, percent, currencyColumn, exitColumn)
                .explain(averageCost, "Preis je Stück beim Kauf. Im Übungskonto sind die Gebühren des Kaufs enthalten.")
                .explain(basis, "Welchem Kurs der Wert der Bank entspricht.")
                .explain(currencyColumn, "Teil von Gewinn oder Verlust, den der Wechselkurs gemacht hat, etwa der Dollar bei US-Aktien. Den Rest hat der Kurs gemacht.")
                .explain(exitColumn, "Preise, zu denen offene Verkaufsorders die Position beenden.");
        columns.show(exitColumn, false);
        columns.show(currencyColumn, false);
        columns.install();
    }

    private Consumer<PositionValuation> onTradePlan;

    /** Open the trade plan that belongs to a position; the plan shows exit, fees and remainder. */
    public void setOnTradePlan(Consumer<PositionValuation> handler) {
        onTradePlan = handler;
    }

    private TableRow<PositionValuation> row() {
        TableRow<PositionValuation> row = new TableRow<PositionValuation>();
        MenuItem watchlist = menuItem("Zur Watchlist hinzufügen", () -> run(actions.addToWatchlist(), row.getItem()));
        MenuItem sale = menuItem("Verkauf vorbereiten (Positionsmenge)", () -> run(actions.prepareSale(), row.getItem()));
        ContextMenu menu = new ContextMenu(
                menuItem("Chart öffnen", () -> run(actions.openChart(), row.getItem())),
                menuItem("Nachrichten anzeigen", () -> run(actions.openNews(), row.getItem())),
                watchlist,
                new SeparatorMenuItem(),
                menuItem("Order vorbereiten", () -> run(actions.prepareOrder(), row.getItem())),
                sale,
                menuItem("Handelsplan öffnen", () -> {
                    if (onTradePlan != null) run(onTradePlan, row.getItem());
                }),
                new SeparatorMenuItem(),
                menuItem("Kennung kopieren", () -> copy(row.getItem().position().instrumentId())));
        menu.setOnShowing(event -> {
            PositionValuation item = row.getItem();
            watchlist.setDisable(item == null || item.listing() == null);
            sale.setDisable(item == null || item.position().quantity() == null
                    || item.position().quantity().signum() <= 0);
        });
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        row.itemProperty().addListener((observable, oldValue, item) ->
                row.setTooltip(item == null ? null : new Tooltip(details(item))));
        row.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !row.isEmpty()) {
                run(actions.openChart(), row.getItem());
            }
        });
        return row;
    }

    private String details(PositionValuation item) {
        List<String> lines = new ArrayList<String>();
        lines.add(item.instrumentIfKnown().map(InstrumentText::details)
                .orElse(item.displayName() + "\nInstrumentdetails nicht verfügbar."));
        if (item.listing() != null) lines.add("Kurs von: " + InstrumentText.listing(item.listing()));
        if (!item.priceQuality().isBlank()) lines.add("Kursqualität: " + item.priceQuality());
        lines.add(priceStatus(item));
        if (item.bid() != null || item.ask() != null) {
            lines.add("Geld " + price(item.bid()) + " · Brief " + price(item.ask()));
        }
        if (item.basis() != null) {
            lines.add("Brokerwert je Stück: " + demo.ui.fx.account.AmountText.basis(item)
                    + (item.basis().matches().isEmpty() ? " (passt zu keinem Kurs dieser Notierung)" : ""));
        }
        if (item.valueSource() == ValueSource.CALCULATED) {
            lines.add("Positionswert berechnet (Menge × Kurs × Preisfaktor), kein Brokerwert."
                    + (item.priceCurrency().equalsIgnoreCase(item.currency()) ? "" : " In " + item.currency() + " umgerechnet."));
        }
        lines.addAll(currencyNote(item));
        return String.join("\n", lines);
    }

    private static String priceStatus(PositionValuation item) {
        return switch (item.priceStatus()) {
            case CURRENT -> "Kurs aktuell";
            case STALE -> "Kurs veraltet";
            case MISSING -> "Kein Kurs verfügbar";
        };
    }

    private TableCell<PositionValuation, String> priceCell() {
        return new TableCell<PositionValuation, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("muted");
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                if (row != null && row.priceStatus() != PriceStatus.CURRENT) getStyleClass().add("muted");
            }
        };
    }

    private TableCell<PositionValuation, String> valueCell() {
        return new TableCell<PositionValuation, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("muted");
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                if (row != null && row.valueSource() == ValueSource.CALCULATED) getStyleClass().add("muted");
            }
        };
    }

    private TableCell<PositionValuation, String> profitCell(Function<PositionValuation, BigDecimal> sign) {
        return new TableCell<PositionValuation, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("price-up", "price-down");
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                BigDecimal value = row == null ? null : sign.apply(row);
                if (value != null && value.signum() != 0) getStyleClass().add(value.signum() > 0 ? "price-up" : "price-down");
            }
        };
    }

    private static TableColumn<PositionValuation, String> column(String title, Function<PositionValuation, String> value,
                                                                 double width) {
        TableColumn<PositionValuation, String> column = new TableColumn<PositionValuation, String>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private static TableColumn<PositionValuation, String> numeric(String title, Function<PositionValuation, String> value) {
        TableColumn<PositionValuation, String> column = column(title, value, 90);
        column.setSortable(false);
        return column;
    }

    private void updatePortfolio(AccountPortfolio value) {
        showPlaceholder(value);
        if (value == null) {
            netValue.setText("Positionswert: –");
            return;
        }
        netValue.setText("Positionswert: " + amount(value.netValue()) + " " + text(value.currency()));
    }

    private void updateSummary(PortfolioSummary summary) {
        if (summary == null || summary.positionCount() == 0) {
            profit.setText("");
            quality.setText("");
            return;
        }
        String currency = " " + text(summary.currency());
        if (summary.unrealisedProfit().isPresent()) {
            profit.setText("Unrealisierte G/V: " + signed(summary.unrealisedProfit().get()) + currency
                    + summary.unrealisedProfitPercent().map(p -> " (" + percent(p) + ")").orElse(""));
        } else {
            profit.setText("Unrealisierte G/V: unvollständig, " + summary.missingProfit() + " von "
                    + summary.positionCount() + " Positionen ohne Einstand oder Wert");
        }
        List<String> notes = new ArrayList<String>();
        if (!valuation.hasMarketData()) notes.add("ohne Kursversorgung");
        if (summary.missingPrices() > 0) notes.add(summary.missingPrices() + " ohne Kurs");
        if (summary.stalePrices() > 0) notes.add(summary.stalePrices() + " mit veraltetem Kurs");
        if (summary.calculatedValues() > 0) notes.add(summary.calculatedValues() + " Positionswert(e) berechnet, nicht vom Broker");
        // The practice account says itself how old its prices are.
        quality.setText(practising() ? "" : notes.isEmpty() ? "Alle Kurse aktuell." : "Datenqualität: " + String.join(" · ", notes));
    }

    private void updateCash() {
        List<String> formatted = new ArrayList<String>();
        for (AccountCash value : overview.cash()) {
            formatted.add(amount(value.amount()) + " " + text(value.currency()));
        }
        cash.setText("Verfügbares Guthaben: " + (formatted.isEmpty() ? "–" : String.join(" · ", formatted)));
    }

    private static String instrumentText(PositionValuation value, Function<Instrument, String> field) {
        return value.instrumentIfKnown().map(field).map(PortfolioView::text).orElse("–");
    }

    private static String lastPrice(PositionValuation value) {
        if (value.lastPrice() == null) return "–";
        String currency = value.priceCurrency();
        return price(value.lastPrice()) + (currency.isBlank() ? "" : " " + currency);
    }

    private static String positionValue(PositionValuation value) {
        if (value.marketValue() == null) return "–";
        return (value.valueSource() == ValueSource.CALCULATED ? "≈ " : "") + amount(value.marketValue());
    }

    static String amount(BigDecimal value) {
        return demo.ui.fx.account.AmountText.amount(value);
    }

    static String price(BigDecimal value) {
        return value == null ? "–" : new DecimalFormat("#,##0.00##", GERMAN).format(value);
    }

    static String quantity(BigDecimal value) {
        return value == null ? "–" : new DecimalFormat("#,##0.######", GERMAN).format(value);
    }

    static String signed(BigDecimal value) {
        return value == null ? "–" : new DecimalFormat("+#,##0.00;-#,##0.00", GERMAN).format(value);
    }

    static String percent(BigDecimal value) {
        return value == null ? "–" : new DecimalFormat("+#,##0.00;-#,##0.00", GERMAN).format(value) + " %";
    }

    private static String text(String value) { return value == null || value.isEmpty() ? "–" : value; }

    private static MenuItem menuItem(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static void run(Consumer<PositionValuation> action, PositionValuation value) {
        if (value != null) action.accept(value);
    }

    private static void copy(String text) {
        if (text == null) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    @Override public void close() {
        status.textProperty().unbind();
        accounts.close();
        if (practice != null) practice.reportProperty().removeListener(reportListener);
        overview.cash().removeListener(cashListener);
        overview.selectedProperty().removeListener(selectedListener);
        overview.portfolioProperty().removeListener(portfolioListener);
        valuation.summaryProperty().removeListener(summaryListener);
        valuation.rows().removeListener(rowsListener);
        currencyNews.close();
        if (ownsValuation) valuation.close();
    }

    static demo.ui.fx.dnd.InstrumentTransfer transfer(PositionValuation position) {
        if (position.instrument() != null) {
            com.aresstack.aitrader.domain.Listing listing = position.listing() != null && position.listing().instrumentId().equals(position.instrument().id())
                    ? position.listing() : null;
            return demo.ui.fx.dnd.InstrumentTransfer.of(position.instrument(), listing);
        }
        return demo.ui.fx.dnd.InstrumentTransfer.byId(position.position().instrumentId(), position.displayName());
    }
}
