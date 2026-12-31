package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingLayout;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.VenueChoice;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.workspace.FxWorkspace;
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

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Everything about one security on one page: the head with name, price and chart, below it a card for every question a
 * private investor asks. Whatever is known stands there at once, the rest follows card by card ({@link BriefingWatch}).
 */
final class BriefingPanel implements WorkspacePanel, PageActions {
    private final BriefingDesk desk;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.STOCK_BRIEFING.label());
    private final BorderPane root = new BorderPane();
    private final ScrollPane scroll = new ScrollPane();
    private final PageHead head;
    private final CardGrid grid;
    private final VenueChoice venue;
    private final Map<BriefingCard, Card> cards = new EnumMap<>(BriefingCard.class);
    private final BriefingWatch<StockBriefing> watch;
    private final ChangeListener<BriefingFiles.View> arranged = (property, before, now) -> arrange();
    private final ChangeListener<ConnectionController.State> connected = (property, before, now) -> connection();

    private final Subscription german;
    private PanelState state;
    private Selection selection;
    private StockBriefing shown;
    private boolean closed;

    BriefingPanel(BriefingDesk desk, PanelState state, FxWorkspace workspace) {
        this.desk = desk;
        this.state = state;
        this.workspace = workspace;
        head = new PageHead(this);
        grid = new CardGrid(this::move);
        venue = new VenueChoice(desk.context(), workspace, () -> this.state, chosen -> { });
        watch = new BriefingWatch<>(desk, null, BriefingPanel::workOut, new BriefingWatch.Viewer<>() {
            @Override public void show(StockBriefing briefing) {
                BriefingPanel.this.show(briefing);
            }

            @Override public void price(MarketDataSnapshot own) {
                head.price(own);
            }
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
        desk.viewProperty().addListener(arranged);
        desk.context().connection().stateProperty().addListener(connected);
        german = desk.german().onChange(() -> Platform.runLater(watch::again));
    }

    // ── The security ──────────────────────────────────────────

    @Override public void selectionChanged(Selection next) {
        venue.show(next);
        selection = next;
        if (next != null) head.begin(next.instrument(), next.listing());
        // The cards of the security before would lie under the new name.
        if (watch.follow(next)) {
            grid.setVisible(false);
            shown = null;
            scroll.setVvalue(0);
        }
        root.setVisible(next != null);
    }

    /** Works out here, in the background, what the cards ask for; the page keeps every answer. */
    private static StockBriefing workOut(StockBriefing briefing) {
        briefing.explanations();
        briefing.range();
        briefing.dates();
        briefing.opinions();
        if (briefing.subject().form() != SecurityForm.STOCK && briefing.subject().form() != SecurityForm.DERIVATIVE) return briefing;
        briefing.valuation();
        briefing.business();
        briefing.earnings();
        briefing.assessment();
        return briefing;
    }

    private void show(StockBriefing briefing) {
        // What a product asks about depends on its underlying, which may be found only now.
        boolean first = shown == null || !BriefingCard.of(shown.subject()).equals(BriefingCard.of(briefing.subject()));
        shown = briefing;
        head.show(briefing, watch.price());
        if (first) arrange();
        else for (BriefingCard kind : desk.layout().visible(briefing.subject())) card(kind).show(briefing);
        grid.setVisible(true);
    }

    private void connection() {
        if (!closed && selection != null) head.price(watch.price());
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
            case WORLD -> new WorldCard(this);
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
        return watch.currency();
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
            case EVENT_CALENDAR, MARKET_MAP, ETF_SCREENER, PORTFOLIO, POSITIONS, INDICES, SECTORS -> true;
            default -> false;
        };
        workspace.execute(general ? WorkspaceCommand.OpenPanel.of(kind) : WorkspaceCommand.OpenInstrumentPanel.of(kind, about, at));
    }

    @Override public void go(String isin, String name) {
        PanelState target = state;
        desk.find(isin, name, found -> {
            if (!closed) workspace.execute(WorkspaceCommand.AssignInstrument.of(target.panelId(), found, null));
        });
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
        watch.refresh();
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
        watch.close();
        head.close();
        german.close();
        venue.close();
        cards.values().forEach(Card::close);
        desk.viewProperty().removeListener(arranged);
        desk.context().connection().stateProperty().removeListener(connected);
    }
}
