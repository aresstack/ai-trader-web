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
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.Luggage;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.BriefingDesk;
import demo.ui.fx.research.briefing.BriefingWatch;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Unternehmen": everything there is to read about a company, in six tabs. Only the tab in front is filled, from what is
 * stored at first and then from whatever the sources add. Whoever wants to see two of them beside each other takes one out
 * into a window of its own, which is another one of these with this tab only; the tab goes there as it is ({@link #leave}).
 * An index or a fund has no balance sheet: only the figures of its price are shown then, and the tab the user wanted is
 * back with the next share. For a warrant the frame around the window finds the share behind it, so a product itself never
 * gets here.
 */
public final class CompanyWindow implements WorkspacePanel, CompanyPage {
    /** What the tabs are made of. */
    private static final Set<BriefingFacts.Part<?>> PARTS = Set.of(BriefingFacts.COMPANY, BriefingFacts.ANALYSTS, BriefingFacts.PRICES, BriefingFacts.MARKET,
            BriefingFacts.CALENDAR);
    /** The first answers take less than this; a turning wheel for that time would only flicker. */
    private static final Duration PATIENCE = Duration.millis(350);

    private final BriefingDesk desk;
    private final FxWorkspace workspace;
    private final RatingSettings ratings;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.COMPANY.label());
    private final TabRow tabs = new TabRow(this::choose);
    private final StackPane stage = new StackPane();
    private final EmptyState gap = new EmptyState(Icons.BUILDING, "");
    private final SourceLine foot;
    private final BorderPane root = new BorderPane();
    private final Map<CompanyTab, Sheet> sheets = new EnumMap<>(CompanyTab.class);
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
    /** What a tab has brought along from its window before; it does until this window has answers of its own. */
    private Packed brought;
    private boolean closed;

    /** A tab that has been looked at, and the link by which it knows its window. */
    private record Sheet(TabContent content, PageLink page) {
    }

    /**
     * A tab on its way to another window.
     *
     * @param sheet   null for one nobody has looked at yet
     * @param about   what the window it comes from was about
     * @param answers what is known about that; null when nothing was yet
     * @param reading whether its content is being read because the user wants it
     */
    private record Packed(Sheet sheet, Selection about, CompanyAnswers answers, PageCurrency currency, boolean reading) implements Luggage {
        boolean isAbout(Selection next) {
            return about != null && next != null && about.instrument().id().equals(next.instrument().id());
        }

        @Override public void close() {
            if (sheet != null) sheet.content().close();
        }
    }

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
        foot = new SourceLine(desk.clock());
        stage.setMinSize(0, 0);
        root.setTop(tabs);
        root.setCenter(stage);
        root.setBottom(foot);
        root.setOnContextMenuRequested(this::offer);
        waiting.setOnFinished(done -> {
            if (answers == null && selection != null) gap(gap.loading("Wird geladen …").action(null, null));
        });
        desk.context().connection().stateProperty().addListener(connected);
        paint();
    }

    private static CompanyTab tab(PanelState state) {
        return state.settings() instanceof PanelSettings.CompanySettings company ? company.tab() : CompanyTab.PROFILE;
    }

    /** The tabs that stand in this window, from left to right. */
    List<CompanyTab> views() {
        return state.settings() instanceof PanelSettings.CompanySettings company ? company.tabs() : List.of(CompanyTab.values());
    }

    @Override public boolean quarters() {
        return state.settings() instanceof PanelSettings.CompanySettings company && company.quarters();
    }

    @Override public void quarters(boolean wanted) {
        if (wanted != quarters()) workspace.execute(new WorkspaceCommand.ShowQuarters(state.panelId(), wanted));
    }

    // ── The security ──────────────────────────────────────────

    @Override public void selectionChanged(Selection next) {
        selection = next;
        if (watch.follow(next)) {
            reading.clear();
            if (brought != null && !brought.isAbout(next)) brought = null;
            answers = brought == null ? null : brought.answers();
            if (brought != null && brought.reading()) reading.add(brought.sheet().content().tab());
            if (answers == null) {
                stage.getChildren().clear();
                waiting.playFromStart();
            }
        }
        paint();
    }

    private void answered(CompanyAnswers next) {
        if (closed) return;
        brought = null;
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
            case INDEX -> "Ein Index ist keine Firma. Das gibt es bei den Aktien darin.";
            case FUND -> "Ein Fonds ist keine Firma. Das gibt es bei den Aktien darin.";
            case OTHER -> "Das gibt es nur bei Aktien.";
            case STOCK, DERIVATIVE -> "";
        };
        if (!reason.isEmpty()) for (CompanyTab tab : views()) if (tab != CompanyTab.FIGURES) gone.put(tab, reason);
        return gone;
    }

    /** The tab in front: the one the user wants, or the only one this kind of security has, if it stands in this window. */
    CompanyTab front() {
        return gone().containsKey(wanted) && views().contains(CompanyTab.FIGURES) ? CompanyTab.FIGURES : wanted;
    }

    private TabContent content(CompanyTab tab) {
        return sheets.computeIfAbsent(tab, wanted -> {
            PageLink page = new PageLink(this);
            TabContent content = switch (wanted) {
                case PROFILE -> new ProfileTab(page);
                case BALANCE -> new BalanceTab(page);
                case FORECAST -> new ForecastTab(page);
                case DIVIDENDS -> new DividendTab(page);
                case ANALYSTS -> new RatingsTab(page, ratings);
                case FIGURES -> new FiguresTab(page);
            };
            // Never wider than the window: what has no room there wraps, leaves or rolls.
            content.node().setMinSize(0, 0);
            return new Sheet(content, page);
        }).content();
    }

    /** Shows what is known in the tab in front; everything else waits until it is looked at. */
    private void paint() {
        if (closed) return;
        CompanyTab front = front();
        Map<CompanyTab, String> gone = gone();
        tabs.show(views(), front, gone);
        if (gone.containsKey(front)) {
            // Nothing in this window has anything for it, the figures stand in another one.
            waiting.stop();
            Instead there = Instead.of(SecurityForm.of(selection.instrument()));
            gap(gap.show(Icons.BUILDING, gone.get(front)).reason("").action(there == null ? null : there.text(), there == null ? null : () -> open(there.kind())));
            foot(null);
            return;
        }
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
        foot.show(content == null ? TabContent.Origin.NONE : content.origin(answers), content != null && reading.contains(content.tab()) ? "Wird aktualisiert …" : "");
    }

    // ── Reading anew ──────────────────────────────────────────

    /** Reads what the tab lives on, whether or not it is old. */
    private void load(TabContent content) {
        SecurityInformation information = desk.context().securityInfo();
        if (answers == null || information == null || !reading.add(content.tab())) return;
        String isin = answers.isin();
        long of = selection == null ? 0 : selection.instrument().hashCode();
        // The tab may stand in another window when the answer comes.
        PageLink page = sheets.get(content.tab()).page();
        desk.context().worker().execute(() -> {
            try {
                if (!isin.isEmpty() && content.part() == BriefingFacts.COMPANY) information.refreshFundamentals(isin);
                if (!isin.isEmpty() && content.part() == BriefingFacts.ANALYSTS) information.refreshAnalysts(isin);
            } catch (RuntimeException unreadable) {
                // What is stored stays; the loader says why there is nothing new.
            }
            Platform.runLater(() -> page.window().loaded(content.tab(), of));
        });
        paint();
    }

    private void loaded(CompanyTab tab, long of) {
        if (closed || selection == null || selection.instrument().hashCode() != of) return;
        reading.remove(tab);
        watch.reckon();
        paint();
    }

    @Override public void refresh() {
        watch.refresh();
        if (answers == null || nothing()) return;
        TabContent content = content(front());
        content.refresh();
        if (content.part() != BriefingFacts.PRICES) load(content);
    }

    // ── What a click does ─────────────────────────────────────

    @Override public BriefingDesk desk() {
        return desk;
    }

    @Override public PageCurrency currency() {
        return brought == null ? watch.currency() : brought.currency();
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

    /** What can be done with the company, by a right click anywhere: over the ratings that includes an alarm for the next one. */
    private void offer(ContextMenuEvent event) {
        if (selection == null) return;
        InstrumentActions.show(desk.context().research(), new InstrumentActions.Target(selection.instrument(), selection.listing(), null,
                front() == CompanyTab.ANALYSTS ? PanelKind.ANALYSTS : PanelKind.COMPANY, root), event.getScreenX(), event.getScreenY());
        event.consume();
    }

    // ── Window ────────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return answers == null || nothing() ? List.of() : content(front()).options();
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    /** What an advisor can name in a tab; nothing in one this kind of security does not have. */
    List<TabContent.Mark> marks(CompanyTab tab) {
        return answers == null || gone().containsKey(tab) ? List.of() : content(tab).marks(answers);
    }

    void release() {
        sheets.values().forEach(sheet -> sheet.content().release());
    }

    /** Whether this kind of security has nothing for any tab in this window. */
    private boolean nothing() {
        return gone().containsKey(front());
    }

    /** Whether the tab in front is still waiting for its first content. */
    boolean loading() {
        if (selection == null || nothing()) return false;
        if (answers == null) return true;
        return answers.briefing().facts().fact(content(front()).part()).loading() && content(front()).marks(answers).isEmpty();
    }

    @Override public void apply(PanelState next) {
        boolean before = quarters();
        List<CompanyTab> stood = views();
        state = next;
        if (!stood.equals(views())) {
            // What stands in another window now has been taken there; what is left of it here is of no use any more.
            for (CompanyTab tab : List.copyOf(sheets.keySet())) if (!views().contains(tab)) sheets.remove(tab).content().close();
            wanted = tab(next);
            paint();
            return;
        }
        if (before != quarters() && tab(next) == wanted) paint();
        turn(tab(next));
    }

    // ── From window to window ─────────────────────────────────

    @Override public TabStrip tabStrip() {
        return tabs;
    }

    /** The tab goes as it is, with every line the user has opened, and with what is known, so that it is there at once in the other window. */
    @Override public Luggage leave(String view) {
        CompanyTab tab = CompanyTab.valueOf(view);
        boolean reads = reading.remove(tab);
        return new Packed(sheets.remove(tab), selection, answers, currency(), reads);
    }

    @Override public void enter(String view, Luggage luggage) {
        if (closed || !(luggage instanceof Packed packed)) {
            luggage.close();
            return;
        }
        CompanyTab tab = CompanyTab.valueOf(view);
        if (packed.sheet() != null) {
            packed.sheet().page().leadTo(this);
            Sheet before = sheets.put(tab, packed.sheet());
            if (before != null) before.content().close();
        }
        if (selection == null) brought = packed.answers() == null ? null : packed;
        else if (packed.reading() && packed.isAbout(selection)) reading.add(tab);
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
        sheets.values().forEach(sheet -> sheet.content().close());
        desk.context().connection().stateProperty().removeListener(connected);
    }
}
