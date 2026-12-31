package demo.ui.fx;

import com.aresstack.aitrader.application.depot.DepotPart;
import com.aresstack.aitrader.application.depot.DepotSplit;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.journal.JournalText;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.product.ProductSituation;
import demo.ui.fx.research.journal.JournalDesk;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.ToggleIconButton;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import javafx.scene.Node;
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
import demo.ui.fx.account.CourseView;
import demo.ui.fx.account.DepotDesk;
import demo.ui.fx.account.DepotWatch;
import demo.ui.fx.account.NamedAmount;
import demo.ui.fx.account.PositionValuationModel;
import demo.ui.fx.account.RiskLines;
import demo.ui.fx.account.SplitTable;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeDialogs;
import demo.ui.fx.practice.PracticeStrip;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentColumns;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.FxWorkspace;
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

    /** What is left of a gain after the German flat tax and its surcharge. */
    private static final BigDecimal AFTER_TAX = new BigDecimal("0.73625");

    private final AccountOverviewController overview;
    private final PositionValuationModel valuation;
    private final boolean ownsValuation;
    private final Actions actions;
    private final AccountChooser accounts;
    private final TableView<PositionValuation> positions = new TableView<PositionValuation>();
    private final NamedAmount total = new NamedAmount("Gesamtwert", "portfolio-total", "Papiere und Guthaben zusammen.");
    private final NamedAmount today = new NamedAmount("Heute", "portfolio-today", "Was der Tag aus deinen Papieren gemacht hat, wie auf der Startseite.");
    private final NamedAmount netValue = new NamedAmount("Positionswert", "portfolio-net-value", "Was die Positionen nach Angabe der Bank wert sind.");
    private final NamedAmount profit = new NamedAmount("Offen", "portfolio-profit", "Gewinn oder Verlust der Werte, die noch im Depot sind.");
    private final NamedAmount cash = new NamedAmount("Guthaben", "portfolio-cash", "Geld, das für Käufe frei ist.");
    private final Label quality = new Label("");
    private final Label status = new Label();
    private final javafx.scene.layout.HBox values;
    private final CourseView course = new CourseView();
    private final ToggleIconButton splitting = new ToggleIconButton(Icons.BAR_CHART, "Aufteilung: Worin steckt dein Geld?");
    private final ChoiceMenu<DepotSplit.Aspect> aspect = new ChoiceMenu<>("Wonach das Geld aufgeteilt wird");
    private final SplitTable split = new SplitTable();
    private final RiskLines risk = new RiskLines(this::lesson);
    private DepotDesk desk;
    private DepotWatch watch;
    /** Counts the readings of {@link #day}. */
    private final javafx.beans.property.IntegerProperty moment = new javafx.beans.property.SimpleIntegerProperty();
    private DepotWatch.State day = DepotWatch.State.empty();
    private Supplier<List<BrokerOrder>> bankOrders = List::of;
    private boolean products, levels;
    private List<TableColumn<PositionValuation, String>> productColumns = List.of();
    private TableColumn<PositionValuation, String> distanceColumn, sinceColumn;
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
    /** The instrument of the position the user has marked; it stays marked while the prices run. */
    private String marked;
    private boolean exchanging;
    private final ListChangeListener<PositionValuation> exchangeBegins = change -> exchanging = true;
    private final ListChangeListener<PositionValuation> exchangeEnds = change -> keepMarked();
    private final ListChangeListener<AccountCash> cashListener = change -> updateCash();
    private final javafx.beans.value.ChangeListener<AccountId> selectedListener =
            (observable, oldValue, value) -> accountChanged();
    private final javafx.beans.value.ChangeListener<PracticeReport> reportListener =
            (observable, oldValue, value) -> showReport(value);
    private final com.aresstack.aitrader.application.port.Subscription login;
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
        setId("portfolio-view");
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
        splitting.setId("portfolio-split");
        aspect.setId("portfolio-aspect");
        for (DepotSplit.Aspect one : DepotSplit.Aspect.values()) aspect.add(one, "Nach " + one.label());
        for (Node node : List.of(splitting, aspect)) {
            node.setVisible(false);
            node.managedProperty().bind(node.visibleProperty());
        }
        splitting.selectedProperty().addListener((observable, before, on) -> showSplit());
        aspect.setOnChosen(chosen -> showSplit());
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(accounts, refresh, splitting, aspect, options).grow(accounts);
        // Wraps onto several lines in a narrow tool window instead of truncating the amounts.
        total.large();
        for (NamedAmount amount : List.of(total, today)) amount.setVisible(false);
        javafx.scene.layout.FlowPane figures = new javafx.scene.layout.FlowPane(16, 4, total, today, profit, netValue, cash);
        figures.setMinWidth(0);
        course.setPrefSize(170, 62);
        course.setMinWidth(0);
        values = new javafx.scene.layout.HBox(16, figures, course);
        values.setAccessibleText(PracticeStrip.NAME);
        javafx.scene.layout.HBox.setHgrow(figures, javafx.scene.layout.Priority.ALWAYS);
        values.getStyleClass().add("practice-strip");
        values.setPadding(new javafx.geometry.Insets(4, 6, 6, 6));
        values.managedProperty().bind(values.visibleProperty());
        for (Label label : List.of(quality, status)) label.managedProperty().bind(label.textProperty().isNotEmpty());
        setTop(new VBox(2, top, values, strip, risk));
        configureColumns();
        // Every price exchanges the rows. What the table selects by itself meanwhile is no choice of the user.
        valuation.rows().addListener(exchangeBegins);
        // The model's rows are read-only; sorting happens on a projection bound to the table.
        javafx.collections.transformation.SortedList<PositionValuation> sorted =
                new javafx.collections.transformation.SortedList<PositionValuation>(valuation.rows());
        sorted.comparatorProperty().bind(positions.comparatorProperty());
        positions.setItems(sorted);
        valuation.rows().addListener(exchangeEnds);
        positions.getSelectionModel().selectedItemProperty().addListener((observable, before, position) -> mark(position));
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
        login = Offline.follow(overview.connection(), () -> showPlaceholder(overview.portfolioProperty().get()));
        showPlaceholder(overview.portfolioProperty().get());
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
        PracticeDialogs dialogs = new PracticeDialogs(desk, overview, () -> getScene() == null ? null : getScene().getWindow());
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

    /** Say below the positions how the marked warrant, knock-out or certificate stands; this view closes it. */
    public void attachProduct(ProductView view) {
        product = view;
        view.setPadding(new Insets(8, 6, 4, 6));
        productBox.getChildren().setAll(view);
        fit();
    }

    /** Let a double click or Enter on a position show it in the windows that go by the depot, e.g. the chart beside it. */
    public void attachPicks(FxWorkspace workspace) {
        ListPick.in(positions, workspace, PortfolioView::transfer);
    }

    /** What the window says about a position goes by the marked one. */
    private void mark(PositionValuation position) {
        if (exchanging || position == null || position.position().instrumentId() == null) return;
        String instrument = position.position().instrumentId();
        if (instrument.equals(marked)) return;
        marked = instrument;
        showProduct(position);
    }

    private void keepMarked() {
        try {
            if (marked == null) return;
            PositionValuation now = null;
            for (PositionValuation row : positions.getItems()) {
                if (marked.equals(row.position().instrumentId())) now = row;
            }
            if (now == null) marked = null;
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
        risk.setLow(getHeight() < ROOM_FOR_PRODUCT);
        // Beside the figures only where they still stand in one line.
        course.setMaxWidth(getWidth() < 560 ? 0 : 170);
        course.setPrefWidth(getWidth() < 560 ? 0 : 170);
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
        marked = null;
        positions.getSelectionModel().clearSelection();
        showProduct(null);
        boolean practising = practising();
        values.setVisible(!practising);
        columns.show(exitColumn, practising);
        showReport(practising ? practice.reportProperty().get() : null);
        updatePortfolio(overview.portfolioProperty().get());
        updateSummary(valuation.summaryProperty().get());
        if (watch == null) return;
        showDay(DepotWatch.State.empty());
        watch.read();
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
            EmptyState empty = new EmptyState(Icons.BRIEFCASE, overview.selectedProperty().get() == null ? "Kein Depot ausgewählt." : "Noch keine Depotdaten geladen.");
            if (Offline.is(overview.connection())) Offline.say(empty, overview.connection(), "Dein Depot siehst du, sobald du angemeldet bist.");
            positions.setPlaceholder(empty);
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
        TableColumn<PositionValuation, String> todayPercent = liveNumber("Heute", row -> change(day(row)));
        todayPercent.setCellFactory(ignored -> profitCell(row -> day(row) == null || day(row).held().change() == null ? null : BigDecimal.valueOf(day(row).held().change())));
        TableColumn<PositionValuation, String> todayMoney = liveNumber("Heute €", row -> day(row) == null || day(row).held().gained() == null ? "–" : signed(BigDecimal.valueOf(day(row).held().gained())));
        todayMoney.setCellFactory(ignored -> profitCell(row -> day(row) == null || day(row).held().gained() == null ? null : BigDecimal.valueOf(day(row).held().gained())));
        TableColumn<PositionValuation, String> line = column("Verlauf", row -> "", 76);
        line.setSortable(false);
        line.setCellFactory(ignored -> lineCell());
        TableColumn<PositionValuation, String> part = liveNumber("Anteil", this::part);
        TableColumn<PositionValuation, String> behind = live("Basiswert", 150, row -> day(row) == null || day(row).held().behind() == null ? "–" : day(row).part().behind());
        TableColumn<PositionValuation, String> behindPrice = liveNumber("Kurs Basiswert", this::behindPrice);
        TableColumn<PositionValuation, String> breakEven = liveNumber("Gewinnschwelle", row -> figure(row, ProductSituation::breakEven, level -> price(cents(level.price()))
                + " (" + percent(level.move().movePointRight(2).setScale(1, java.math.RoundingMode.HALF_UP)) + ")"));
        TableColumn<PositionValuation, String> left = liveNumber("Restlaufzeit", row -> situation(row) == null || situation(row).daysLeft().isEmpty() ? "–" : days(situation(row).daysLeft().getAsLong()));
        TableColumn<PositionValuation, String> decay = liveNumber("Zeitwert je Tag", row -> figure(row, ProductSituation::lossPerDay, loss -> signed(loss.amount().negate().setScale(2, java.math.RoundingMode.HALF_UP))));
        productColumns = List.of(behind, behindPrice, breakEven, left, decay);
        distanceColumn = live("Abstand", 120, this::distance);
        sinceColumn = liveNumber("Gehalten", this::since);
        TableColumn<PositionValuation, String> currency = column("Währung", row -> text(row.currency()), 60);
        exitColumn = numeric("Stopp / Ziel", this::exit);
        currencyColumn = numeric("davon Währung", this::currencyPart);
        positions.getColumns().addAll(instruments.columns());
        positions.getColumns().addAll(List.of(quantity, averageCost, last, todayPercent, line, value, profitColumn, percent, part, behind, behindPrice, breakEven, left, decay,
                distanceColumn, currencyColumn, exitColumn, todayMoney, sinceColumn, costBasis, time, basis, currency));
        // Whatever is switched on can be reached: a narrow window is scrolled.
        columns = instruments.install(TableColumns.of(positions, "positions"))
                .numbers(quantity, averageCost, costBasis, last, todayPercent, todayMoney, value, basis, profitColumn, percent, part, behindPrice, breakEven, left, decay, sinceColumn,
                        currencyColumn, exitColumn)
                .offAtFirst(todayMoney, sinceColumn)
                .explain(todayPercent, "Veränderung des Kurses seit dem Schluss des vorigen Handelstags.")
                .explain(todayMoney, "Was der Tag aus dieser Position gemacht hat, in Euro.")
                .explain(line, "Kurs des heutigen Tages. Die gestrichelte Linie ist der Schluss des vorigen Tages.")
                .explain(part, "Anteil am Wert aller Papiere im Depot, Guthaben nicht mitgezählt.")
                .explain(behind, "Wovon der Schein abhängt.")
                .explain(behindPrice, "Wo der Basiswert steht und was er heute gemacht hat.")
                .explain(breakEven, "Dort muss der Basiswert am letzten Tag stehen, damit du ohne Verlust herauskommst. In Klammern der Weg dorthin.")
                .explain(left, "So lange läuft der Schein noch.")
                .explain(decay, "So viel verliert (minus) oder gewinnt (plus) die Position an einem Tag, an dem sich der Basiswert nicht bewegt.")
                .explain(distanceColumn, "Weg bis zum nächsten Stopp, Ziel oder Knock-out.")
                .explain(sinceColumn, "Zeit seit dem Kauf, soweit das Programm ihn kennt.")
                .explain(averageCost, "Preis je Stück beim Kauf. Im Übungskonto sind die Gebühren des Kaufs enthalten.")
                .explain(basis, "Welchem Kurs der Wert der Bank entspricht.")
                .explain(currencyColumn, "Teil von Gewinn oder Verlust, den der Wechselkurs gemacht hat, etwa der Dollar bei US-Aktien. Den Rest hat der Kurs gemacht.")
                .explain(exitColumn, "Preise, zu denen offene Verkaufsorders die Position beenden.");
        columns.show(exitColumn, false);
        columns.show(currencyColumn, false);
        // Only where there is something to say.
        productColumns.forEach(column -> columns.show(column, false));
        columns.show(distanceColumn, false);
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
                menuItem("Im neuen Chart zeigen", () -> run(actions.openChart(), row.getItem())),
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
        return row;
    }

    // ── What the day, the products and the whole depot say ──────

    /** Tell more than the bank: the day of each holding, products, risk and the course beside an index. */
    public void attachDesk(DepotDesk value, Executor worker, Supplier<List<BrokerOrder>> orders) {
        if (desk != null || value == null) return;
        desk = value;
        bankOrders = orders;
        for (NamedAmount amount : List.of(total, today)) amount.setVisible(true);
        splitting.setVisible(true);
        for (CourseView view : List.of(course, strip.course())) view.choices(DepotDesk.INDEXES, desk.index(), chosen -> {
            desk.index(chosen);
            watch.read();
        });
        watch = new DepotWatch(desk, overview, worker, () -> practising() ? practice.reportProperty().get() : null,
                () -> getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing(), this::showDay);
        sceneProperty().addListener((observable, before, scene) -> javafx.application.Platform.runLater(() -> {
            if (scene != null) watch.read();
        }));
        watch.read();
        updateTotal();
    }

    private void showDay(DepotWatch.State state) {
        // Other rows, or their first figures, may need other widths.
        boolean another = !state.rows().keySet().equals(day.rows().keySet()) || (state.reading() == null || state.reading().pending()) != (day.reading() == null || day.reading().pending());
        day = state;
        boolean product = state.rows().values().stream().anyMatch(row -> !row.part().plain() && row.situation() != null);
        if (product != products) productColumns.forEach(column -> columns.show(column, product));
        products = product;
        boolean distance = positions.getItems().stream().anyMatch(row -> !distances(row).isEmpty());
        if (distance != levels) columns.show(distanceColumn, distance);
        levels = distance;
        risk.show(state.risk());
        if (practising()) strip.course().show(state.course(), state.index().name(), strip.about());
        else course.show(state.course(), state.index().name(), "Nur was die Kurse gebracht haben, Ein- und Auszahlungen zählen nicht. Aufgezeichnet an den Tagen, an denen das Programm lief.");
        showToday();
        showSplit();
        moment.set(moment.get() + 1);
        if (another) columns.refresh();
    }

    /** A column of what changes with every reading: its cells follow in place, the rows keep standing. */
    private TableColumn<PositionValuation, String> live(String title, double width, Function<PositionValuation, String> value) {
        TableColumn<PositionValuation, String> column = column(title, value, width);
        column.setCellValueFactory(cell -> Bindings.createStringBinding(() -> value.apply(cell.getValue()), moment));
        return column;
    }

    private TableColumn<PositionValuation, String> liveNumber(String title, Function<PositionValuation, String> value) {
        TableColumn<PositionValuation, String> column = live(title, 90, value);
        column.setSortable(false);
        return column;
    }

    private void showToday() {
        var reading = day.reading();
        if (reading == null || reading.gained().isEmpty()) {
            today.show("–");
            today.note("");
            return;
        }
        BigDecimal gained = BigDecimal.valueOf(reading.gained().getAsDouble()).setScale(2, java.math.RoundingMode.HALF_UP);
        AccountPortfolio portfolio = overview.portfolioProperty().get();
        BigDecimal worth = portfolio == null ? null : portfolio.netValue();
        BigDecimal before = worth == null ? null : worth.subtract(gained);
        today.name(TodayText.capital(TodayText.ago(reading.newest() == null ? day.today() : reading.newest(), day.today())));
        today.show(signed(gained) + " " + text(portfolio == null ? null : portfolio.currency()) + (before == null || before.signum() <= 0 ? ""
                : " (" + percent(gained.multiply(BigDecimal.valueOf(100)).divide(before, 2, java.math.RoundingMode.HALF_UP)) + ")"), gained.signum());
        today.note(reading.unknown() == 0 ? "" : "Ohne " + (reading.unknown() == 1 ? "einen Wert, für den" : reading.unknown() + " Werte, für die") + " kein Kurs vorliegt.");
    }

    /** Papers and cash together, as long as both are in one currency. */
    private void updateTotal() {
        AccountPortfolio portfolio = overview.portfolioProperty().get();
        List<AccountCash> money = overview.cash();
        boolean one = portfolio != null && portfolio.netValue() != null && !money.isEmpty()
                && money.stream().allMatch(cash -> cash.amount() != null && cash.currency() != null && cash.currency().equalsIgnoreCase(portfolio.currency()));
        total.setVisible(desk != null && one);
        if (one) total.show(amount(money.stream().map(AccountCash::amount).reduce(portfolio.netValue(), BigDecimal::add)) + " " + portfolio.currency());
    }

    private void showSplit() {
        boolean on = splitting.isSelected();
        aspect.setVisible(on);
        split.show(aspect.value(), DepotSplit.by(aspect.value(), day.parts()));
        Node wanted = on ? split : positions;
        if (getCenter() != wanted) setCenter(wanted);
    }

    private void lesson(String id) {
        if (services != null) services.find(demo.ui.fx.research.school.SchoolDesk.class).ifPresent(school -> school.start(id));
    }

    private DepotWatch.Row day(PositionValuation row) {
        return day.rows().get(row.position().instrumentId());
    }

    private ProductSituation situation(PositionValuation row) {
        DepotWatch.Row known = day(row);
        return known == null ? null : known.situation();
    }

    private <T> String figure(PositionValuation row, Function<ProductSituation, Optional<T>> value, Function<T, String> words) {
        ProductSituation situation = situation(row);
        return situation == null ? "–" : value.apply(situation).map(words).orElse("–");
    }

    private static String change(DepotWatch.Row row) {
        return row == null || row.held().change() == null ? "–" : percent(BigDecimal.valueOf(row.held().change()));
    }

    private String part(PositionValuation row) {
        DepotWatch.Row known = day(row);
        if (known == null || known.part().value() == null) return "–";
        double all = day.parts().stream().filter(one -> one.value() != null).mapToDouble(DepotPart::value).sum();
        return all <= 0 ? "–" : Math.round(known.part().value() / all * 100) + " %";
    }

    /** Where what moves a warrant stands, and its day. */
    private String behindPrice(PositionValuation row) {
        DepotWatch.Row known = day(row);
        if (known == null || known.held().behind() == null || known.held().behind().listing() == null || day.reading() == null) return "–";
        var behind = known.held().behind();
        var quote = day.reading().prices().get(behind.listing().id());
        BigDecimal price = TodayQuotes.price(quote).orElse(null);
        java.util.OptionalDouble change = TodayQuotes.change(quote);
        return price == null ? "–" : price(cents(price)) + (change.isEmpty() ? "" : " (" + percent(BigDecimal.valueOf(change.getAsDouble())) + ")");
    }

    private static BigDecimal cents(BigDecimal value) {
        return value == null || value.abs().compareTo(BigDecimal.ONE) < 0 ? value : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static String days(long days) {
        return days == 1 ? "1 Tag" : days < 60 ? days + " Tage" : Math.round(days / 30.4) + " Monate";
    }

    /** One price at which something happens. @param away in percent of the price now; 0 or less once it is reached */
    private record Level(String word, double away, String detail) {
    }

    /** The closest first. */
    private List<Level> distances(PositionValuation row) {
        List<Level> found = new ArrayList<>();
        BigDecimal price = row.lastPrice();
        if (price != null && price.signum() > 0) {
            PracticePosition practised = exits.get(row.position().instrumentId());
            if (practised != null) {
                level(found, "Stopp", price, practised.stop(), true);
                level(found, "Ziel", price, practised.target(), false);
            } else if (!practising()) {
                for (BrokerOrder order : bankOrders.get()) {
                    if (order.side() != OrderDraft.Side.SELL || !BrokerOrderState.of(order).working() || !java.util.Objects.equals(order.instrumentId(), row.position().instrumentId())) continue;
                    level(found, "Stopp", price, order.stop(), true);
                    if (order.stop() == null) level(found, "Ziel", price, order.limit(), false);
                }
            }
        }
        ProductSituation situation = situation(row);
        if (situation != null && situation.link().type().hasBarrier()) situation.barrier().filter(level -> level.move() != null)
                .ifPresent(level -> found.add(new Level("Knock-out", situation.knockedOut() ? 0 : Math.abs(level.move().doubleValue()) * 100, "Knock-out bei " + price(cents(level.price())) + " im Basiswert")));
        found.sort(java.util.Comparator.comparingDouble(Level::away));
        return found;
    }

    private static void level(List<Level> found, String word, BigDecimal price, BigDecimal at, boolean below) {
        if (at == null || at.signum() <= 0) return;
        double away = (below ? price.subtract(at) : at.subtract(price)).doubleValue() / price.doubleValue() * 100;
        found.add(new Level(word, away, word + " bei " + price(at)));
    }

    private static String words(Level level) {
        return level.word() + (level.away() <= 0 ? " erreicht" : " " + String.format(Locale.GERMANY, "%.1f %%", level.away()));
    }

    private String distance(PositionValuation row) {
        return distances(row).stream().findFirst().map(PortfolioView::words).orElse("–");
    }

    private String since(PositionValuation row) {
        java.time.Instant bought = bought(row).orElse(null);
        return bought == null || desk == null ? "–" : JournalText.span(java.time.Duration.between(bought, desk.clock().instant()));
    }

    /** When it was bought: the practice account knows, for the bank's depot the trading journal does. */
    private Optional<java.time.Instant> bought(PositionValuation row) {
        PracticePosition practised = exits.get(row.position().instrumentId());
        if (practised != null) return Optional.ofNullable(practised.since());
        return journal(row).map(JournalTrade::opened);
    }

    private Optional<JournalTrade> journal(PositionValuation row) {
        return services == null || row.instrument() == null ? Optional.empty()
                : services.find(JournalDesk.class).flatMap(journal -> journal.latest(row.instrument())).filter(trade -> !trade.closed());
    }

    /** What the day, the terms and the fees add to the tooltip of a row. */
    private List<String> dayNote(PositionValuation row) {
        List<String> lines = new ArrayList<>();
        distances(row).forEach(level -> lines.add(level.detail() + (level.away() <= 0 ? ", erreicht" : ", noch " + String.format(Locale.GERMANY, "%.1f %%", level.away()))));
        ProductSituation situation = situation(row);
        if (situation != null) {
            String sentence = com.aresstack.aitrader.domain.product.ProductText.sentence(situation);
            if (!sentence.isEmpty()) lines.add(sentence);
        }
        String since = since(row);
        if (!since.equals("–")) lines.add("Gehalten seit " + since + ".");
        if (!practising() && row.unrealisedProfit() != null) journal(row).filter(trade -> trade.feesKnown() && trade.fees() != null && trade.fees().signum() > 0)
                .ifPresent(trade -> lines.add("Nach der Kaufgebühr und einer gleich hohen beim Verkauf: etwa " + signed(row.unrealisedProfit().subtract(trade.fees().multiply(BigDecimal.TWO))) + " " + text(row.currency()) + "."));
        return lines;
    }

    private TableCell<PositionValuation, String> lineCell() {
        return new TableCell<>() {
            private final Sparkline drawn = new Sparkline();
            private final javafx.beans.InvalidationListener follow = changed -> draw();

            {
                moment.addListener(new javafx.beans.WeakInvalidationListener(follow));
                drawn.setPrefSize(64, 18);
                drawn.setMaxHeight(18);
            }

            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                draw();
            }

            private void draw() {
                moment.get();
                boolean empty = isEmpty();
                PositionValuation row = empty || getTableRow() == null ? null : getTableRow().getItem();
                DepotWatch.Row known = row == null ? null : day(row);
                if (known == null || known.course() == null) drawn.clear();
                else drawn.show(known.course().places(), known.course().values(), known.course().reference());
                setGraphic(empty ? null : drawn);
            }
        };
    }

    private String details(PositionValuation item) {
        List<String> lines = new ArrayList<String>();
        lines.add(instruments.describe(item));
        if (item.instrumentIfKnown().isEmpty()) lines.add("Mehr weiß das Programm über dieses Wertpapier gerade nicht.");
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
        lines.addAll(dayNote(item));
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
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                StyleSwitch.set(this, "muted", row != null && row.priceStatus() != PriceStatus.CURRENT);
            }
        };
    }

    private TableCell<PositionValuation, String> valueCell() {
        return new TableCell<PositionValuation, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                StyleSwitch.set(this, "muted", row != null && row.valueSource() == ValueSource.CALCULATED);
            }
        };
    }

    private TableCell<PositionValuation, String> profitCell(Function<PositionValuation, BigDecimal> sign) {
        return new TableCell<PositionValuation, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                PositionValuation row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                BigDecimal value = row == null ? null : sign.apply(row);
                StyleSwitch.move(this, value == null ? 0 : value.signum());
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
            updateTotal();
            return;
        }
        netValue.show(amount(value.netValue()) + " " + text(value.currency()));
        updateTotal();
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
            profit.note((currencySum + (result.signum() <= 0 ? "" : "\nNach Steuern blieben geschätzt " + signed(result.multiply(AFTER_TAX).setScale(2, java.math.RoundingMode.HALF_UP)) + currency
                    + ". Gerechnet mit 26,375 % Abgeltungsteuer samt Soli, ohne Freibetrag, Kirchensteuer und frühere Verluste.")).strip());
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
        boolean owing = overview.cash().stream().anyMatch(value -> value.amount() != null && value.amount().signum() < 0);
        cash.show(formatted.isEmpty() ? "–" : String.join(" · ", formatted), owing ? -1 : 0);
        cash.note(owing ? "Dein Konto ist im Minus. Diesen Betrag musst du ausgleichen, bis dahin kostet er Zinsen." : "");
        updateTotal();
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
        if (watch != null) watch.close();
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
        login.close();
        valuation.summaryProperty().removeListener(summaryListener);
        if (ownsValuation) valuation.close();
    }

    /** A position as an instrument at its venue: for a drag or the windows that go by the depot. */
    static demo.ui.fx.dnd.InstrumentTransfer transfer(PositionValuation position) {
        if (position.instrument() != null) {
            com.aresstack.aitrader.domain.Listing listing = position.listing() != null && position.listing().instrumentId().equals(position.instrument().id())
                    ? position.listing() : null;
            return demo.ui.fx.dnd.InstrumentTransfer.of(position.instrument(), listing);
        }
        return demo.ui.fx.dnd.InstrumentTransfer.byId(position.position().instrumentId(), position.displayName());
    }
}
