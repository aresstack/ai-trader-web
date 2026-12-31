package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketDepthFeed;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.depth.DepthFill;
import com.aresstack.aitrader.application.depth.DepthPicture;
import com.aresstack.aitrader.application.depth.DepthPicture.Step;
import com.aresstack.aitrader.application.depth.DepthText;
import com.aresstack.aitrader.application.exchanges.HomeExchange;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueNow;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.exchanges.VenueText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.DepthStatus;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.present.Presentable;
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
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * Who wants to buy or sell at which price: the order book of the window's venue as a picture, with bid, ask and the gap
 * between them above it, and what it means for the user's own order below it. A click on a price fills the order window with it
 * as the limit; nothing is ever sent from here.
 *
 * <p>A warrant has no order book, its issuer alone quotes it. Then the issuer's bid and ask stand there, whether it quotes right
 * now, and whether the gap is wider than usual. When the connection is lost, the last book stays, greyed.
 */
final class MarketDepthPanel implements WorkspacePanel {
    private static final Duration AGES = Duration.seconds(5), AGAIN = Duration.seconds(15);
    /** A book nobody touched for this long is worth a look at the venue's hours. */
    private static final java.time.Duration QUIET = java.time.Duration.ofMinutes(5);
    private static final Set<PriceLines.Kind> OWN = EnumSet.of(PriceLines.Kind.ORDER, PriceLines.Kind.STOP, PriceLines.Kind.TARGET, PriceLines.Kind.ALARM);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Clock clock;
    private final ZoneId zone = ZoneId.systemDefault();
    private final CurrencyRates rates;
    private final ProductLinks links;
    private final QuoteChoices choices;
    private final SpreadMemory spreads;
    private final PriceLines priceLines;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.DEPTH.label());
    private final BorderPane root = new BorderPane();
    private final QuoteBand band = new QuoteBand();
    private final BalanceBar balance = new BalanceBar("Käufer", "Verkäufer");
    private final VBox top = new VBox(band, balance);
    private final DepthLadder ladder;
    /** What stands there without a book. */
    private final VenueWords alone = new VenueWords("depth");
    private final Label lost = new Label(), bookless = new Label();
    private final UnderlyingLink underlying;
    private final IndexProducts products;
    private final EmptyState empty = new EmptyState(Icons.LAYERS, "Noch kein Wert gewählt.");
    private final OrderQuestion question;
    private final Label answer = new Label();
    private final QuestionLine below;
    private final Label status = new Label();
    private final CheckMenuItem sums = extra("Summe bis zum Preis anzeigen", (values, on) -> values.withDepthSums(on)),
            orders = extra("Zahl der Orders anzeigen", (values, on) -> values.withDepthOrders(on)),
            times = extra("Uhrzeit anzeigen", (values, on) -> values.withDepthTimes(on));
    private final VenueChoice venueChoice;
    private final CalmPicture screen = new CalmPicture(this::render);
    private final Timeline ages = new Timeline(new KeyFrame(AGES, event -> screen.ask()));
    private final PauseTransition again = new PauseTransition(AGAIN);
    private final ChangeListener<ConnectionController.State> connectionListener = (observable, before, value) -> connectionChanged(value);
    private final List<Subscription> watching = new ArrayList<>();
    private final LiveFeeds feeds;
    private PanelState state;
    private Instrument instrument;
    private Listing listing;
    private ProductLink link;
    /** What the venue has sent for {@link #listing}; both stay while the same venue is asked again. */
    private DepthPicture picture;
    private MarketDataSnapshot quote;
    private String quality = "";
    private boolean noBook, following, stale, closed;
    /** Why nothing new arrives; empty while all is well. */
    private String trouble = "";
    /** Pieces of the user's order as last told; they stay while they still fit the sum. */
    private BigDecimal quantity;

    MarketDepthPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        feeds = new LiveFeeds(context.worker(), this::failed);
        clock = context.trading().environment().clock();
        rates = context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        choices = context.research().find(QuoteChoices.class).orElseGet(QuoteChoices::fresh);
        spreads = context.research().find(SpreadMemory.class).orElseGet(SpreadMemory::fresh);
        priceLines = context.research().findOr(PriceLines.class, new PriceLines());
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> show(instrument, venue));
        ladder = new DepthLadder(zone, new PriceMenu(context.research(), () -> Optional.ofNullable(instrument)
                .map(security -> new InstrumentActions.Target(security, listing, clicked().orElse(null), PanelKind.DEPTH, root)), this::prepare));
        question = new OrderQuestion(context, choices, "depth", "Für wie viel die Zeile daneben rechnet", () -> quantity, this::piece, screen::now);
        ladder.setOnPrice(step -> prepare(question.side(), step.price().orElseThrow()));
        band.setOnPrice(side -> question.side(), this::prepare);
        answer.setId("depth-answer");
        answer.setWrapText(true);
        HBox controls = new HBox(6, question.controls());
        controls.setAlignment(Pos.CENTER_LEFT);
        below = new QuestionLine(controls, answer);
        below.getStyleClass().add("depth-question");
        lost.setId("depth-lost");
        bookless.setId("depth-bookless");
        bookless.getStyleClass().add("caption");
        alone.add(lost);
        alone.add(bookless);
        underlying = new UnderlyingLink(workspace, PanelKind.DEPTH, "Orderbuch");
        products = new IndexProducts(context, workspace);
        alone.getChildren().add(underlying);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        for (Node part : List.of(top, below, status)) part.managedProperty().bind(part.visibleProperty());
        root.setTop(top);
        root.setCenter(new StackPane(ladder, alone, empty));
        root.setBottom(new VBox(below, status));
        again.setOnFinished(event -> { if (!Offline.is(context.connection())) restart(); });
        watching.add(choices.onChange(values -> Platform.runLater(this::followChoices)));
        watching.add(rates.onChange(() -> Platform.runLater(screen::ask)));
        watching.add(priceLines.listen(() -> Platform.runLater(screen::ask)));
        watching.add(links.onChange(found -> Platform.runLater(() -> linked(found))));
        context.connection().stateProperty().addListener(connectionListener);
        ages.setCycleCount(Animation.INDEFINITE);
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

    @Override public List<Node> headerControls() {
        return List.of(venueChoice);
    }

    @Override public List<MenuItem> options() {
        return List.of(sums, orders, times);
    }

    @Override public Presentable presentable() {
        return ladder.isVisible() ? ladder : null;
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

    // ── Choices ────────────────────────────────────────────────

    private CheckMenuItem extra(String text, BiFunction<QuoteChoices.Values, Boolean, QuoteChoices.Values> change) {
        CheckMenuItem item = new CheckMenuItem(text);
        item.setOnAction(event -> choices.change(values -> change.apply(values, item.isSelected())));
        return item;
    }

    private void followChoices() {
        if (closed) return;
        QuoteChoices.Values values = choices.current();
        sums.setSelected(values.depthSums());
        orders.setSelected(values.depthOrders());
        times.setSelected(values.depthTimes());
        Set<DepthLadder.Extra> extras = EnumSet.noneOf(DepthLadder.Extra.class);
        if (values.depthSums()) extras.add(DepthLadder.Extra.SUM);
        if (values.depthOrders()) extras.add(DepthLadder.Extra.ORDERS);
        if (values.depthTimes()) extras.add(DepthLadder.Extra.TIME);
        ladder.want(extras);
    }

    // ── What is shown ──────────────────────────────────────────

    private void show(Instrument next, Listing venue) {
        boolean sameVenue = venue != null && listing != null && venue.id().equals(listing.id()) && next != null && instrument != null && next.id().equals(instrument.id());
        boolean another = next == null || instrument == null || !next.id().equals(instrument.id());
        instrument = next;
        listing = venue;
        if (sameVenue) return;
        if (another) {
            question.about(next);
            link = next == null ? null : links.focus(next);
            underlying.about(link);
        }
        forget();
        restart();
    }

    private void forget() {
        picture = null;
        quote = null;
        quantity = null;
        noBook = false;
        quality = "";
    }

    private void linked(ProductLink found) {
        if (closed || instrument == null || !found.instrument().id().equals(instrument.id())) return;
        link = found;
        underlying.about(found);
        screen.ask();
    }

    private void connectionChanged(ConnectionController.State value) {
        if (value == ConnectionController.State.RECONNECTING && (picture != null || quote != null)) {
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
        stale = picture != null || quote != null;
        trouble = "";
        following = false;
        empty.action(null, null).reason(null);
        if (instrument == null) {
            empty.show(Icons.LAYERS, "Noch kein Wert gewählt.");
        } else if (instrument.isIndex()) {
            empty.show(Icons.LAYERS, "Ein Index hat kein Orderbuch.").reason("Einen Index kann man nicht kaufen, nur Produkte darauf.")
                    .action(products.name(), () -> products.open(instrument, listing));
        } else if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Das Orderbuch");
            trouble = context.connection().state() == ConnectionController.State.CONNECTING ? "Verbindung wird aufgebaut" : "Nicht verbunden";
        } else if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
        } else {
            empty.loading("Orderbuch wird geladen …");
            Listing target = listing;
            feeds.<MarketDepth>follow((depth, failure) -> context.overview().subscribeMarketDepth(target, MarketDepthFeed.DEFAULT_LEVELS, depth, failure), this::received);
        }
        screen.now();
    }

    private void received(MarketDepth depth) {
        if (listing == null || !depth.listing().id().equals(listing.id())) return;
        if (depth.status() == DepthStatus.AVAILABLE || depth.status() == DepthStatus.NOT_PROVIDED) {
            DepthPicture now = DepthPicture.of(depth);
            noBook = depth.status() == DepthStatus.NOT_PROVIDED;
            picture = now.isEmpty() ? null : now;
            quality = depth.quality();
            stale = false;
            trouble = "";
            // Without a book there is still the price of whoever trades here.
            if (thin()) followQuote();
        }
        screen.ask();
    }

    /** Whether the book says no more than a single price does: a product is quoted by its issuer, on an exchange as well. */
    private boolean thin() {
        return picture == null || link != null && link.product() && picture.bids().size() < 2 && picture.asks().size() < 2;
    }

    private void followQuote() {
        if (following) return;
        following = true;
        Listing target = listing;
        feeds.<MarketDataSnapshot>follow((value, failure) -> context.overview().subscribeMarketData(target, value, failure), this::priced);
    }

    private void priced(MarketDataSnapshot snapshot) {
        if (listing == null || !snapshot.listing().id().equals(listing.id())) return;
        quote = snapshot;
        screen.ask();
    }

    private void failed(Throwable failure) {
        String reason = InstrumentText.failure(failure);
        empty.show(Icons.ALERT, "Das Orderbuch konnte nicht geladen werden.").reason(reason).action("Erneut versuchen", this::restart);
        stale = true;
        trouble = "Gerade kommen keine neuen Preise an";
        again.playFromStart();
        screen.now();
    }

    // ── The picture ────────────────────────────────────────────

    private void render() {
        boolean book = picture != null && !(thin() && quote != null), single = !book && quote != null;
        ladder.setVisible(book);
        alone.setVisible(single);
        empty.setVisible(!book && !single);
        boolean there = book || single;
        top.setVisible(there);
        below.setVisible(there);
        StaleData.mark(top, stale && there);
        StaleData.mark(ladder, stale && book);
        StaleData.mark(alone, stale && single);
        if (book) renderBook();
        else if (single) renderQuote();
        else if (picture == null && !stale && following && trouble.isEmpty()) {
            empty.show(Icons.LAYERS, noBook ? "Für diesen Handelsplatz gibt es kein Orderbuch." : "Im Moment liegen hier keine Orders.");
        }
        say(there ? state() : "");
    }

    private String currency() {
        return listing == null || listing.currency() == null || listing.currency().isBlank() ? "EUR" : listing.currency();
    }

    private void renderBook() {
        band.show(listing, quoted(BookSide.BID), quoted(BookSide.ASK));
        picture.demand().ifPresentOrElse(share -> balance.show(share, "Von allen Stücken in diesem Orderbuch wollen Käufer " + Math.round(share * 100)
                + " % haben, den Rest wollen Verkäufer loswerden. Das kann sich in Sekunden ändern."), balance::clear);
        Side side = question.side();
        List<PriceLines.Line> own = priceLines.lines(instrument, listing).stream().map(PriceLines.Shown::line).filter(line -> OWN.contains(line.kind())).toList();
        ladder.show(picture, currency(), step -> hint(step, side), step -> own.stream().filter(line -> step.price().isPresent()
                && step.price().get().compareTo(line.price()) == 0).map(PriceLines.Line::label).filter(label -> !label.isBlank()).findFirst());
        quantity = pieces(price(side));
        answer.setText(DepthText.order(DepthFill.of(picture, side, quantity), currency()));
        explainSpread(picture.gap());
    }

    private String hint(Step step, Side side) {
        String upTo = DepthText.upTo(step, currency());
        return step.price().isEmpty() ? "Orders ohne Preisgrenze. Sie kommen als Erste dran.\n" + upTo
                : "Klick: " + (side == Side.BUY ? "Kauf" : "Verkauf") + " mit Limit " + VenueText.each(step.price().get(), currency()) + " vorbereiten\n" + upTo;
    }

    /** The best price of a side as the band shows it; a side with nothing but orders without a limit has the price zero. */
    private Optional<Quote> quoted(BookSide side) {
        return picture.best(side).or(() -> picture.side(side).stream().findFirst())
                .map(step -> new Quote(step.price().orElse(BigDecimal.ZERO), step.size(), step.time().or(picture::at).orElseGet(clock::instant)));
    }

    private void renderQuote() {
        Instant now = clock.instant();
        VenueQuote venue = VenueQuote.of(listing, quote, now);
        ProductLink about = link == null ? ProductLink.itself(instrument) : link;
        VenueNow said = VenueNow.of(venue, about, spreads, now, zone);
        band.show(listing, quote.bid(), quote.ask());
        balance.clear();
        alone.show(said);
        bookless.setText(!noBook && picture == null ? "Im Moment liegen hier keine Orders." : DepthText.bookless(said.direct(), about.product(), listing.venue()));
        bookless.setTooltip(new Tooltip(said.direct() ? "Du handelst hier direkt mit " + (about.product() ? "dem Emittenten" : listing.venue()) + ", nicht mit anderen Anlegern."
                : "Dein Broker liefert es hier nicht. Oft hilft ein anderer Handelsplatz oben im Fenster."));
        Side side = question.side();
        quantity = pieces(price(side));
        answer.setText(DepthText.quoted(side, quantity, side == Side.BUY ? venue.ask() : venue.bid(), currency()));
        explainSpread(venue.spread());
        // What one pays only to get in and out again is easily overlooked with a warrant, and it is often more than the fee.
        lost.setText(venue.spread().filter(gap -> gap.signum() > 0).map(gap -> DepthText.lost(quantity, gap, currency())).orElse(""));
        if (said.quoting()) HomeExchange.of(about, List.of(listing), now)
                .ifPresent(home -> spreads.observe(listing, !home.closed(), venue.bid().orElseThrow(), venue.ask().orElseThrow(), now));
    }

    private void explainSpread(Optional<BigDecimal> gap) {
        band.explain(gap.filter(value -> value.signum() > 0).map(value -> "Spanne: der Abstand zwischen Geld und Brief.\n" + DepthText.lost(quantity, value, currency()))
                .orElse("Spanne: der Abstand zwischen Geld und Brief."));
    }

    /** What stands in the last line: only what the user would miss, such as late prices or a closed exchange. */
    private String state() {
        Instant now = clock.instant();
        Optional<Instant> at = picture != null ? picture.at() : quote != null ? VenueQuote.of(listing, quote, now).quoteTime() : Optional.empty();
        String since = at.map(time -> "Stand " + QuoteText.moment(time, now, zone)).orElse("");
        if (!trouble.isEmpty()) return since.isEmpty() ? trouble : trouble + " · " + since;
        String late = "verzögert".equals(InstrumentText.priceAge(quality)) ? "verzögert" : "";
        boolean quiet = at.filter(time -> java.time.Duration.between(time, now).compareTo(QUIET) > 0).isPresent();
        if (!quiet) return late;
        Optional<String> closed = alone.isVisible() ? Optional.empty() : VenueNow.closed(instrument, listing, now, zone);
        return closed.map(text -> text.substring(0, text.length() - 1) + " · ").orElse(late.isEmpty() ? "" : late + " · ") + since;
    }

    private void say(String text) {
        status.setText(text);
        status.setVisible(!text.isEmpty());
    }

    // ── The user's order ───────────────────────────────────────

    /** The price this side of an order meets now; empty when nobody is there. */
    private Optional<BigDecimal> price(Side side) {
        BookSide met = side == Side.BUY ? BookSide.ASK : BookSide.BID;
        if (ladder.isVisible() && picture != null) return picture.best(met).flatMap(Step::price).or(() -> picture.best(met == BookSide.ASK ? BookSide.BID : BookSide.ASK).flatMap(Step::price));
        if (quote == null) return Optional.empty();
        return (side == Side.BUY ? quote.ask().or(quote::bid) : quote.bid().or(quote::ask)).map(Quote::price).filter(price -> price.signum() > 0);
    }

    private Optional<BigDecimal> piece(Side side) {
        return price(side).map(this::euros);
    }

    /** Without an exchange rate the number itself; then the amount counts in that currency. */
    private BigDecimal euros(BigDecimal price) {
        return rates.convert(new Money(price, currency()), "EUR").map(Money::amount).orElse(price);
    }

    private BigDecimal pieces(Optional<BigDecimal> price) {
        return question.amount().at(price.map(this::euros).orElse(null), quantity);
    }

    private void prepare(Side side, BigDecimal limit) {
        if (instrument != null && listing != null) OrderHandOver.prepare(workspace, instrument, listing, side, question.amount().at(euros(limit), quantity), limit);
    }

    private Optional<BigDecimal> clicked() {
        return ladder.clicked().flatMap(Step::price);
    }

    @Override public void close() {
        closed = true;
        ages.stop();
        screen.stop();
        again.stop();
        venueChoice.close();
        question.close();
        watching.forEach(Subscription::close);
        context.connection().stateProperty().removeListener(connectionListener);
        feeds.close();
    }
}
