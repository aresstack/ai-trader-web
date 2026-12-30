package demo.ui.fx.panel;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueNow;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.exchanges.VenueSession;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.timesales.QuoteTrail;
import com.aresstack.aitrader.application.timesales.TimeAndSalesProjection;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Row;
import com.aresstack.aitrader.application.timesales.TradeFeed;
import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.application.timesales.TradeFlow;
import com.aresstack.aitrader.application.timesales.TradeText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.toolwindow.Icons;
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
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Who is buying and selling right now: the single trades of the window's venue, the newest first. Above them stands what the last
 * minutes come to and who was in a hurry, below them which time and which trades are shown. A click on a trade draws its price
 * into the charts of the security.
 *
 * <p>Hardly anybody trades a warrant at an exchange, and nobody reports what its issuer sells. Then the issuer's bid and ask stand
 * above, and the trades of the share behind it are one click away. When the connection is lost, the last list stays, greyed.
 */
final class TimeAndSalesPanel implements WorkspacePanel {
    private static final List<BigDecimal> SIZES = List.of(BigDecimal.valueOf(100), BigDecimal.valueOf(500), BigDecimal.valueOf(1000),
            BigDecimal.valueOf(5000), BigDecimal.valueOf(10000));
    private static final Duration AGES = Duration.seconds(5), AGAIN = Duration.seconds(15);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final ProductLinks links;
    private final SpreadMemory spreads;
    private final QuoteChoices choices;
    private final CurrencyRates rates;
    private final PriceLines priceLines;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.TIME_AND_SALES.label());
    private final BorderPane root = new BorderPane();
    private final FlowBand flowBand = new FlowBand();
    private final QuoteBand quoteBand = new QuoteBand();
    private final VenueWords words = new VenueWords("trades");
    private final UnderlyingLink underlying;
    private final IndexProducts products;
    private final VBox quoted = new VBox(quoteBand, words);
    /** What stands there instead of the list, and in the list when the filter leaves nothing of it. */
    private final EmptyState empty = new EmptyState(Icons.CLOCK, "Noch kein Wert gewählt."), none = new EmptyState(Icons.FILTER, "");
    private final TradeTable table;
    private final ChoiceMenu<TimeAndSalesWindow> period = new ChoiceMenu<>("Welcher Zeitraum gezeigt wird");
    private final ChoiceMenu<TradeFilter> filter = new ChoiceMenu<>("Welche Umsätze gezeigt werden");
    private final Label count = new Label(), status = new Label();
    private final Tooltip limited = new Tooltip("Dein Broker liefert höchstens so viele auf einmal. Es werden die neuesten gezeigt.");
    private final QuestionLine below;
    private final VenueChoice venueChoice;
    private final CalmPicture screen = new CalmPicture(this::render);
    private final Timeline ages = new Timeline(new KeyFrame(AGES, event -> screen.ask()));
    private final PauseTransition again = new PauseTransition(AGAIN);
    private final ChangeListener<ConnectionController.State> connectionListener = (observable, before, value) -> connectionChanged(value);
    private final List<Subscription> watching = new ArrayList<>();
    private final LiveFeeds feeds;
    /** Bid and ask of the venue for as long as they were watched without a gap. */
    private QuoteTrail quotes = new QuoteTrail();
    private PanelState state;
    private PanelSettings.TimeAndSalesSettings settings = PanelSettings.TimeAndSalesSettings.defaults();
    private Instrument instrument;
    private Listing listing;
    private ProductLink link;
    /** What the venue has sent for {@link #listing}, and the list made of it; both stay while the same venue is asked again. */
    private TickHistorySnapshot sent;
    private TimeAndSalesView view;
    /** When the chosen time began as the venue was asked; it begins anew with every trading day. */
    private Instant began;
    private MarketDataSnapshot quote;
    private TradeFlow.Span span;
    private boolean unread, stale, closed;
    /** Why nothing new arrives; empty while all is well. */
    private String trouble = "";
    private AtomicReference<TradeFeed> feed = new AtomicReference<>();
    /** The trade whose price the charts show, with its venue; read by them on their own threads. */
    private volatile Mark mark;

    private record Mark(Listing listing, PriceLines.Line line) {
    }

    TimeAndSalesPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        feeds = new LiveFeeds(context.worker(), this::failed);
        clock = context.trading().environment().clock();
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        spreads = context.research().find(SpreadMemory.class).orElseGet(SpreadMemory::fresh);
        choices = context.research().find(QuoteChoices.class).orElseGet(QuoteChoices::fresh);
        rates = context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        priceLines = context.research().findOr(PriceLines.class, new PriceLines());
        underlying = new UnderlyingLink(workspace, PanelKind.TIME_AND_SALES, "Umsätze");
        products = new IndexProducts(context, workspace);
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> show(instrument, venue));
        table = new TradeTable(none, new PriceMenu(context.research(), this::clicked, this::prepare), zone);
        quoteBand.setOnPrice(QuoteBand::meets, this::prepare);
        table.setOnMarked(row -> mark(row.orElse(null)));
        period.setId("trades-period");
        period.setAccessibleText("Zeitraum");
        period.add(TimeAndSalesWindow.TEN_MINUTES, "10 Minuten").add(TimeAndSalesWindow.SIXTY_MINUTES, "1 Stunde").add(TimeAndSalesWindow.TODAY, "Heute")
                .add(TimeAndSalesWindow.SINCE_YESTERDAY, "Seit gestern");
        period.setOnChosen(value -> configure(value, null));
        filter.setId("trades-filter");
        filter.setAccessibleText("Welche Umsätze");
        filter.add(TradeFilter.ALL, "Alle").add(TradeFilter.LARGE, "Nur große");
        SIZES.forEach(size -> filter.add(TradeFilter.from(size), from(size)));
        filter.setOnChosen(value -> configure(null, value));
        none.action("Alle zeigen", () -> configure(null, TradeFilter.ALL));
        count.setId("trades-count");
        count.setWrapText(true);
        HBox controls = new HBox(6, period, filter);
        controls.setAlignment(Pos.CENTER_LEFT);
        below = new QuestionLine(controls, count);
        below.getStyleClass().add("depth-question");
        status.setId("trades-status");
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        for (Node part : List.of(flowBand, quoted, below, status)) part.managedProperty().bind(part.visibleProperty());
        root.setTop(new VBox(flowBand, quoted));
        root.setCenter(new StackPane(table.node(), empty));
        root.setBottom(new VBox(below, status));
        again.setOnFinished(event -> { if (!Offline.is(context.connection())) restart(); });
        watching.add(links.onChange(found -> Platform.runLater(() -> linked(found))));
        watching.add(priceLines.register(this::lines));
        context.connection().stateProperty().addListener(connectionListener);
        ages.setCycleCount(Animation.INDEFINITE);
        ages.play();
        apply(state);
        restart();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return List.of(venueChoice);
    }

    @Override public List<MenuItem> options() {
        return List.of(table.columns().menu());
    }

    @Override public void refresh() {
        restart();
    }

    @Override public void selectionChanged(Selection selection) {
        venueChoice.show(selection);
        show(selection == null ? null : selection.instrument(), selection == null ? null : selection.listing());
    }

    // ── Choices ────────────────────────────────────────────────

    private static String from(BigDecimal pieces) {
        return "Ab " + QuoteText.pieces(pieces) + " Stück";
    }

    private void configure(TimeAndSalesWindow window, TradeFilter shown) {
        workspace.execute(new WorkspaceCommand.ConfigureTimeAndSales(state.panelId(), window, shown));
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        PanelSettings.TimeAndSalesSettings next = updated.settings() instanceof PanelSettings.TimeAndSalesSettings value ? value
                : PanelSettings.TimeAndSalesSettings.defaults();
        boolean another = next.window() != settings.window();
        settings = next;
        period.setWanted(next.window());
        if (!filter.available(next.filter())) filter.add(next.filter(), from(next.filter().minimum()));
        filter.setWanted(next.filter());
        if (another) restart();
        else screen.now();
    }

    // ── What is shown ──────────────────────────────────────────

    private void show(Instrument next, Listing venue) {
        boolean another = next == null || instrument == null || !next.id().equals(instrument.id());
        boolean sameVenue = !another && venue != null && listing != null && venue.id().equals(listing.id());
        boolean first = another && instrument == null && next == null;
        instrument = next;
        listing = venue;
        if (sameVenue || first) return;
        if (another) {
            link = next == null ? null : links.focus(next);
            underlying.about(link);
        }
        sent = null;
        view = null;
        quote = null;
        span = null;
        quotes = new QuoteTrail();
        table.clear();
        mark(null);
        restart();
    }

    private void linked(ProductLink found) {
        if (closed || instrument == null || !found.instrument().id().equals(instrument.id())) return;
        link = found;
        underlying.about(found);
        screen.ask();
    }

    private void connectionChanged(ConnectionController.State value) {
        quotes.interrupted();
        if (value == ConnectionController.State.RECONNECTING && (view != null || quote != null)) {
            stale = true;
            trouble = "Verbindung wird wiederhergestellt";
            screen.now();
        } else {
            restart();
        }
    }

    /** Asks the venue again. What it said before stays, greyed, until something new arrives. */
    private void restart() {
        feeds.end();
        again.stop();
        stale = view != null;
        trouble = "";
        empty.action(null, null).reason(null);
        if (instrument == null) {
            empty.show(Icons.CLOCK, "Noch kein Wert gewählt.");
        } else if (instrument.isIndex()) {
            empty.show(Icons.CLOCK, "Einen Index handelt niemand direkt.").reason("Umsätze gibt es bei den Aktien darin und bei Produkten darauf.")
                    .action(products.name(), () -> products.open(instrument, listing));
        } else if (context.timeAndSales() == null) {
            empty.show(Icons.CLOCK, "Diese Datenquelle liefert keine einzelnen Umsätze.");
        } else if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Die Umsätze");
            trouble = context.connection().state() == ConnectionController.State.CONNECTING ? "Verbindung wird aufgebaut" : "Nicht verbunden";
        } else if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
        } else {
            empty.loading("Umsätze werden geladen …");
            Listing target = listing;
            Instrument security = instrument;
            TimeAndSalesWindow window = settings.window();
            began = context.timeAndSales().start(security, target, window);
            QuoteTrail trail = quotes;
            AtomicReference<TradeFeed> trades = new AtomicReference<>();
            feed = trades;
            feeds.<MarketDataSnapshot>follow((value, failure) -> context.overview().subscribeMarketData(target, snapshot -> {
                // Every quote counts for the side of a trade, not only the last one before a picture.
                trail.add(snapshot);
                value.accept(snapshot);
            }, failure), this::priced);
            feeds.<TickHistorySnapshot>follow((value, failure) -> {
                trades.set(context.timeAndSales().follow(security, target, window, context.worker(), value, failure));
                return trades.get();
            }, this::received);
        }
        screen.now();
    }

    private void received(TickHistorySnapshot snapshot) {
        if (listing == null || !snapshot.listing().id().equals(listing.id())) return;
        sent = snapshot;
        unread = true;
        stale = false;
        trouble = "";
        screen.ask();
    }

    private void priced(MarketDataSnapshot snapshot) {
        if (listing == null || !snapshot.listing().id().equals(listing.id())) return;
        quote = snapshot;
        TradeFeed trades = feed.get();
        if (trades != null) snapshot.last().map(MarketDataSnapshot.Quote::time).ifPresent(trades::traded);
        screen.ask();
    }

    private void failed(Throwable failure) {
        empty.show(Icons.ALERT, "Die Umsätze konnten nicht geladen werden.").reason(InstrumentText.failure(failure)).action("Erneut versuchen", this::restart);
        stale = true;
        trouble = "Gerade kommen keine neuen Umsätze an";
        again.playFromStart();
        screen.now();
    }

    // ── The picture ────────────────────────────────────────────

    private void render() {
        if (sent != null) {
            Instant begins = context.timeAndSales().start(instrument, listing, settings.window());
            if (!minutes() && !stale && !begins.equals(began)) {
                // Another trading day has begun.
                restart();
                return;
            }
            if (unread || minutes() && !begins.equals(view.since())) view = TimeAndSalesProjection.project(sent, quotes, settings.window(), begins);
            unread = false;
        }
        Instant now = clock.instant();
        boolean traded = view != null && !view.rows().isEmpty(), product = link != null && link.product();
        VenueSession session = VenueSession.at(instrument, listing, now);
        Optional<TradeFlow> flow = traded && !product ? TradeFlow.of(view, settings.window(), now, !session.closed(), zone, span) : Optional.empty();
        flow.ifPresent(sum -> {
            span = sum.span();
            flowBand.show(sum, settings.window(), currency(), now, zone);
        });
        flowBand.setVisible(flow.isPresent());
        // A price is of use where nobody trades; for a share the list itself shows it.
        boolean priced = flow.isEmpty() && quote != null && (product || view != null && !traded);
        quoted.setVisible(priced);
        Optional<VenueNow> venue = priced ? Optional.of(price(now)) : Optional.empty();
        // Where nobody trades, the way to the share stands in the middle of the window, below why there is nothing.
        boolean nothing = view != null && !traded && !stale;
        List<Node> place = (traded ? words : empty).getChildren();
        if (!place.contains(underlying)) place.add(underlying);
        underlying.offered(traded || nothing);
        table.node().setVisible(traded);
        empty.setVisible(!traded);
        if (traded) renderTrades(now);
        else table.clear();
        if (nothing) nothing(venue, now);
        // Where nobody has traded for a week, neither another time nor a filter leads anywhere.
        below.setVisible(traded || view != null && minutes());
        if (view != null) renderPeriod(now);
        for (Node part : List.of(flowBand, quoted, table.node())) StaleData.mark(part, stale && view != null);
        say(view == null ? "" : state(session, now));
    }

    /** Whether the chosen time moves on with the clock. */
    private boolean minutes() {
        return settings.window().minutes();
    }

    private String currency() {
        return listing == null || listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
    }

    private void renderTrades(Instant now) {
        List<Row> rows = view.rows(settings.filter());
        if (rows.isEmpty()) none.show(Icons.FILTER, settings.filter().largeOnly() ? "Kein Umsatz war auffällig groß." : "Keine Umsätze ab " + QuoteText.pieces(settings.filter().minimum()) + " Stück.");
        table.show(view, rows, currency(), now);
    }

    /** The day behind "today" is another one until trading begins, and on days without it; the choice names it. */
    private void renderPeriod(Instant now) {
        period.setAvailable(TimeAndSalesWindow.TODAY, true, period(TimeAndSalesWindow.TODAY, now), "");
        period.setAvailable(TimeAndSalesWindow.SINCE_YESTERDAY, true, period(TimeAndSalesWindow.SINCE_YESTERDAY, now), "");
        count.setText(view.rows().isEmpty() ? "" : TradeText.count(view, table.node().getItems().size(), period(settings.window(), now),
                context.timeAndSales().start(instrument, listing, settings.window()), now, zone));
    }

    private String period(TimeAndSalesWindow window, Instant now) {
        return TradeText.period(window, context.timeAndSales().day(instrument, listing, window), now, zone);
    }

    /** Bid and ask of the venue and whether they hold; the usual gap is learnt from them on the way. */
    private VenueNow price(Instant now) {
        VenueQuote venue = VenueQuote.of(listing, quote, now);
        VenueNow said = VenueNow.of(venue, link == null ? ProductLink.itself(instrument) : link, spreads, now, zone);
        quoteBand.show(listing, quote.bid(), quote.ask());
        quoteBand.explain("Spanne: der Abstand zwischen Geld und Brief. So viel verlierst du je Stück, wenn du kaufst und sofort wieder verkaufst.");
        words.show(said);
        return said;
    }

    /** Why there is no list, and where to find one. */
    private void nothing(Optional<VenueNow> venue, Instant now) {
        boolean product = link != null && link.product(), direct = venue.filter(VenueNow::direct).isPresent();
        Optional<MarketDataSnapshot.Quote> last = Optional.ofNullable(quote).flatMap(MarketDataSnapshot::last).filter(trade -> trade.time() != null && trade.price().signum() > 0);
        empty.show(Icons.CLOCK, direct ? TradeText.unpublished(product, listing.venue())
                : TradeText.nothing(settings.window(), last.map(MarketDataSnapshot.Quote::time).orElse(null), now));
        empty.reason(direct ? null : last.map(trade -> TradeText.lastTrade(trade.price(), currency(), trade.time(), now, zone)).orElse(null));
        if (underlying.words().isEmpty() && !venueChoice.isDisabled()) empty.action("Anderen Handelsplatz wählen", venueChoice::show);
        else empty.action(null, null);
    }

    /** What stands in the last line: only what the user would miss, such as late trades or a closed exchange. */
    private String state(VenueSession session, Instant now) {
        Optional<Instant> last = view.lastTrade();
        if (!trouble.isEmpty()) return trouble + last.map(time -> " · Stand " + QuoteText.moment(time, now, zone)).orElse("");
        if (session.closed() && !quoted.isVisible()) return VenueNow.closed(instrument, listing, now, zone).orElse("");
        return last.isPresent() && quote != null && "verzögert".equals(InstrumentText.priceAge(quote.quality())) ? "Die Umsätze kommen hier verzögert an." : "";
    }

    private void say(String text) {
        status.setText(text);
        status.setVisible(!text.isEmpty());
        count.setTooltip(view != null && view.cutOff() ? limited : null);
    }

    // ── The marked trade in the charts ─────────────────────────

    private void mark(Row row) {
        Mark next = row == null || listing == null ? null
                : new Mark(listing, new PriceLines.Line(state.panelId(), PriceLines.Kind.IDEA, row.price(), TradeText.mark(row, clock.instant(), zone), false));
        if (Objects.equals(next, mark)) return;
        mark = next;
        priceLines.changed();
    }

    private List<PriceLines.Line> lines(Instrument charted, Listing venue) {
        Mark now = mark;
        // At another venue the price is about the same, as long as it is the same money.
        return now == null || !now.listing().instrumentId().equals(charted.id()) || venue != null && !venue.currency().equalsIgnoreCase(now.listing().currency())
                ? List.of() : List.of(now.line());
    }

    // ── The user's order ───────────────────────────────────────

    private Optional<InstrumentActions.Target> clicked() {
        return Optional.ofNullable(instrument).map(security -> new InstrumentActions.Target(security, listing, table.marked().map(Row::price).orElse(null),
                PanelKind.TIME_AND_SALES, root));
    }

    private void prepare(Side side, BigDecimal limit) {
        if (instrument == null || listing == null) return;
        BigDecimal euros = rates.convert(new Money(limit, currency()), "EUR").map(Money::amount).orElse(limit);
        OrderHandOver.prepare(workspace, instrument, listing, side, choices.current().amount().map(amount -> amount.at(euros, null)).orElse(null), limit);
    }

    @Override public void close() {
        closed = true;
        ages.stop();
        screen.stop();
        again.stop();
        venueChoice.close();
        watching.forEach(Subscription::close);
        context.connection().stateProperty().removeListener(connectionListener);
        feeds.close();
    }
}
