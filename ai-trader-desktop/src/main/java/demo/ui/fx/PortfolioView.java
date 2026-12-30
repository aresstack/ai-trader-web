package demo.ui.fx;

import com.aresstack.aitrader.application.currency.DepotCurrency;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.PriceStatus;
import com.aresstack.aitrader.domain.PositionValuation.ValueSource;
import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.account.AccountChooser;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.NamedAmount;
import demo.ui.fx.account.PositionValuationModel;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeDialogs;
import demo.ui.fx.practice.PracticeStrip;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentColumns;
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
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Depot of the account chosen here or in the status bar: positions with instrument, quantity,
 * cost, current price, position value and unrealised profit; cash separately per currency.
 */
public final class PortfolioView extends BorderPane implements AutoCloseable {
    /** Navigation targets for a position; the instrument may still be unresolved. */
    public record Actions(Consumer<PositionValuation> openChart, Consumer<PositionValuation> openNews,
                          Consumer<PositionValuation> prepareOrder, Consumer<PositionValuation> prepareSale) {
        public static Actions none() {
            Consumer<PositionValuation> ignore = value -> { };
            return new Actions(ignore, ignore, ignore, ignore);
        }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    /** Below this height the rows need the room more than what is said about one of them. */
    private static final double ROOM_FOR_PRODUCT = 420;

    private final AccountOverviewController overview;
    private final PositionValuationModel valuation;
    private final boolean ownsValuation;
    private final Actions actions;
    private final AccountChooser accounts;
    private final TableView<PositionValuation> positions = new TableView<PositionValuation>();
    private final NamedAmount netValue = new NamedAmount("Positionswert", "portfolio-net-value", "Was die Positionen nach Angabe der Bank wert sind.");
    private final NamedAmount profit = new NamedAmount("Offen", "portfolio-profit", "Gewinn oder Verlust der Werte, die noch im Depot sind.");
    private final NamedAmount cash = new NamedAmount("Guthaben", "portfolio-cash", "Geld, das für Käufe frei ist.");
    private final Label quality = new Label("");
    private final Label status = new Label();
    private final javafx.scene.layout.FlowPane values;
    private final IconButton options = new IconButton(Icons.MORE, "Übungskonto: neu, umbenennen, neu beginnen, Gebühren, Buchungen");
    private final PracticeStrip strip = new PracticeStrip();
    private final VBox productBox = new VBox();
    private ProductView product;
    private PracticeDesk practice;
    /** Stop and target of the practice positions by instrument, read once for all rows. */
    private java.util.Map<String, PracticePosition> exits = java.util.Map.of();
    private final InstrumentColumns<PositionValuation> instruments =
            new InstrumentColumns<>(PositionValuation::instrumentIfKnown, PositionValuation::displayName, () -> links());
    private TableColumns columns;
    private TableColumn<PositionValuation, String> exitColumn;
    /** What the exchange rates made of the results; null while nobody has attached it. */
    private DepotCurrency currencies;
    private Subscription currencyNews = () -> { };
    private TableColumn<PositionValuation, String> currencyColumn;
    private boolean foreign;
    private String currencySum = "";
    private final ListChangeListener<PositionValuation> currencyListener = change -> updateCurrency();
    /** The instrument of the position the user has picked; it stays picked while the prices run. */
    private String picked;
    private boolean exchanging;
    private Consumer<PositionValuation> onPosition = position -> { };
    private final ListChangeListener<PositionValuation> exchangeBegins = change -> exchanging = true;
    private final ListChangeListener<PositionValuation> exchangeEnds = change -> keepPicked();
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
        values = new javafx.scene.layout.FlowPane(16, 4, netValue, profit, cash);
        values.getStyleClass().add("practice-strip");
        values.setPadding(new javafx.geometry.Insets(4, 6, 6, 6));
        values.managedProperty().bind(values.visibleProperty());
        for (Label label : List.of(quality, status)) label.managedProperty().bind(label.textProperty().isNotEmpty());
        setTop(new VBox(2, top, values, strip));
        configureColumns();
        showPlaceholder(null);
        // Every price exchanges the rows. What the table selects by itself meanwhile is no choice of the user.
        valuation.rows().addListener(exchangeBegins);
        // The model's rows are read-only; sorting happens on a projection bound to the table.
        javafx.collections.transformation.SortedList<PositionValuation> sorted =
                new javafx.collections.transformation.SortedList<PositionValuation>(valuation.rows());
        sorted.comparatorProperty().bind(positions.comparatorProperty());
        positions.setItems(sorted);
        valuation.rows().addListener(exchangeEnds);
        positions.getSelectionModel().selectedItemProperty().addListener((observable, before, position) -> pick(position, false));
        positions.setRowFactory(table -> row());
        // A position goes into any instrument-bound window by drag-and-drop.
        demo.ui.fx.dnd.InstrumentDrag.source(positions, () -> java.util.Optional.ofNullable(
                positions.getSelectionModel().getSelectedItem()).map(PortfolioView::transfer));
        setCenter(positions);
        productBox.setVisible(false);
        productBox.managedProperty().bind(productBox.visibleProperty());
        setBottom(new VBox(2, productBox, quality, status));
        javafx.beans.value.ChangeListener<Number> size = (observable, before, now) -> javafx.application.Platform.runLater(this::fit);
        widthProperty().addListener(size);
        heightProperty().addListener(size);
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

    /** Say below the positions how the picked warrant, knock-out or certificate stands; this view closes it. */
    public void attachProduct(ProductView view) {
        product = view;
        view.setPadding(new Insets(8, 6, 4, 6));
        productBox.getChildren().setAll(view);
        fit();
    }

    /** Told whenever the user picks a position, e.g. to show it in the chart beside the depot. */
    public void setOnPosition(Consumer<PositionValuation> handler) {
        onPosition = handler == null ? position -> { } : handler;
    }

    /** @param again whether the same position counts once more, e.g. because the user clicked on it again */
    private void pick(PositionValuation position, boolean again) {
        if (exchanging || position == null || position.position().instrumentId() == null) return;
        String instrument = position.position().instrumentId();
        if (instrument.equals(picked) && !again) return;
        picked = instrument;
        showProduct(position);
        onPosition.accept(position);
    }

    private void keepPicked() {
        try {
            if (picked == null) return;
            PositionValuation now = null;
            for (PositionValuation row : positions.getItems()) {
                if (picked.equals(row.position().instrumentId())) now = row;
            }
            if (now == null) picked = null;
            if (now == null) positions.getSelectionModel().clearSelection();
            else if (positions.getSelectionModel().getSelectedItem() != now) positions.getSelectionModel().clearAndSelect(positions.getItems().indexOf(now));
            showProduct(now);
        } finally {
            exchanging = false;
        }
    }

    private void showProduct(PositionValuation position) {
        if (product != null) product.show(position == null ? null : position.instrument());
    }

    /** A low window leaves its room to the positions, a wide one gives some to the course of the account. */
    private void fit() {
        strip.fit(getWidth(), getHeight());
        productBox.setVisible(product != null && getHeight() >= ROOM_FOR_PRODUCT);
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
        valuation.rows().addListener(currencyListener);
        updateCurrency();
        positions.refresh();
    }

    /** The column is there while a position depends on another currency; the sum stands behind the whole result. */
    private void updateCurrency() {
        AccountId account = overview.selectedProperty().get();
        boolean now = valuation.rows().stream().anyMatch(row -> currencies.of(account, row).concerned());
        if (now != foreign) columns.show(currencyColumn, now);
        foreign = now;
        currencySum = now ? currencies.sum(account, valuation.rows()).map(PortfolioView::describe).orElse("") : "";
        strip.currency(currencySum);
        PortfolioSummary summary = valuation.summaryProperty().get();
        if (summary != null && summary.unrealisedProfit().isPresent()) profit.note(currencySum);
    }

    private static String describe(DepotCurrency.Sum sum) {
        String part = "Davon hat der Wechselkurs " + CurrencyNotes.signed(sum.exchange()) + " ausgemacht.";
        return sum.open() == 0 ? part : part + (sum.open() == 1 ? "\nEin Wert" : "\n" + sum.open() + " Werte") + " in fremder Währung "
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
        picked = null;
        positions.getSelectionModel().clearSelection();
        showProduct(null);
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
        TableColumn<PositionValuation, String> quantity = numeric("Menge", value -> quantity(value.position().quantity()));
        TableColumn<PositionValuation, String> averageCost = numeric("Einstand", value -> price(average(value.position().averageCost())));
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
        positions.getColumns().addAll(instruments.columns());
        positions.getColumns().addAll(List.of(quantity, averageCost, last, value, profitColumn, percent, currencyColumn, exitColumn,
                costBasis, time, basis, currency));
        // Whatever is switched on can be reached: a narrow window is scrolled.
        columns = instruments.install(TableColumns.of(positions, "positions"))
                .numbers(quantity, averageCost, costBasis, last, value, basis, profitColumn, percent, currencyColumn, exitColumn)
                .explain(averageCost, "Preis je Stück beim Kauf. Im Übungskonto sind die Gebühren des Kaufs enthalten.")
                .explain(basis, "Welchem Kurs der Wert der Bank entspricht.")
                .explain(currencyColumn, "Teil von Gewinn oder Verlust, den der Wechselkurs gemacht hat, etwa der Dollar bei US-Aktien. Den Rest hat der Kurs gemacht.")
                .explain(exitColumn, "Preise, zu denen offene Verkaufsorders die Position beenden.");
        columns.show(exitColumn, false);
        columns.show(currencyColumn, false);
        columns.install();
    }

    private ProductLinks links = ProductLinks.none();
    private Subscription linkNews = () -> { };

    private ProductLinks links() {
        return links;
    }

    /** Call a warrant by what it is, not by its issuer. */
    public void attachLinks(ProductLinks value) {
        linkNews.close();
        links = value;
        linkNews = value.onChange(link -> javafx.application.Platform.runLater(() -> {
            positions.refresh();
            columns.refresh();
        }));
        positions.refresh();
        columns.refresh();
    }

    private ResearchServices services;

    /** Offer in the menu of a position what the program offers for every security: practise, alarm, trade plan, watchlist, advisor. */
    public void attachActions(ResearchServices value) {
        services = value;
    }

    private TableRow<PositionValuation> row() {
        TableRow<PositionValuation> row = new TableRow<PositionValuation>();
        MenuItem sale = menuItem("Verkauf vorbereiten (Positionsmenge)", () -> run(actions.prepareSale(), row.getItem()));
        ContextMenu menu = new ContextMenu(
                menuItem("Chart öffnen", () -> run(actions.openChart(), row.getItem())),
                menuItem("Nachrichten anzeigen", () -> run(actions.openNews(), row.getItem())),
                new SeparatorMenuItem(),
                menuItem("Order vorbereiten", () -> run(actions.prepareOrder(), row.getItem())),
                sale,
                InstrumentActions.place(),
                menuItem("Kennung kopieren", () -> copy(row.getItem().position().instrumentId())));
        menu.setOnShowing(event -> {
            PositionValuation item = row.getItem();
            sale.setDisable(item == null || item.position().quantity() == null
                    || item.position().quantity().signum() <= 0);
        });
        InstrumentActions.attach(services, menu, () -> Optional.ofNullable(row.getItem())
                .flatMap(item -> item.instrumentIfKnown()
                        .map(instrument -> new InstrumentActions.Target(instrument, item.listing(), null, PanelKind.PORTFOLIO, this))));
        row.contextMenuProperty().bind(Bindings.when(row.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        row.itemProperty().addListener((observable, oldValue, item) -> {
            if (item == null) {
                row.setTooltip(null);
                return;
            }
            // Read when it is about to appear: what a warrant refers to may be found out after the row was drawn.
            Tooltip tip = new Tooltip(details(item));
            tip.setOnShowing(event -> tip.setText(details(item)));
            row.setTooltip(tip);
        });
        row.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || row.isEmpty()) return;
            if (event.getClickCount() == 1) pick(row.getItem(), true);
            if (event.getClickCount() == 2) run(actions.openChart(), row.getItem());
        });
        return row;
    }

    private String details(PositionValuation item) {
        List<String> lines = new ArrayList<String>();
        lines.add(instruments.describe(item));
        if (item.instrumentIfKnown().isEmpty()) lines.add("Instrumentdetails nicht verfügbar.");
        if (item.listing() != null) lines.add("Kurs von: " + InstrumentText.listing(item.listing()));
        if (!item.priceQuality().isBlank()) lines.add("Kursqualität: " + item.priceQuality());
        lines.add(priceStatus(item));
        if (item.bid() != null || item.ask() != null) {
            lines.add("Geld " + price(item.bid()) + " · Brief " + price(item.ask()));
        }
        if (item.basis() != null) {
            lines.add("Brokerwert je Stück: " + demo.ui.fx.account.AmountText.basis(item)
                    + (!item.basis().matches().isEmpty() ? "" : item.priceCurrency().equalsIgnoreCase(item.currency()) ? " (passt zu keinem Kurs dieser Notierung)"
                    : " (umgerechnet aus " + item.priceCurrency() + ")"));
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
            netValue.show("–");
            return;
        }
        netValue.show(amount(value.netValue()) + " " + text(value.currency()));
    }

    private void updateSummary(PortfolioSummary summary) {
        profit.setVisible(summary != null && summary.positionCount() > 0);
        if (summary == null || summary.positionCount() == 0) {
            profit.show("");
            quality.setText("");
            return;
        }
        String currency = " " + text(summary.currency());
        if (summary.unrealisedProfit().isPresent()) {
            BigDecimal result = summary.unrealisedProfit().get();
            profit.show(signed(result) + currency + summary.unrealisedProfitPercent().map(p -> " (" + percent(p) + ")").orElse(""), result.signum());
            profit.note(currencySum);
        } else {
            profit.show("unvollständig");
            profit.note("Bei " + summary.missingProfit() + " von " + summary.positionCount() + " Positionen fehlt der Einstand oder der Wert.");
        }
        List<String> notes = new ArrayList<String>();
        if (!valuation.hasMarketData()) notes.add("ohne Kursversorgung");
        if (summary.missingPrices() > 0) notes.add(summary.missingPrices() + " ohne Kurs");
        if (summary.stalePrices() > 0) notes.add(summary.stalePrices() + " mit veraltetem Kurs");
        if (summary.calculatedValues() > 0) notes.add(summary.calculatedValues() + " aus Menge und Kurs berechnet, nicht von der Bank");
        // Only what is wrong is worth a line; the practice account says itself how old its prices are.
        quality.setText(practising() || notes.isEmpty() ? "" : "Positionen: " + String.join(" · ", notes));
    }

    private void updateCash() {
        List<String> formatted = new ArrayList<String>();
        for (AccountCash value : overview.cash()) {
            formatted.add(amount(value.amount()) + " " + text(value.currency()));
        }
        cash.show(formatted.isEmpty() ? "–" : String.join(" · ", formatted));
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

    /** An average carries more digits than anybody reads: cents are enough from ten on. */
    private static BigDecimal average(BigDecimal value) {
        return value == null || value.abs().compareTo(BigDecimal.TEN) < 0 ? value : value.setScale(2, java.math.RoundingMode.HALF_UP);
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
        if (product != null) product.close();
        valuation.rows().removeListener(exchangeBegins);
        valuation.rows().removeListener(exchangeEnds);
        valuation.rows().removeListener(currencyListener);
        currencyNews.close();
        linkNews.close();
        overview.cash().removeListener(cashListener);
        overview.selectedProperty().removeListener(selectedListener);
        overview.portfolioProperty().removeListener(portfolioListener);
        valuation.summaryProperty().removeListener(summaryListener);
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
