package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingLayout;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.panel.VenueChoice;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Everything about one security on one page: the head with name, price and chart, below it a card for every question a
 * private investor asks. Whatever is known stands there at once, the rest follows card by card.
 *
 * <p>The answers are worked out in the background; only finished ones reach the page, the newest always last.
 */
final class BriefingPanel implements WorkspacePanel, PageActions {
    /** New answers appear at most this often while many facts arrive at once. */
    private static final Duration PACE = Duration.millis(150);
    /** The running price moves the head at once and the cards' answers only now and then. */
    private static final Duration PRICE_PACE = Duration.millis(1500);

    /** What the loader said last. */
    private record Known(long page, Subject subject, BriefingFacts facts) {
    }

    private final BriefingDesk desk;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.STOCK_BRIEFING.label());
    private final BorderPane root = new BorderPane();
    private final ScrollPane scroll = new ScrollPane();
    private final PageHead head;
    private final CardGrid grid;
    private final VenueChoice venue;
    private final Map<BriefingCard, Card> cards = new EnumMap<>(BriefingCard.class);
    private final LiveQuote own, home;
    private final PauseTransition soon = new PauseTransition(PACE), priced = new PauseTransition(PRICE_PACE);
    private final AtomicReference<Known> known = new AtomicReference<>();
    private final AtomicBoolean told = new AtomicBoolean();
    private final ChangeListener<BriefingFiles.View> arranged = (property, before, now) -> arrange();
    private final ChangeListener<ConnectionController.State> connected = (property, before, now) -> connection();

    private final Subscription links, rates, german;
    private PanelState state;
    private Selection selection;
    private Subscription watching = () -> { };
    private StockBriefing shown;
    private PageCurrency currency = PageCurrency.NONE;
    /** Counts the securities shown, so that nothing of the one before arrives late. */
    private long page;
    private long asked, answered;
    private boolean closed;

    BriefingPanel(BriefingDesk desk, PanelState state, FxWorkspace workspace) {
        this.desk = desk;
        this.state = state;
        this.workspace = workspace;
        head = new PageHead(this);
        grid = new CardGrid(this::move);
        venue = new VenueChoice(desk.context(), workspace, () -> this.state, chosen -> { });
        own = new LiveQuote(desk.context(), snapshot -> {
            // With the first price of a venue abroad the whole page speaks its currency at once.
            if (shown != null && !worth(shown).currency().equals(currency.currency())) show(shown);
            else head.price(snapshot);
            if (priced.getStatus() != javafx.animation.Animation.Status.RUNNING) priced.playFromStart();
        });
        home = new LiveQuote(desk.context(), snapshot -> {
            if (priced.getStatus() != javafx.animation.Animation.Status.RUNNING) priced.playFromStart();
        });
        root.getStyleClass().add("briefing");
        root.setId("briefing-" + state.panelId());
        // The head goes with the cards, so that a small window has room for them.
        VBox page = new VBox(head, grid);
        VBox.setVgrow(grid, Priority.ALWAYS);
        scroll.setContent(page);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinSize(0, 0);
        root.setCenter(scroll);
        root.setVisible(false);
        soon.setOnFinished(done -> compose());
        priced.setOnFinished(done -> compose());
        desk.viewProperty().addListener(arranged);
        desk.context().connection().stateProperty().addListener(connected);
        links = desk.links().onChange(link -> Platform.runLater(() -> linked(link)));
        rates = desk.rates().onChange(() -> Platform.runLater(this::again));
        german = desk.german().onChange(() -> Platform.runLater(this::again));
    }

    // ── The security ──────────────────────────────────────────

    @Override public void selectionChanged(Selection next) {
        venue.show(next);
        boolean same = next != null && selection != null && next.instrument().id().equals(selection.instrument().id());
        selection = next;
        if (next == null) {
            leave();
            root.setVisible(false);
            return;
        }
        if (same && java.util.Objects.equals(own.listing(), next.listing())) return;
        head.begin(next.instrument(), next.listing());
        own.follow(next.listing());
        root.setVisible(true);
        // The cards of the security before would lie under the new name.
        if (!same) {
            grid.setVisible(false);
            shown = null;
            scroll.setVvalue(0);
        }
        follow(next);
    }

    private void follow(Selection next) {
        long wanted = ++page;
        leave();
        desk.context().worker().execute(() -> {
            Subject subject = desk.subject(next.instrument(), next.listing());
            Platform.runLater(() -> {
                if (closed || page != wanted) return;
                watch(subject, wanted);
            });
        });
    }

    /** Somebody has named the underlying of the product shown here, e.g. the user among several that fit. */
    private void linked(ProductLink link) {
        if (closed || selection == null || !link.known() || !InstrumentRef.of(link.instrument()).sameInstrument(InstrumentRef.of(selection.instrument()))) return;
        Known now = known.get();
        // While the page itself still asks for the product it hears the answer anyway.
        if (now == null || now.page() != page || now.facts().fact(BriefingFacts.PRODUCT).loading()) return;
        Instrument company = now.subject().company();
        if (company == null || !company.id().equals(link.subject().id())) follow(selection);
    }

    private void watch(Subject subject, long wanted) {
        // Told on a thread of the loader, which must not wait: the state is laid down here and picked up on the FX thread.
        watching = desk.briefings().watch(subject, (about, facts) -> {
            known.set(new Known(wanted, about, facts));
            if (told.compareAndSet(false, true)) Platform.runLater(this::heard);
        });
    }

    private void leave() {
        watching.close();
        watching = () -> { };
        home.follow(null);
    }

    private void heard() {
        told.set(false);
        if (closed) return;
        // The first answers appear at once, a flood of further ones in steps.
        if (shown == null) compose();
        else if (soon.getStatus() != javafx.animation.Animation.Status.RUNNING) soon.playFromStart();
    }

    private void compose() {
        Known now = known.get();
        if (closed || now == null || now.page() != page) return;
        followHome(now);
        StockBriefing.Quote quote = quote(now);
        long number = ++asked;
        desk.context().worker().execute(() -> {
            StockBriefing briefing = StockBriefing.of(now.subject(), now.facts(), quote, desk.clock().instant(), desk.rates());
            workOut(briefing);
            Platform.runLater(() -> {
                if (closed || now.page() != page || number < answered) return;
                answered = number;
                show(briefing);
            });
        });
    }

    /** Works out here, in the background, what the cards ask for; the page keeps every answer. */
    private static void workOut(StockBriefing briefing) {
        briefing.explanations();
        briefing.range();
        briefing.dates();
        briefing.opinions();
        if (briefing.subject().form() != SecurityForm.STOCK && briefing.subject().form() != SecurityForm.DERIVATIVE) return;
        briefing.valuation();
        briefing.business();
        briefing.reactions();
        briefing.assessment();
    }

    /** Looking at Tradegate, one still wants to know what the share does in New York: its price runs along unseen. */
    private void followHome(Known now) {
        home.follow(atHome(now) ? null : now.facts().value(BriefingFacts.PRICES).map(DailySeries::listing).orElse(null));
    }

    /** Whether the user looks at the very market the daily prices come from, so that his price goes on with them. */
    private static boolean atHome(Known now) {
        Subject subject = now.subject();
        if (!subject.atHome() || subject.company() != subject.instrument()) return false;
        String kept = now.facts().value(BriefingFacts.PRICES).map(series -> series.listing().currency()).orElse("");
        return kept.isBlank() || subject.listing().currency().isBlank() || kept.equalsIgnoreCase(subject.listing().currency());
    }

    private StockBriefing.Quote quote(Known now) {
        MarketDataSnapshot last = atHome(now) ? own.last() : home.last();
        if (last == null || last.last().isEmpty()) return null;
        return new StockBriefing.Quote(last.last().get().price(), last.previousClose().orElse(null), last.listing().currency(), last.last().get().time(), true);
    }

    private void show(StockBriefing briefing) {
        // What a product asks about depends on its underlying, which may be found only now.
        boolean first = shown == null || !BriefingCard.of(shown.subject()).equals(BriefingCard.of(briefing.subject()));
        shown = briefing;
        currency = worth(briefing);
        head.show(briefing, own.last());
        if (first) arrange();
        else for (BriefingCard kind : desk.layout().visible(briefing.subject())) card(kind).show(briefing);
        grid.setVisible(true);
    }

    private PageCurrency worth(StockBriefing briefing) {
        MarketDataSnapshot last = own.last();
        boolean live = last != null && last.last().isPresent();
        return PageCurrency.of(briefing, live ? last.last().get().price() : null, live ? last.listing().currency() : "", desk.rates());
    }

    /** An exchange rate or a translation has arrived. */
    private void again() {
        if (!closed && shown != null) show(shown);
    }

    private void connection() {
        if (!closed && selection != null) head.price(own.last());
    }

    // ── Cards ─────────────────────────────────────────────────

    private Card card(BriefingCard kind) {
        return cards.computeIfAbsent(kind, wanted -> switch (wanted) {
            case PRODUCT -> new ProductCard(this);
            case FUND -> new FundCard(this);
            case REASON -> new ReasonCard(this);
            case MOVERS -> new MoversCard(this);
            case MEMBERS -> new MembersCard(this);
            case VALUATION -> new ValuationCard(this);
            case BUSINESS -> new BusinessCard(this);
            case AHEAD -> new AheadCard(this);
            case OPINIONS -> new OpinionsCard(this);
            case NEWS -> new NewsCard(this);
            case STRENGTHS -> new StrengthsCard(this, desk::advise);
            case PEERS -> new PeersCard(this);
            case POSITION -> new PositionCard(this);
            case NOTES -> new NotesCard(this);
        });
    }

    private SecurityForm form() {
        return shown == null ? SecurityForm.STOCK : shown.subject().form();
    }

    /** Puts the cards of this kind of security in the user's order. */
    private void arrange() {
        if (closed || shown == null) return;
        List<Card> visible = desk.layout().visible(shown.subject()).stream().map(this::card).toList();
        visible.forEach(card -> card.show(shown));
        grid.show(visible);
    }

    @Override public BriefingDesk desk() {
        return desk;
    }

    @Override public PageCurrency currency() {
        return currency;
    }

    @Override public void hide(BriefingCard card) {
        desk.arrange(desk.layout().withShown(card, false));
    }

    @Override public void step(BriefingCard card, int step) {
        if (shown != null) desk.arrange(desk.layout().withStepped(card, step, shown.subject()));
    }

    @Override public void move(BriefingCard card, BriefingCard before) {
        desk.arrange(desk.layout().withMoved(card, before));
    }

    // ── What a click does ─────────────────────────────────────

    @Override public void open(PanelKind kind) {
        if (selection == null) return;
        Instrument about = selection.instrument();
        Listing at = selection.listing();
        Instrument company = shown == null ? null : shown.subject().company();
        // The windows about the business know nothing of a product; they show the company behind it.
        if (company != null && !company.id().equals(about.id()) && kind != PanelKind.CHART && kind != PanelKind.PRODUCT_COMPARISON) {
            about = company;
            at = null;
        }
        boolean general = switch (kind) {
            case EVENT_CALENDAR, MARKET_MAP, ETF_SCREENER, PORTFOLIO, INDICES, SECTORS -> true;
            default -> false;
        };
        workspace.execute(general ? WorkspaceCommand.OpenPanel.of(kind) : WorkspaceCommand.OpenInstrumentPanel.of(kind, about, at));
    }

    @Override public void go(String isin, String name) {
        PanelState target = state;
        desk.context().worker().execute(() -> {
            Instrument found;
            try {
                found = BrokerInstruments.byIsin(desk.context().overview(), isin).orElse(null);
            } catch (RuntimeException unavailable) {
                found = null;
            }
            Instrument instrument = found;
            Platform.runLater(() -> {
                if (closed) return;
                if (instrument != null) workspace.execute(WorkspaceCommand.AssignInstrument.of(target.panelId(), instrument, null));
                else notFound(isin, name);
            });
        });
    }

    private void notFound(String isin, String name) {
        boolean offline = Offline.is(desk.context().connection());
        desk.context().research().find(Notifications.class).ifPresent(notifications -> notifications.tell(new Notice("briefing-" + isin, Notice.Kind.PROBLEM,
                (name.isBlank() ? isin : name) + " lässt sich nicht öffnen", offline ? "Dafür wird die Verbindung zu comdirect gebraucht. Verbinde dich und klicke noch einmal."
                : "comdirect führt dieses Wertpapier nicht.", null, desk.clock().instant(), null)));
    }

    @Override public void go(String instrumentId) {
        workspace.execute(new WorkspaceCommand.AssignInstrument(state.panelId(), null, null, instrumentId));
    }

    @Override public void go(Instrument instrument) {
        workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null));
    }

    @Override public void read(String newsId, String url) {
        if (!url.isBlank()) MarketIntelUi.browse(url);
        else if (!newsId.isBlank()) workspace.execute(new WorkspaceCommand.OpenNewsArticle(newsId));
    }

    // ── Window ────────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return List.of(venue);
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        Menu shownCards = new Menu("Karten");
        for (BriefingCard kind : shown == null ? List.<BriefingCard>of() : BriefingCard.of(shown.subject())) {
            CheckMenuItem entry = new CheckMenuItem(kind.title(form()));
            entry.setSelected(desk.layout().shows(kind));
            entry.setOnAction(event -> desk.arrange(desk.layout().withShown(kind, entry.isSelected())));
            shownCards.getItems().add(entry);
        }
        items.add(shownCards);
        MenuItem reset = new MenuItem("Karten wie am Anfang");
        reset.setDisable(desk.layout().standard());
        reset.setOnAction(event -> desk.arrange(BriefingLayout.STANDARD));
        items.add(reset);
        return items;
    }

    @Override public void refresh() {
        Known now = known.get();
        if (now != null && now.page() == page) desk.context().worker().execute(() -> desk.briefings().refresh(now.subject()));
    }

    @Override public void apply(PanelState next) {
        state = next;
    }

    /** The page as it stands, for tests and for the advisors. */
    StockBriefing briefing() {
        return shown;
    }

    List<Card> shownCards() {
        return shown == null ? List.of() : desk.layout().visible(shown.subject()).stream().map(this::card).toList();
    }

    PageHead head() {
        return head;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        page++;
        leave();
        soon.stop();
        priced.stop();
        own.close();
        home.close();
        head.close();
        links.close();
        rates.close();
        german.close();
        venue.close();
        cards.values().forEach(Card::close);
        desk.viewProperty().removeListener(arranged);
        desk.context().connection().stateProperty().removeListener(connected);
    }
}
