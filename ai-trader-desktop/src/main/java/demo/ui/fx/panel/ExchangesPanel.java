package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.HomeExchange;
import com.aresstack.aitrader.application.exchanges.OrderAmount;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueAnswer;
import com.aresstack.aitrader.application.exchanges.VenueOffer;
import com.aresstack.aitrader.application.exchanges.VenueOffers;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TariffView;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Where does this order cost the least now, or bring the most? The answer stands above, the venues in that order below it,
 * each with what the order comes to there, fee included and in euros. A click on a venue takes it over into chart and order.
 *
 * <p>Side and amount are the same in every window of this kind and stay as the user left them. A sale starts with what is
 * held. The prices are the venues' own, fetched by themselves and kept, greyed, while new ones are on their way.
 */
final class ExchangesPanel implements WorkspacePanel {
    /** Prices may arrive many times a second; what is read has to stand still a moment. */
    private static final Duration CALM = Duration.millis(250);
    private static final Duration AGES = Duration.seconds(5);

    /** Everything one comparison needs, taken together so that the background never reads the window. */
    private record Question(long version, ExchangeBoard board, Side side, OrderAmount amount, BigDecimal before, ProductLink link, ListingId chosen) {
    }

    private record Result(VenueOffers.Answer answer, VenueAnswer words) {
    }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final ExchangeComparison comparison;
    private final CurrencyRates rates;
    private final VenueOffers offers;
    private final ProductLinks links;
    private final QuoteChoices choices;
    private final SpreadMemory spreads;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.EXCHANGES.label());
    private final BorderPane root = new BorderPane();
    private final ChoiceMenu<Side> side = new ChoiceMenu<Side>("Kaufen oder verkaufen").add(Side.BUY, "Kaufen").add(Side.SELL, "Verkaufen");
    private final AmountField amount = new AmountField("Für wie viel die Handelsplätze verglichen werden", 72);
    private final ChoiceMenu<OrderAmount.Unit> unit = new ChoiceMenu<OrderAmount.Unit>("Betrag in Euro oder Stückzahl")
            .add(OrderAmount.Unit.MONEY, "€").add(OrderAmount.Unit.PIECES, "Stück");
    private final CheckMenuItem onlyCurrent = new CheckMenuItem("Nur Plätze mit aktuellem Kurs");
    private final EmptyState empty = new EmptyState(Icons.EXCHANGE, "Noch kein Wert gewählt.");
    private final VenueAnswerCard card = new VenueAnswerCard(this::takeBest, this::orderBest, this::confirmFees, side, amount, unit);
    private final VenueTable table;
    private final Label status = new Label();
    private final Timeline ages = new Timeline(new KeyFrame(AGES, event -> lookAgain()));
    private final PauseTransition calm = new PauseTransition(CALM);
    private final List<Subscription> watching = new ArrayList<>();
    private final ChangeListener<ConnectionController.State> connectionListener = (observable, before, value) -> connectionChanged(value);
    private final ChangeListener<AccountPortfolio> depotListener = (observable, before, value) -> amountChanged();
    private PanelState state;
    private Instrument instrument;
    /** The instrument whose prices are in the table. */
    private String shown;
    private ProductLink link;
    private ListingId groupListing;
    /** What the user typed for selling this very security; the pieces held are only the suggestion. */
    private OrderAmount own;
    private ExchangeComparison.Session session;
    private ExchangeBoard board;
    /** What was there before loading again; its prices fill in, as outdated, until an exchange has delivered new ones. */
    private ExchangeBoard before;
    private Result result;
    private long version;
    private boolean asked, answering, closed;

    ExchangesPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        clock = context.trading().environment().clock();
        comparison = new ExchangeComparison(context.overview()::listings, context.overview()::subscribeMarketData, clock, ExchangeComparison.DEFAULT_STALE_AFTER);
        rates = context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        offers = new VenueOffers(context.trading().costs(), rates);
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        choices = context.research().find(QuoteChoices.class).orElseGet(QuoteChoices::fresh);
        spreads = context.research().find(SpreadMemory.class).orElseGet(SpreadMemory::fresh);
        table = new VenueTable(empty, rowMenu(), zone);
        table.setOnTaken(offer -> take(offer.listing()));
        table.setOnOpened(this::openChart);
        side.setId("venue-side");
        side.setOnChosen(chosen -> {
            own = null;
            choices.change(values -> values.withSide(chosen));
        });
        amount.setId("venue-amount");
        amount.setOnNumber(number -> choose(new OrderAmount(number, amount().unit())));
        unit.setId("venue-unit");
        unit.setOnChosen(this::changeUnit);
        onlyCurrent.setOnAction(event -> choices.change(values -> values.withCurrentOnly(onlyCurrent.isSelected())));
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.managedProperty().bind(status.visibleProperty());
        root.setTop(card);
        root.setCenter(table.node());
        root.setBottom(status);
        calm.setOnFinished(event -> { if (asked) answer(); });
        watching.add(choices.onChange(values -> Platform.runLater(() -> { if (!closed) followChoices(); })));
        watching.add(rates.onChange(() -> Platform.runLater(this::ask)));
        watching.add(links.onChange(found -> Platform.runLater(() -> linked(found))));
        context.research().find(TraderProfiles.class).ifPresent(profiles -> watching.add(profiles.onChange(profile -> Platform.runLater(this::amountChanged))));
        context.connection().stateProperty().addListener(connectionListener);
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().addListener(depotListener);
        ages.setCycleCount(Timeline.INDEFINITE);
        ages.play();
        followChoices();
        restart();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return List.of(onlyCurrent);
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        Instrument next = selection == null ? null : selection.instrument();
        groupListing = selection == null || selection.listing() == null ? null : selection.listing().id();
        if (next != null && instrument != null && next.id().equals(instrument.id())) {
            table.select(groupListing);
            ask();
            return;
        }
        instrument = next;
        own = null;
        link = next == null ? null : links.focus(next);
        amountChanged();
        restart();
    }

    @Override public void refresh() {
        restart();
    }

    // ── What is asked for ──────────────────────────────────────

    /** The user's side and amount have changed, here or in another window of this kind. */
    private void followChoices() {
        QuoteChoices.Values values = choices.current();
        side.setWanted(values.side());
        onlyCurrent.setSelected(values.currentOnly());
        table.setFilter(values.currentOnly() ? offer -> offer.quote().freshness().usable() : offer -> true);
        amountChanged();
        showStatus();
    }

    /** What the order is about: what was typed for this sale, the pieces held, the user's amount or the usual stake. */
    private OrderAmount amount() {
        if (own != null) return own;
        QuoteChoices.Values values = choices.current();
        Optional<OrderAmount> held = values.side() == Side.SELL ? held().map(OrderAmount::pieces) : Optional.empty();
        return held.or(values::amount).orElseGet(() -> OrderAmount.money(context.research().find(TraderProfiles.class)
                .map(profiles -> profiles.current().stakePerTrade()).orElse(TraderProfile.standard().stakePerTrade()).amount()));
    }

    private Optional<BigDecimal> held() {
        AccountPortfolio depot = context.accountOverview() == null ? null : context.accountOverview().portfolioProperty().get();
        if (depot == null || instrument == null) return Optional.empty();
        return depot.positions().stream().filter(position -> instrument.id().equals(position.instrumentId())).map(AccountPosition::quantity)
                .filter(quantity -> quantity != null && quantity.signum() > 0).reduce(BigDecimal::add);
    }

    /** An amount for selling what is held is meant for this security alone; every other one stays for the next security too. */
    private void choose(OrderAmount chosen) {
        if (choices.current().side() == Side.SELL && held().isPresent()) {
            own = chosen;
            amountChanged();
        } else {
            choices.change(values -> values.withAmount(chosen));
        }
    }

    /** The order stays the same: 2.000 € become the pieces they pay for, and the other way round. */
    private void changeUnit(OrderAmount.Unit chosen) {
        OrderAmount now = amount();
        if (now.unit() == chosen) return;
        Optional<Money> piece = board == null ? Optional.empty() : offers.piece(board, choices.current().side());
        BigDecimal quantity = result == null ? null : result.answer().order().quantity();
        if (chosen == OrderAmount.Unit.PIECES) choose(OrderAmount.pieces(quantity != null ? quantity : now.at(piece.map(Money::amount).orElse(null), null)));
        else choose(OrderAmount.money(piece.map(price -> price.amount().multiply(now.value()).setScale(0, java.math.RoundingMode.CEILING))
                .filter(value -> value.signum() > 0).orElse(now.value())));
    }

    private void amountChanged() {
        if (closed) return;
        OrderAmount now = amount();
        amount.show(now.value());
        unit.setWanted(now.unit());
        calm.stop();
        ask();
    }

    private void linked(ProductLink found) {
        if (closed || instrument == null || !found.instrument().id().equals(instrument.id())) return;
        link = found;
        ask();
    }

    // ── Prices ─────────────────────────────────────────────────

    private void connectionChanged(ConnectionController.State value) {
        if (value == ConnectionController.State.RECONNECTING && board != null) {
            StaleData.mark(root.getCenter(), true);
            say(StaleData.NOTICE);
        } else {
            restart();
        }
    }

    private void restart() {
        retire();
        long request = ++version;
        // The prices of the same instrument stay, greyed, until new ones arrive.
        boolean kept = board != null && instrument != null && instrument.id().equals(shown);
        before = kept ? board : null;
        if (!kept) {
            board = null;
            result = null;
            card.clear();
            table.show(null, null);
        }
        StaleData.mark(table.node(), kept);
        empty.action(null, null);
        showStatus();
        if (instrument == null) {
            empty.show(Icons.EXCHANGE, "Noch kein Wert gewählt.");
            return;
        }
        if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Kurse aller Handelsplätze");
            if (kept) say("Nicht verbunden · die Kurse sind veraltet");
            return;
        }
        empty.loading("Handelsplätze werden geladen …");
        shown = instrument.id();
        Instrument target = instrument;
        AtomicReference<ExchangeBoard> pending = new AtomicReference<>();
        context.worker().execute(() -> {
            try {
                ExchangeComparison.Session created = comparison.open(target, value -> {
                    // Coalesce bursts of ticks into one update per pulse.
                    if (pending.getAndSet(value) == null) {
                        Platform.runLater(() -> {
                            ExchangeBoard latest = pending.getAndSet(null);
                            if (!closed && version == request && latest != null) show(latest);
                        });
                    }
                });
                Platform.runLater(() -> {
                    if (closed || version != request) context.worker().execute(created::close);
                    else session = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && version == request) failed(failure); });
            }
        });
    }

    private void failed(Throwable failure) {
        String reason = InstrumentText.failure(failure);
        empty.show(Icons.ALERT, "Die Handelsplätze konnten nicht geladen werden.").reason(reason).action("Erneut versuchen", this::restart);
        if (board != null) say("Die Anzeige ist veraltet: " + reason);
    }

    private void retire() {
        ExchangeComparison.Session previous = session;
        session = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    private void show(ExchangeBoard value) {
        board = before == null ? value : over(before, value);
        if (value.rows().stream().noneMatch(row -> row.freshness() == Freshness.WAITING)) before = null;
        StaleData.mark(table.node(), false);
        if (value.rows().isEmpty()) empty.show(Icons.EXCHANGE, "Für diesen Wert kennt der Broker keinen Handelsplatz.").action(null, null);
        ask();
    }

    private static ExchangeBoard over(ExchangeBoard before, ExchangeBoard now) {
        List<VenueQuote> rows = now.rows().stream().map(row -> row.freshness() != Freshness.WAITING ? row
                : before.row(row.listing().id()).filter(old -> old.snapshot().isPresent())
                .map(old -> new VenueQuote(old.listing(), old.snapshot(), Freshness.STALE, Optional.empty())).orElse(row)).toList();
        return new ExchangeBoard(now.instrument(), rows, now.asOf());
    }

    /** Prices grow old and venues close without a word from anybody. */
    private void lookAgain() {
        ExchangeComparison.Session current = session;
        long request = version;
        if (current == null) return;
        context.worker().execute(() -> {
            ExchangeBoard now = current.board();
            Platform.runLater(() -> { if (!closed && version == request) show(now); });
        });
    }

    // ── The answer ─────────────────────────────────────────────

    /** Compare again, now or as soon as the last answer has stood a moment. */
    private void ask() {
        asked = true;
        if (!closed && !answering && calm.getStatus() != Animation.Status.RUNNING) answer();
    }

    private void answer() {
        asked = false;
        if (closed || board == null) return;
        answering = true;
        QuoteChoices.Values values = choices.current();
        OrderAmount wanted = amount();
        // The number of pieces stays while it still fits the sum, so that the figures can be read.
        BigDecimal same = result != null && result.answer().instrument().id().equals(board.instrument().id()) && result.answer().order().side() == values.side()
                ? result.answer().order().quantity() : null;
        Question question = new Question(version, board, values.side(), wanted, same, link == null ? ProductLink.itself(board.instrument()) : link, groupListing);
        context.worker().execute(() -> {
            Result found = null;
            try {
                found = compare(question);
            } catch (RuntimeException failure) {
                System.getLogger(ExchangesPanel.class.getName()).log(System.Logger.Level.WARNING, "Handelsplätze nicht verglichen", failure);
            }
            Result latest = found;
            Platform.runLater(() -> {
                answering = false;
                if (closed) return;
                if (latest != null && question.version() == version) show(latest);
                calm.playFromStart();
            });
        });
    }

    private Result compare(Question question) {
        ExchangeBoard rows = question.board();
        Instant now = rows.asOf();
        BigDecimal price = offers.piece(rows, question.side()).map(Money::amount).orElse(null);
        VenueOffers.Answer answer = offers.compare(rows, VenueOffers.Order.of(question.link(), question.side(), question.amount().at(price, question.before())));
        ProductLink about = question.link();
        // What moves a product decides when it is quoted closely; while that is unknown nothing can be said.
        Optional<HomeExchange> home = about.product() && !about.known() ? Optional.empty()
                : HomeExchange.of(about.subject(), about.product() ? about.listing().stream().toList() : rows.rows().stream().map(VenueQuote::listing).toList(), now);
        home.ifPresent(exchange -> answer.rows().stream().filter(offer -> offer.standing() == VenueOffer.Standing.NOW || offer.standing() == VenueOffer.Standing.PARTLY)
                .forEach(offer -> remember(offer, !exchange.closed(), now)));
        return new Result(answer, VenueAnswer.of(answer, question.chosen(), about, home, spreads, zone));
    }

    private void remember(VenueOffer offer, boolean homeOpen, Instant now) {
        Optional<Quote> bid = offer.quote().bid(), ask = offer.quote().ask();
        if (bid.isPresent() && ask.isPresent()) spreads.observe(offer.listing(), homeOpen, bid.get(), ask.get(), now);
    }

    private void show(Result found) {
        result = found;
        ListingId best = found.words().offer().map(offer -> offer.listing().id()).orElse(null);
        card.show(found.words(), best != null && best.equals(groupListing), found.answer().feesMissing());
        table.show(found.answer(), table.clicked().isPresent() ? null : groupListing);
        if (table.node().getItems().isEmpty() && !found.answer().rows().isEmpty()) {
            empty.show(Icons.FILTER, "Gerade hat kein Handelsplatz einen aktuellen Kurs.").action("Alle zeigen", () -> choices.change(values -> values.withCurrentOnly(false)));
        }
        showStatus();
    }

    /** Below the table stands only what the user would miss: which rate was used, what is hidden, what is wrong. */
    private void showStatus() {
        if (result == null || Offline.is(context.connection())) {
            say("");
            return;
        }
        Set<String> notes = new LinkedHashSet<>();
        for (VenueOffer offer : result.answer().rows()) {
            offer.value().ifPresent(value -> {
                if (value.rate().isEmpty()) notes.add(rates.missing(value.volume().currency(), result.answer().currency()));
                else value.rate().filter(rate -> !rate.same()).map(ExchangeRate::describe).ifPresent(notes::add);
            });
        }
        notes.remove("");
        long hidden = result.answer().rows().size() - table.node().getItems().size();
        if (hidden > 0) notes.add(hidden == 1 ? "1 Platz ohne aktuellen Kurs ausgeblendet" : hidden + " Plätze ohne aktuellen Kurs ausgeblendet");
        say(String.join(" · ", notes));
    }

    private void say(String text) {
        status.setText(text);
        status.setVisible(!text.isEmpty());
    }

    // ── What a click does ──────────────────────────────────────

    /** Chart and order go to this venue; they follow the window's group, and the common one when it shows the same security. */
    private void take(Listing listing) {
        if (workspace == null || instrument == null) return;
        String group = state.selectionGroup();
        if (!listing.id().equals(groupListing)) {
            // The workspace does not echo a selection back to its source panel; remember it here.
            groupListing = listing.id();
            workspace.execute(new WorkspaceCommand.SelectListing(group, listing, null, state.panelId()));
            table.select(groupListing);
            ask();
        }
        if (group.equals(WorkspaceState.DEFAULT_GROUP)) return;
        boolean same = workspace.selection(WorkspaceState.DEFAULT_GROUP).filter(selection -> selection.instrument() != null
                && selection.instrument().id().equals(instrument.id()) && !listing.equals(selection.listing())).isPresent();
        if (same) workspace.execute(new WorkspaceCommand.SelectListing(WorkspaceState.DEFAULT_GROUP, listing, null, state.panelId()));
    }

    private void takeBest() {
        if (result != null) result.words().offer().ifPresent(offer -> take(offer.listing()));
    }

    private void orderBest() {
        if (result != null) result.words().offer().ifPresent(this::prepare);
    }

    private void prepare(VenueOffer offer) {
        if (instrument == null || result == null) return;
        take(offer.listing());
        OrderHandOver.prepare(workspace, instrument, offer.listing(), result.answer().order().side(), result.answer().order().quantity(),
                offer.price().map(Quote::price).orElse(null));
    }

    /** A new, independent chart window of this instrument on the chosen venue; no other window changes. */
    private void openChart(VenueOffer offer) {
        if (instrument != null && workspace != null) {
            workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, offer.listing()));
        }
    }

    private void confirmFees() {
        TariffView.open(root.getScene() == null ? null : root.getScene().getWindow(), context.trading().mode(), clock, () -> Platform.runLater(this::ask));
    }

    private ContextMenu rowMenu() {
        ContextMenu menu = new ContextMenu();
        MenuItem order = new MenuItem(), chart = new MenuItem("Chart mit diesem Platz öffnen");
        order.setOnAction(event -> table.clicked().ifPresent(this::prepare));
        chart.setOnAction(event -> table.clicked().ifPresent(this::openChart));
        menu.getItems().addAll(order, chart);
        menu.setOnShowing(event -> order.setText(choices.current().side() == Side.BUY ? "Kauf hier vorbereiten" : "Verkauf hier vorbereiten"));
        InstrumentActions.attach(context.research(), menu, () -> table.clicked().filter(offer -> instrument != null)
                .map(offer -> new InstrumentActions.Target(instrument, offer.listing(), offer.price().map(Quote::price).orElse(null), PanelKind.EXCHANGES, root)));
        return menu;
    }

    @Override public void close() {
        closed = true;
        version++;
        ages.stop();
        calm.stop();
        watching.forEach(Subscription::close);
        context.connection().stateProperty().removeListener(connectionListener);
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().removeListener(depotListener);
        retire();
    }
}
