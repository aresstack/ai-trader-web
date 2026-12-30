package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.HomeExchange;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.QuoteFacts;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.exchanges.VenueHistory;
import com.aresstack.aitrader.application.exchanges.VenueNow;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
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
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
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
 * What the window's security is worth right now, on one card ({@link QuoteCard}): the price and what it has moved, bid, ask and
 * the gap, where the price lies in its day and its year, and whether more is traded than usual. For a warrant it also says
 * whether the issuer quotes, what the share behind it does and how much time and movement it still needs. A click on bid or ask
 * prepares an order, which is never sent from here; the last line tells how old the price is and leads to where it comes from.
 *
 * <p>When the connection is lost, the last price stays, greyed.
 */
final class QuotePanel implements WorkspacePanel {
    private static final Duration AGES = Duration.seconds(5), AGAIN = Duration.seconds(15);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final CurrencyRates rates;
    private final ProductLinks links;
    private final QuoteChoices choices;
    private final SpreadMemory spreads;
    private final VenueHistories histories;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.QUOTE.label());
    private final BorderPane root = new BorderPane();
    private final UnderlyingRow underlying;
    /** How much time and movement a warrant still needs; nothing for a share. */
    private final ProductView product;
    private final QuoteCard card;
    private final EmptyState empty = new EmptyState(Icons.INDEX, "Noch kein Wert gewählt.");
    private final Hyperlink origin = new Hyperlink();
    private final MenuItem looks = new MenuItem("Farben und Aufleuchten …");
    private final VenueChoice venueChoice;
    private final CalmPicture screen = new CalmPicture(this::render);
    private final Timeline ages = new Timeline(new KeyFrame(AGES, event -> screen.ask()));
    private final PauseTransition again = new PauseTransition(AGAIN);
    private final ChangeListener<ConnectionController.State> connectionListener = (observable, before, value) -> connectionChanged(value);
    private final List<Subscription> watching = new ArrayList<>();
    /** The venue of the window, and apart from it the share behind a warrant: that one stays the same at every venue. */
    private final LiveFeeds feeds, behind;
    private PanelState state;
    private Instrument instrument;
    private Listing listing;
    private ProductLink link;
    private VenueHistory history = VenueHistory.NONE;
    /** The last prices; they stay while the same venue is asked again. */
    private MarketDataSnapshot quote, share;
    /** The venue of the share that is followed right now. */
    private Listing followed;
    private boolean stale, closed;
    /** Why nothing new arrives; empty while all is well. */
    private String trouble = "";

    QuotePanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        clock = context.trading().environment().clock();
        rates = context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        choices = context.research().find(QuoteChoices.class).orElseGet(QuoteChoices::fresh);
        spreads = context.research().find(SpreadMemory.class).orElseGet(SpreadMemory::fresh);
        histories = context.research().find(VenueHistories.class)
                .orElseGet(() -> new VenueHistories((venue, request) -> context.overview().history(venue, request).candles(), clock));
        feeds = new LiveFeeds(context.worker(), this::failed);
        behind = new LiveFeeds(context.worker(), failure -> followed = null);
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> show(instrument, venue));
        underlying = new UnderlyingRow(workspace);
        product = ProductView.of(context.research(), ProductView.Size.LINE);
        card = new QuoteCard(underlying, product);
        card.band().setOnPrice(QuoteBand::meets, this::prepare);
        PriceMenu menu = new PriceMenu(context.research(), () -> Optional.ofNullable(instrument).map(security -> new InstrumentActions.Target(security, listing,
                quote == null || security.isIndex() ? null : facts(clock.instant()).price().orElse(null), PanelKind.QUOTE, root)), this::prepare);
        card.setOnContextMenuRequested(event -> menu.show(card, event.getScreenX(), event.getScreenY()));
        origin.setId("quote-origin");
        origin.getStyleClass().addAll("panel-status", "quote-origin");
        origin.setMaxWidth(Double.MAX_VALUE);
        origin.setTooltip(new Tooltip("Woher der Kurs kommt und welche es sonst noch gibt"));
        origin.setOnAction(event -> {
            origin.setVisited(false);
            if (instrument != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.QUOTE_SOURCES, instrument, listing));
        });
        origin.managedProperty().bind(origin.visibleProperty());
        AdvisorMay.press(origin);
        looks.setOnAction(event -> context.research().find(SettingsWindow.class)
                .ifPresent(window -> window.show(root.getScene() == null ? null : root.getScene().getWindow(), "appearance")));
        root.getStyleClass().add("quote-panel");
        root.setCenter(new StackPane(card, empty));
        root.setBottom(origin);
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

    @Override public List<Node> headerControls() {
        return List.of(venueChoice);
    }

    @Override public List<MenuItem> options() {
        return context.research().find(SettingsWindow.class).isPresent() ? List.of(looks) : List.of();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        venueChoice.show(selection);
        show(selection == null ? null : selection.instrument(), selection == null ? null : selection.listing());
    }

    @Override public void refresh() {
        restart();
    }

    // ── What is shown ──────────────────────────────────────────

    private void show(Instrument next, Listing venue) {
        boolean another = next == null || instrument == null || !next.id().equals(instrument.id());
        boolean sameVenue = !another && venue != null && listing != null && venue.id().equals(listing.id());
        instrument = next;
        listing = venue;
        if (sameVenue) return;
        if (another) {
            linkTo(next == null ? null : links.focus(next));
            product.show(next);
        }
        quote = null;
        history = VenueHistory.NONE;
        restart();
    }

    private void linked(ProductLink found) {
        if (closed || instrument == null || !found.instrument().id().equals(instrument.id())) return;
        linkTo(found);
        screen.ask();
    }

    private void linkTo(ProductLink found) {
        boolean other = found == null || link == null || !found.subject().id().equals(link.subject().id());
        link = found;
        if (other) share = null;
        underlying.about(found);
        followShare();
    }

    /** The share behind a warrant is followed at its own venue, whatever venue of the warrant is on screen. */
    private void followShare() {
        Listing venue = link == null || !link.product() || Offline.is(context.connection()) ? null : link.listing().orElse(null);
        if (venue != null && followed != null && venue.id().equals(followed.id())) return;
        behind.end();
        followed = venue;
        if (venue != null) behind.<MarketDataSnapshot>follow((value, failure) -> context.overview().subscribeMarketData(venue, value, failure), now -> {
            share = now;
            screen.ask();
        });
    }

    private void connectionChanged(ConnectionController.State value) {
        followed = null;
        if (value == ConnectionController.State.RECONNECTING && quote != null) {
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
        stale = quote != null;
        trouble = "";
        empty.action(null, null).reason(null);
        if (instrument == null) {
            empty.show(Icons.INDEX, "Noch kein Wert gewählt.");
        } else if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Kurse");
            trouble = context.connection().state() == ConnectionController.State.CONNECTING ? "Verbindung wird aufgebaut" : "Nicht verbunden";
        } else if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
        } else {
            empty.loading("Kurse werden geladen …");
            Listing target = listing;
            feeds.<MarketDataSnapshot>follow((value, failure) -> context.overview().subscribeMarketData(target, value, failure), this::received);
            measure();
        }
        followShare();
        screen.now();
    }

    private void received(MarketDataSnapshot snapshot) {
        if (listing == null || !snapshot.listing().id().equals(listing.id())) return;
        quote = snapshot;
        stale = false;
        trouble = "";
        screen.ask();
    }

    /** What the price and the pieces are measured by; read once a day for each venue. */
    private void measure() {
        Instrument about = instrument;
        Listing venue = listing;
        Optional<VenueHistory> known = histories.known(about, venue);
        if (known.isPresent()) {
            history = known.get();
            return;
        }
        context.worker().execute(() -> {
            VenueHistory read = histories.load(about, venue);
            Platform.runLater(() -> {
                if (closed || listing == null || !listing.id().equals(venue.id())) return;
                history = read;
                screen.ask();
            });
        });
    }

    private void failed(Throwable failure) {
        empty.show(Icons.ALERT, "Der Kurs konnte nicht geladen werden.").reason(InstrumentText.failure(failure)).action("Erneut versuchen", this::restart);
        stale = true;
        trouble = "Gerade kommen keine neuen Kurse an";
        again.playFromStart();
        screen.now();
    }

    // ── The picture ────────────────────────────────────────────

    private boolean product() {
        return link != null && link.product();
    }

    private QuoteFacts facts(Instant now) {
        return QuoteFacts.of(instrument, quote, product(), history, now, zone);
    }

    private void render() {
        Instant now = clock.instant();
        QuoteFacts facts = quote == null ? null : facts(now);
        boolean priced = facts != null && facts.price().isPresent();
        card.setVisible(priced);
        empty.setVisible(!priced);
        origin.setVisible(priced);
        StaleData.mark(card, stale && priced);
        if (priced) renderCard(facts, now);
        else if (facts != null && !stale) {
            empty.show(Icons.INDEX, "An diesem Handelsplatz gibt es gerade keinen Kurs.").reason(null);
            if (venueChoice.isDisabled()) empty.action(null, null);
            else empty.action("Anderen Handelsplatz wählen", venueChoice::show);
        }
    }

    private void renderCard(QuoteFacts facts, Instant now) {
        ProductLink about = link == null ? ProductLink.itself(instrument) : link;
        VenueQuote venue = VenueQuote.of(quote.listing(), quote, now);
        VenueNow said = VenueNow.of(venue, about, spreads, now, zone);
        card.show(instrument, quote, facts, said, euros(facts));
        if (share != null && product()) underlying.show(share, now, zone);
        // The usual gap is learnt on the way, so that this window can say one day that it is wider than usual.
        if (said.quoting() && !stale) HomeExchange.of(about, List.of(quote.listing()), now)
                .ifPresent(home -> spreads.observe(quote.listing(), !home.closed(), venue.bid().orElseThrow(), venue.ask().orElseThrow(), now));
        String age = facts.age(quote.quality(), now, zone);
        origin.setText(trouble.isEmpty() ? age : age.isEmpty() ? trouble : trouble + " · " + age.substring(age.indexOf("Kurs ") < 0 ? 0 : age.indexOf("Kurs ")));
    }

    /** What a price in another currency is in euros; empty when it is in euros already, for an index, and while no rate is known. */
    private Optional<String> euros(QuoteFacts facts) {
        String currency = quote.listing().currency();
        if (instrument.isIndex() || currency == null || currency.isBlank() || currency.equals("EUR")) return Optional.empty();
        return facts.price().flatMap(price -> rates.convert(new Money(price, currency), "EUR")).map(QuoteText::money);
    }

    // ── The user's order ───────────────────────────────────────

    private void prepare(Side side, BigDecimal limit) {
        if (instrument == null || listing == null) return;
        String currency = listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
        BigDecimal euros = rates.convert(new Money(limit, currency), "EUR").map(Money::amount).orElse(limit);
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
        behind.close();
        product.close();
    }
}
