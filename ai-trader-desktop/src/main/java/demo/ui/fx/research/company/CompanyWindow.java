package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.research.briefing.BriefingDesk;
import demo.ui.fx.research.briefing.BriefingWatch;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * "Unternehmen": everything there is to read about a company, in six tabs. Only the tab in front is filled, from what is
 * stored at first and then from whatever the sources add. Each window remembers its own tab, so two of them can show two
 * tabs of the same company. An index or a fund has no balance sheet: only the figures of its price are shown then, and
 * the tab the user wanted is back with the next share. For a warrant the frame around the window finds the share behind
 * it, so a product itself never gets here.
 */
public final class CompanyWindow implements WorkspacePanel, CompanyPage {
    /** What the tabs are made of. */
    private static final Set<BriefingFacts.Part<?>> PARTS = Set.of(BriefingFacts.COMPANY, BriefingFacts.ANALYSTS, BriefingFacts.PRICES, BriefingFacts.MARKET,
            BriefingFacts.CALENDAR);
    /** The first answers take less than this; a turning wheel for that time would only flicker. */
    private static final Duration PATIENCE = Duration.millis(350);
    private static final DateTimeFormatter STAND = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMAN).withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter STAND_YEAR = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN).withZone(ZoneId.systemDefault());

    private final BriefingDesk desk;
    private final FxWorkspace workspace;
    private final RatingSettings ratings;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.COMPANY.label());
    private final TabRow tabs = new TabRow(this::choose);
    private final StackPane stage = new StackPane();
    private final EmptyState gap = new EmptyState(Icons.BUILDING, "");
    private final Label stand = Bits.text("", "small");
    private final IconButton source = new IconButton(Icons.WEB, "Auf der Seite der Quelle ansehen");
    private final HBox foot = Bits.line(4, Bits.wide(stand), source);
    private final BorderPane root = new BorderPane();
    private final Map<CompanyTab, TabContent> contents = new EnumMap<>(CompanyTab.class);
    private final BriefingWatch<CompanyAnswers> watch;
    private final PauseTransition waiting = new PauseTransition(PATIENCE);
    private final Presentable presentation = new CompanyPresentation(this);
    private final ChangeListener<ConnectionController.State> connected = (property, before, now) -> Platform.runLater(this::paint);
    /** The tabs whose content is being read because the user wants it. */
    private final Set<CompanyTab> reading = EnumSet.noneOf(CompanyTab.class);

    private PanelState state;
    private Selection selection;
    private CompanyTab wanted;
    private CompanyAnswers answers;
    private boolean closed;

    public CompanyWindow(BriefingDesk desk, PanelState state, FxWorkspace workspace, RatingSettings ratings) {
        this.desk = desk;
        this.state = state;
        this.workspace = workspace;
        this.ratings = ratings;
        wanted = tab(state);
        CompanyWork work = new CompanyWork(desk.rates(), desk.directory(), desk.context().securityInfo());
        watch = new BriefingWatch<>(desk, PARTS, work::of, this::answered);
        root.getStyleClass().addAll("briefing", "company");
        root.setId("company-" + state.panelId());
        root.setMinSize(0, 0);
        foot.getStyleClass().add("company-foot");
        source.setFocusTraversable(false);
        stage.setMinSize(0, 0);
        root.setTop(tabs);
        root.setCenter(stage);
        root.setBottom(foot);
        waiting.setOnFinished(done -> {
            if (answers == null && selection != null) gap(gap.loading("Wird geladen …").action(null, null));
        });
        desk.context().connection().stateProperty().addListener(connected);
        paint();
    }

    private static CompanyTab tab(PanelState state) {
        return state.settings() instanceof PanelSettings.CompanySettings company ? company.tab() : CompanyTab.PROFILE;
    }

    // ── The security ──────────────────────────────────────────

    @Override public void selectionChanged(Selection next) {
        selection = next;
        if (watch.follow(next)) {
            answers = null;
            reading.clear();
            stage.getChildren().clear();
            waiting.playFromStart();
        }
        paint();
    }

    private void answered(CompanyAnswers next) {
        if (closed) return;
        answers = next;
        waiting.stop();
        paint();
    }

    // ── The tabs ──────────────────────────────────────────────

    void choose(CompanyTab tab) {
        if (tab == wanted) return;
        turn(tab);
        workspace.execute(new WorkspaceCommand.ConfigureCompany(state.panelId(), tab));
    }

    /** Brings a tab to the front for somebody who points at something in it: laid out at once, because its rows have no place before. */
    void bring(CompanyTab tab) {
        if (tab == front()) return;
        choose(tab);
        if (root.getScene() == null) return;
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
    }

    private void turn(CompanyTab tab) {
        if (tab == wanted) return;
        wanted = tab;
        paint();
    }

    /** Why a tab has nothing for this kind of security. */
    private Map<CompanyTab, String> gone() {
        Map<CompanyTab, String> gone = new EnumMap<>(CompanyTab.class);
        String reason = selection == null ? "" : switch (SecurityForm.of(selection.instrument())) {
            case INDEX -> "Ein Index ist keine Firma. Das gibt es bei seinen Werten.";
            case FUND -> "Ein Fonds ist keine Firma. Das gibt es bei den Aktien darin.";
            case OTHER -> "Das gibt es nur bei Aktien.";
            case STOCK, DERIVATIVE -> "";
        };
        if (!reason.isEmpty()) for (CompanyTab tab : CompanyTab.values()) if (tab != CompanyTab.FIGURES) gone.put(tab, reason);
        return gone;
    }

    /** The tab in front: the one the user wants, or the only one this kind of security has. */
    CompanyTab front() {
        return gone().containsKey(wanted) ? CompanyTab.FIGURES : wanted;
    }

    private TabContent content(CompanyTab tab) {
        return contents.computeIfAbsent(tab, wanted -> {
            TabContent content = switch (wanted) {
                case PROFILE -> new ProfileTab(this);
                case BALANCE -> new BalanceTab(this);
                case FORECAST -> new ForecastTab(this);
                case DIVIDENDS -> new DividendTab(this);
                case ANALYSTS -> new RatingsTab(this, ratings);
                case FIGURES -> new FiguresTab(this);
            };
            // Never wider than the window: what has no room there wraps, leaves or rolls.
            content.node().setMinSize(0, 0);
            return content;
        });
    }

    /** Shows what is known in the tab in front; everything else waits until it is looked at. */
    private void paint() {
        if (closed) return;
        CompanyTab front = front();
        tabs.show(front, gone());
        if (answers == null) {
            foot(null);
            return;
        }
        TabContent content = content(front);
        if (content.show(answers)) {
            put(content.node());
            foot(content);
        } else {
            explain(content);
            foot(null);
        }
    }

    private void put(Node node) {
        if (stage.getChildren().size() != 1 || stage.getChildren().getFirst() != node) stage.getChildren().setAll(node);
    }

    private void gap(EmptyState state) {
        put(state);
    }

    /** Why the tab is empty, and what helps. */
    private void explain(TabContent content) {
        BriefingFacts.Fact<?> fact = answers.briefing().facts().fact(content.part());
        ConnectionController connection = desk.context().connection();
        boolean customers = answers.customers().contains(content.tab());
        gap.action(null, null);
        if (fact.loading() || reading.contains(content.tab())) {
            gap.loading(content.what() + " werden geladen …");
        } else if (Offline.is(connection) && (customers || answers.unread().contains(content.tab()) || content.part() == BriefingFacts.PRICES)) {
            Offline.show(gap, connection, content.what());
        } else {
            String text = customers ? "comdirect zeigt das nur Kunden nach der Anmeldung." : !answers.unread().contains(content.tab()) ? content.none(answers)
                    : fact.problem().isBlank() ? "Das ist noch nicht geladen." : content.none(answers);
            gap.show(Icons.BUILDING, text).reason(fact.problem()).action("Laden", () -> load(content));
        }
        gap(gap);
    }

    // ── Where it comes from ───────────────────────────────────

    private void foot(TabContent content) {
        TabContent.Origin origin = content == null ? TabContent.Origin.NONE : content.origin(answers);
        boolean busy = content != null && reading.contains(content.tab());
        String text = busy ? "Wird aktualisiert …" : (origin.at() == null ? "" : "Stand " + stand(origin.at())) + (origin.source().isBlank() ? "" : (origin.at() == null ? "" : " · ")
                + plain(origin.source()));
        stand.setText(text);
        Bits.show(source, !origin.url().isBlank());
        source.setOnAction(event -> MarketIntelUi.browse(origin.url()));
        Bits.show(foot, !text.isEmpty());
    }

    private String stand(Instant at) {
        // The clock only matters while it is still fresh.
        return java.time.Duration.between(at, desk.clock().instant()).toDays() < 7 ? STAND.format(at) + " Uhr" : STAND_YEAR.format(at);
    }

    /** The provider the way the user knows it. */
    static String plain(String source) {
        return source.replace("Comdirect Informer", "comdirect").replace("SEC EDGAR", "US-Börsenaufsicht SEC");
    }

    // ── Reading anew ──────────────────────────────────────────

    /** Reads what the tab lives on, whether or not it is old. */
    private void load(TabContent content) {
        SecurityInformation information = desk.context().securityInfo();
        if (answers == null || information == null || !reading.add(content.tab())) return;
        String isin = answers.isin();
        long of = selection == null ? 0 : selection.instrument().hashCode();
        desk.context().worker().execute(() -> {
            try {
                if (!isin.isEmpty() && content.part() == BriefingFacts.COMPANY) information.refreshFundamentals(isin);
                if (!isin.isEmpty() && content.part() == BriefingFacts.ANALYSTS) information.refreshAnalysts(isin);
            } catch (RuntimeException unreadable) {
                // What is stored stays; the loader says why there is nothing new.
            }
            Platform.runLater(() -> {
                if (closed || selection == null || selection.instrument().hashCode() != of) return;
                reading.remove(content.tab());
                watch.reckon();
                paint();
            });
        });
        paint();
    }

    @Override public void refresh() {
        watch.refresh();
        if (answers == null) return;
        TabContent content = content(front());
        content.refresh();
        if (content.part() != BriefingFacts.PRICES) load(content);
    }

    // ── What a click does ─────────────────────────────────────

    @Override public BriefingDesk desk() {
        return desk;
    }

    @Override public PageCurrency currency() {
        return watch.currency();
    }

    @Override public void open(PanelKind kind) {
        if (answers == null) return;
        Instrument company = answers.briefing().subject().company();
        if (company != null) workspace.execute(kind == PanelKind.INDICES ? WorkspaceCommand.OpenPanel.of(kind) : WorkspaceCommand.OpenInstrumentPanel.of(kind, company, null));
    }

    @Override public void go(String code, String name) {
        desk.find(code, name, found -> {
            if (!closed) go(found);
        });
    }

    @Override public void go(Instrument instrument) {
        workspace.execute(WorkspaceCommand.AssignInstrument.of(state.panelId(), instrument, null));
    }

    // ── Window ────────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return answers == null ? List.of() : content(front()).options();
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    /** What an advisor can name in a tab; nothing in one this kind of security does not have. */
    List<TabContent.Mark> marks(CompanyTab tab) {
        return answers == null || gone().containsKey(tab) ? List.of() : content(tab).marks(answers);
    }

    void release() {
        contents.values().forEach(TabContent::release);
    }

    /** Whether the tab in front is still waiting for its first content. */
    boolean loading() {
        if (selection == null) return false;
        if (answers == null) return true;
        return answers.briefing().facts().fact(content(front()).part()).loading() && content(front()).marks(answers).isEmpty();
    }

    @Override public void apply(PanelState next) {
        state = next;
        turn(tab(next));
    }

    /** What the window shows, for tests; null until the first answers. */
    CompanyAnswers answers() {
        return answers;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        waiting.stop();
        watch.close();
        contents.values().forEach(TabContent::close);
        desk.context().connection().stateProperty().removeListener(connected);
    }
}
