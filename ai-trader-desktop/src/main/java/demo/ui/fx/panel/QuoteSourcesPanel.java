package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.PriceOrigin;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequests;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.settings.SettingsWindow;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Whether the price on screen can be trusted, for whoever asks: who makes it, how old it is, why the program takes the one of
 * this venue and whether the others agree ({@link OriginCard}), and below it what all of them say ({@link SourceTable}). The
 * window "Kurse" leads here with its last line.
 *
 * <p>When the connection is lost, the last answers stay, greyed.
 */
public final class QuoteSourcesPanel implements WorkspacePanel {
    private static final Duration AGES = Duration.seconds(5), AGAIN = Duration.seconds(15);
    /** How often others than the venues are asked. */
    private static final java.time.Duration ELSEWHERE = java.time.Duration.ofSeconds(15);
    /** The titles and three rows: in a low window the answers above make room for them. */
    private static final double TABLE = 104;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final MarketDataAggregation aggregation;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final ExchangeComparison comparison;
    private final CurrencyRates rates;
    private final ProductLinks links;
    private final QuoteChoices choices;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.QUOTE_SOURCES.label());
    private final BorderPane content = new BorderPane();
    private final EmptyState empty = new EmptyState(Icons.INDEX, "Noch kein Wert gewählt.");
    private final StackPane root = new StackPane(content, empty);
    private final OriginCard card;
    private final SourceTable table;
    private final Label status = new Label();
    private final CalmPicture screen = new CalmPicture(this::render);
    private final Timeline ages = new Timeline(new KeyFrame(AGES, event -> screen.ask()));
    private final PauseTransition again = new PauseTransition(AGAIN);
    private final ChangeListener<ConnectionController.State> connectionListener = (observable, before, value) -> connectionChanged(value);
    private final List<Subscription> watching = new ArrayList<>();
    private final LiveFeeds feeds;
    /** Others than the venues. That they do not answer is no reason to say that something is wrong. */
    private final LiveFeeds elsewhere;
    private final ShareBehind behind;
    private PanelState state;
    private Instrument instrument;
    private Listing listing;
    private ProductLink link;
    private ExchangeBoard board;
    /** What was there before asking again; see {@link ExchangeBoard#over}. */
    private ExchangeBoard before;
    private ConsolidatedPrice others;
    private boolean stale, closed;

    /** @param aggregation who else knows a price; it is closed with the window */
    public QuoteSourcesPanel(PanelState state, DesktopContext context, FxWorkspace workspace, MarketDataAggregation aggregation) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        this.aggregation = aggregation;
        clock = context.trading().environment().clock();
        comparison = new ExchangeComparison(context.overview()::listings, context.overview()::subscribeMarketData, clock, ExchangeComparison.DEFAULT_STALE_AFTER);
        rates = context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        choices = context.research().find(QuoteChoices.class).orElseGet(QuoteChoices::fresh);
        feeds = new LiveFeeds(context.worker(), this::failed);
        elsewhere = new LiveFeeds(context.worker(), failure -> { });
        behind = new ShareBehind(context, screen::ask);
        card = new OriginCard(context.research().find(SettingsWindow.class).isPresent() ? this::openSettings : null, this::openShare);
        table = new SourceTable(new PriceMenu(context.research(), this::pointed, this::prepare), this::take, zone);
        status.setId("origin-status");
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.managedProperty().bind(status.visibleProperty());
        card.maxHeightProperty().bind(Bindings.createDoubleBinding(() -> Math.max(0, content.getHeight() - (table.node().isVisible() ? TABLE : 0)),
                content.heightProperty(), table.node().visibleProperty()));
        content.setTop(card);
        content.setCenter(table.node());
        content.setBottom(status);
        content.setMinSize(0, 0);
        content.getStyleClass().add("price-origin");
        again.setOnFinished(event -> { if (!Offline.is(context.connection())) restart(); });
        watching.add(rates.onChange(() -> Platform.runLater(screen::ask)));
        watching.add(links.onChange(found -> Platform.runLater(() -> linked(found))));
        context.connection().stateProperty().addListener(connectionListener);
        ages.setCycleCount(Animation.INDEFINITE);
        ages.play();
        restart();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        Instrument next = selection == null ? null : selection.instrument();
        boolean another = next == null || instrument == null || !next.id().equals(instrument.id());
        instrument = next;
        listing = selection == null ? null : selection.listing();
        if (!another) {
            // Every venue is on screen already; only the one that is asked about is another one.
            screen.now();
            return;
        }
        link = next == null ? null : links.focus(next);
        behind.about(link);
        board = null;
        others = null;
        restart();
    }

    @Override public void refresh() {
        restart();
    }

    // ── Prices ─────────────────────────────────────────────────

    private void linked(ProductLink found) {
        if (closed || instrument == null || !found.instrument().id().equals(instrument.id())) return;
        link = found;
        behind.about(found);
        screen.ask();
    }

    private void connectionChanged(ConnectionController.State value) {
        if (value == ConnectionController.State.RECONNECTING && board != null) {
            behind.follow();
            stale = true;
            say("Verbindung wird wiederhergestellt");
            screen.now();
        } else {
            restart();
        }
    }

    /** Asks everybody again. What was said before stays, greyed, until something new arrives. */
    private void restart() {
        feeds.end();
        elsewhere.end();
        again.stop();
        before = board;
        stale = board != null;
        say("");
        empty.action(null, null).reason(null);
        if (instrument == null) {
            empty.show(Icons.INDEX, "Noch kein Wert gewählt.");
        } else if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Kurse");
            say(context.connection().state() == ConnectionController.State.CONNECTING ? "Verbindung wird aufgebaut" : "Nicht verbunden");
        } else {
            empty.loading("Kurse werden geladen …");
            Instrument target = instrument;
            feeds.<ExchangeBoard>follow((value, failure) -> comparison.open(target, value), this::received);
            elsewhere.<ConsolidatedPrice>follow((value, failure) -> aggregation.follow(UnderlyingRequests.forInstrument(context.trading().data(), context.trading().derivatives(),
                    InstrumentRef.of(target)), ELSEWHERE, value), price -> {
                others = price;
                screen.ask();
            });
        }
        behind.follow();
        screen.now();
    }

    private void received(ExchangeBoard now) {
        board = before == null ? now : now.over(before);
        if (now.complete()) before = null;
        if (now.rows().stream().anyMatch(row -> row.freshness() != Freshness.WAITING)) stale = false;
        if (now.rows().isEmpty()) empty.show(Icons.INDEX, "Für diesen Wert kennt der Broker keinen Handelsplatz.");
        screen.ask();
    }

    private void failed(Throwable failure) {
        empty.show(Icons.ALERT, "Die Kurse konnten nicht geladen werden.").reason(InstrumentText.failure(failure)).action("Erneut versuchen", this::restart);
        stale = true;
        say("Gerade kommen keine neuen Kurse an");
        again.playFromStart();
        screen.now();
    }

    // ── The picture ────────────────────────────────────────────

    private void render() {
        boolean known = listing != null && board != null && board.rows().stream().anyMatch(row -> row.freshness() != Freshness.WAITING);
        content.setVisible(known);
        empty.setVisible(!known);
        if (!known) return;
        Instant now = clock.instant();
        PriceOrigin origin = PriceOrigin.of(new PriceOrigin.Known(link == null ? ProductLink.itself(instrument) : link, listing, board.rows(), others, behind.price(),
                context.listingPreference() instanceof Defaults defaults ? defaults.policy() : null, rates,
                context.trading().mode() == TradingMode.DEMO ? "" : "comdirect",
                context.listingPreference() instanceof Defaults defaults ? defaults.compared(instrument) : List.of()), now, zone);
        card.show(origin);
        table.node().setVisible(origin.rows().size() > 1);
        table.show(origin.rows(), listing.id(), now);
        StaleData.mark(content, stale);
    }

    private void say(String trouble) {
        status.setText(trouble);
        status.setVisible(!trouble.isEmpty());
    }

    // ── What a click does ──────────────────────────────────────

    /** Another venue: this window asks about its price now, and chart and order go there. */
    private void take(Listing venue) {
        if (instrument == null) return;
        ListingId shownBefore = listing == null ? null : listing.id();
        listing = venue;
        VenueHandOver.take(workspace, state, instrument, shownBefore, venue);
        if (!venue.id().equals(shownBefore)) screen.now();
    }

    private void openShare() {
        if (link != null) link.underlying().ifPresent(share -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.QUOTE_SOURCES, share, link.listing().orElse(null))));
    }

    private void openSettings() {
        context.research().find(SettingsWindow.class).ifPresent(window -> window.show(root.getScene() == null ? null : root.getScene().getWindow(), "venue"));
    }

    /** What the menu is about; at a source that is no venue only the security. */
    private Optional<InstrumentActions.Target> pointed() {
        if (instrument == null || listing == null) return Optional.empty();
        return table.pointed().map(row -> new InstrumentActions.Target(instrument, row.listing().orElse(listing),
                row.listing().isEmpty() || instrument.isIndex() ? null : row.price().orElse(null), PanelKind.QUOTE_SOURCES, root));
    }

    private void prepare(Side side, BigDecimal limit) {
        Listing venue = pointed().map(InstrumentActions.Target::listing).orElse(listing);
        if (instrument == null || venue == null) return;
        String currency = venue.currency() == null || venue.currency().isBlank() ? "EUR" : venue.currency();
        BigDecimal euros = rates.convert(new Money(limit, currency), "EUR").map(Money::amount).orElse(limit);
        OrderHandOver.prepare(workspace, instrument, venue, side, choices.current().amount().map(amount -> amount.at(euros, null)).orElse(null), limit);
    }

    @Override public void close() {
        closed = true;
        ages.stop();
        screen.stop();
        again.stop();
        watching.forEach(Subscription::close);
        context.connection().stateProperty().removeListener(connectionListener);
        feeds.close();
        elsewhere.close();
        behind.close();
        aggregation.close();
    }
}
