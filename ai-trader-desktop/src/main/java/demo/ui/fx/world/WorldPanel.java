package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.impact.WorldImpact.Since;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.DemoMode;
import demo.ui.fx.panel.WorkspacePanel;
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
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What happens in the world and which shares it reaches: the running events on the left, the globe that shows where, and
 * the chosen event with the user's shares, the industries and the reasons. A click on a country narrows the events to
 * it; asked for one share, the list holds what reaches this share.
 *
 * <p>Everything slow happens elsewhere, and what is on the screen stays there until something newer is known.
 */
public final class WorldPanel implements WorkspacePanel {
    private static final Logger LOG = Logger.getLogger(WorldPanel.class.getName());
    /** Reactions kept for moments that were looked at, so going back to one is immediate. */
    private static final int KEPT_REACTIONS = 8;
    /** Shares named in the reports whose prices are read from the broker when they are not stored. */
    private static final int READ_NAMED = 12;
    private static final String LINE = "timeline";

    private final WorldDesk desk;
    private final WorldImpact impact;
    private final FxWorkspace workspace;
    private final ResearchServices services;
    private final Executor worker;
    private final ExecutorService newsReader = reader("world-news");
    private final ExecutorService priceReader = reader("world-prices");
    private final ZoneId zone;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.WORLD.label());
    private final BorderPane root = new BorderPane();
    private final WorldFilters filters;
    private final CaseList list;
    private final GlobePane globe;
    private final ShareActions shares;
    private final CaseView caseView;
    private final ShareView shareView;
    private final LooseView looseView;
    private final EmptyState nothing = new EmptyState(Icons.GLOBE, "");
    private final WorldLayout layout;
    private final CheckMenuItem globeItem = new CheckMenuItem("Weltkugel zeigen");
    private final Timeline newsTimer;
    private final PauseTransition ownChanged = new PauseTransition(Duration.millis(400));
    private final PauseTransition pricesChanged = new PauseTransition(Duration.seconds(3));
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean reading = new AtomicBoolean();
    private ObservableValue<Boolean> onScreen;
    private boolean closed;

    /** The events as last read; the archive's until the sources have answered. */
    private WorldCases.Board board = WorldCases.Board.none();
    private WorldView view = WorldView.none();
    private WorldSubject subject = WorldSubject.EVERYBODY;
    private boolean readOnce;
    private int viewTurn, subjectTurn, impactTurn;
    private volatile int priceTurn;
    /** What the user chose last; the chosen line is another one while the filters hide it. */
    private String wish;
    private String chosen = "";
    private String shownPlace = "";
    /** The globe has been turned to something once; from then on only the user turns it. */
    private boolean turned;
    /** Whom the list is about, or will be as soon as the worker has the answer. */
    private Asked asked = new Asked(WorldSubject.Kind.ALL, null);
    private String focused = "";
    /** Directions the user has asked "what if" for, by the event's id. */
    private final Map<String, CaseDirection> assumed = new HashMap<>();
    private CaseImpact supposed;
    /** What prices are compared with, by the moment's id: at now, and while the timeline stands in the past. */
    private String sinceWish, pastWish = LINE;
    private String askedPrices = "";
    private boolean loadingPrices;
    /** Moments whose prices are still the newest; the others are shown until they have been read again. */
    private final Set<Instant> current = new HashSet<>();
    private final Map<Instant, CaseMoves.Reaction> reactions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Instant, CaseMoves.Reaction> eldest) {
            return size() > KEPT_REACTIONS;
        }
    };

    private record Asked(WorldSubject.Kind kind, Company company) {
    }

    WorldPanel(WorldDesk desk, DesktopContext context, FxWorkspace workspace) {
        this(desk, context, context.research(), workspace, context.worker());
    }

    /** @param context null in a test without the rest of the program; then a share has no menu beyond this window */
    WorldPanel(WorldDesk desk, DesktopContext context, ResearchServices services, FxWorkspace workspace, Executor worker) {
        this.desk = desk;
        this.impact = desk.impact();
        this.services = services;
        this.workspace = workspace;
        this.worker = worker;
        zone = impact.zone();
        WorldMemory.State memory = desk.memory().state();
        wish = memory.event();
        sinceWish = memory.since();
        shares = new ShareActions(desk, context, workspace);

        WorldCases cases = impact.cases();
        filters = new WorldFilters(cases.countries(), cases.topics().themes(), zone, this::filtered);
        list = new CaseList(this::chosen, this::opened);
        globe = new GlobePane(cases.situation(), desk.markets(), zone, worker, memory.map(), new GlobePane.Listener() {
            @Override public void country(String code) {
                WorldPanel.this.country(code);
            }

            @Override public void moment() {
                if (globe.time().live()) pastWish = LINE;
                recompute();
            }

            @Override public void mapped(GlobePane.Mode mode) {
                desk.memory().change(state -> state.withMap(mode));
            }
        });
        NewsInGerman german = services == null ? NewsInGerman.none() : services.findOr(NewsInGerman.class, NewsInGerman.none());
        ContextMenu shareMenu = new ContextMenu();
        caseView = new CaseView(impact.companies(), zone, german, shareMenu, new CaseActions());
        shares.attach(shareMenu, () -> caseView.table().company(), caseView.table().node());
        shareView = new ShareView(this::country, shares::chart, shares::menu, this::back);
        looseView = new LooseView(german, this::back);
        StackPane detail = new StackPane(nothing, caseView, shareView, looseView);
        detail.setMinSize(0, 0);
        detail.getStyleClass().add("world-detail");
        for (Node page : detail.getChildren()) page.setVisible(false);

        layout = new WorldLayout(list, globe, detail);
        layout.setBorders(memory.borders());
        layout.showGlobe(memory.globe());
        layout.showList(memory.list());
        filters.onTurn(() -> {
            layout.openDetail(false);
            list(!layout.listWanted());
        });
        layout.onMoved(borders -> desk.memory().change(state -> state.withBorders(borders)));
        layout.onArranged(this::arranged);
        arranged(layout.arrangement());
        root.setTop(filters);
        root.setCenter(layout);
        root.getStyleClass().add("world-panel");
        root.setUserData(this);
        root.getStylesheets().add(WorldPanel.class.getResource("/demo/ui/fx/world.css").toExternalForm());

        globeItem.setSelected(memory.globe());
        globeItem.selectedProperty().addListener((observable, before, wanted) -> {
            layout.showGlobe(wanted);
            // Without the globe there is no line to come back to now with.
            if (!wanted) globe.time().showDay(0);
            desk.memory().change(state -> state.withGlobe(wanted));
        });

        // Whoever opened the window for a share sees that share; otherwise it stands as it was left.
        Optional<Company> wanted = desk.asked();
        filters.set(memory.themes(), memory.place(), memory.subject(), null);
        shownPlace = filters.filter().place();
        if (wanted.isPresent()) {
            about(wanted.get());
        } else if (memory.subject() == WorldSubject.Kind.SHARE && !memory.share().isEmpty()) {
            impact.companies().find(memory.share()).or(() -> desk.own().list().stream().map(Own::company)
                    .filter(company -> company.isin().equals(memory.share())).findFirst()).ifPresent(company -> filters.about(WorldSubject.Kind.SHARE, company));
        }
        subscriptions.add(desk.onAsk(this::ask));
        subscriptions.add(german.onChange(() -> Platform.runLater(() -> {
            if (!closed) showDetail();
        })));

        ownChanged.setOnFinished(event -> recompute());
        subscriptions.add(desk.own().onChange(() -> Platform.runLater(ownChanged::playFromStart)));
        pricesChanged.setOnFinished(event -> {
            current.clear();
            askedPrices = "";
            showDetail();
        });
        followPrices();
        if (workspace != null) subscriptions.add(workspace.onEvent(event -> focus()));
        focus();

        // The sources are read again every ten minutes at the earliest; asking more often changes nothing.
        newsTimer = new Timeline(new KeyFrame(Duration.minutes(10), event -> read()));
        newsTimer.setCycleCount(Animation.INDEFINITE);
        newsTimer.play();
        list.empty().loading("Meldungen werden gelesen");
        board = cases.last();
        if (board.readAt() == null) remember();
        else recompute();
        read();
    }

    private static ExecutorService reader(String name) {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    // ── Reading ─────────────────────────────────────────────────

    /** The events of the last run stand there while the sources are read for the first time. */
    private void remember() {
        worker.execute(() -> {
            WorldCases.Board before = impact.cases().remembered();
            if (before.cases().isEmpty()) return;
            Platform.runLater(() -> {
                if (closed || board.readAt() != null) return;
                board = before;
                recompute();
            });
        });
    }

    /** Reads the news sources; what is shown stays until they have answered. */
    private void read() {
        if (closed || !reading.compareAndSet(false, true)) return;
        state();
        newsReader.execute(() -> {
            WorldCases.Board read = null;
            try {
                read = impact.cases().read();
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Vorgänge der Weltlage konnten nicht gelesen werden.", failure);
            }
            WorldCases.Board next = read;
            reading.set(false);
            Platform.runLater(() -> {
                if (closed) return;
                readOnce = true;
                if (next != null) board = next;
                state();
                recompute();
            });
        });
    }

    /** Whether the sources are being read, and what they delivered. */
    private void state() {
        List<String> lines = new ArrayList<>(board.sources());
        lines.addAll(globe.status());
        filters.state(reading.get(), board.readAt(), lines);
    }

    /** The timeline stands before now. */
    private boolean past() {
        return !globe.time().live() && !globe.time().future();
    }

    /** Works out the events of the moment shown, with what they do to every share. */
    private void recompute() {
        if (closed) return;
        int turn = ++viewTurn;
        subjectTurn++;
        // Nothing is known about events to come; ahead of now the running ones stay.
        boolean past = past();
        Instant moment = past ? globe.time().moment() : impact.clock().instant();
        WorldCases.Board now = board;
        Asked about = new Asked(filters.kind(), filters.company());
        worker.execute(() -> {
            WorldView next;
            WorldSubject found;
            List<Own> own;
            try {
                own = impact.own();
                next = WorldView.of(impact, past ? impact.cases().at(moment) : now, moment);
                found = subject(about, next);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Wirkung der Vorgänge konnte nicht berechnet werden.", failure);
                return;
            }
            Platform.runLater(() -> {
                if (closed || turn != viewTurn) return;
                view = next;
                filters.show(next, own);
                supposed = null;
                // The share asked for may have changed while this was worked out.
                if (about.equals(new Asked(filters.kind(), filters.company()))) {
                    asked = about;
                    subject = found;
                    show();
                } else {
                    resubject();
                }
            });
        });
    }

    /** Works out anew what reaches the share the list is about. */
    private void resubject() {
        int turn = ++subjectTurn;
        WorldView now = view;
        Asked about = new Asked(filters.kind(), filters.company());
        asked = about;
        if (about.company() == null) {
            subject = subject(about, now);
            show();
            return;
        }
        worker.execute(() -> {
            WorldSubject found = subject(about, now);
            Platform.runLater(() -> {
                if (closed || turn != subjectTurn) return;
                subject = found;
                show();
            });
        });
    }

    private WorldSubject subject(Asked about, WorldView now) {
        if (about.kind() == WorldSubject.Kind.ALL) return WorldSubject.EVERYBODY;
        if (about.kind() == WorldSubject.Kind.OWN) return WorldSubject.MINE;
        if (about.company() == null) return new WorldSubject(about.kind(), null, Map.of(), List.of());
        List<WorldCase> running = now.entries().stream().map(WorldView.Entry::worldCase)
                .filter(worldCase -> worldCase.state(now.moment()) != WorldCase.State.QUIET).toList();
        Map<String, CaseImpact.CompanyStep> steps = new LinkedHashMap<>();
        for (ImpactChain.CompanyCase found : impact.chain().cases(about.company(), running)) steps.put(found.worldCase().id(), found.step());
        return new WorldSubject(about.kind(), about.company(), steps, impact.chain().exposures(about.company().isin()));
    }

    // ── What the user chooses ───────────────────────────────────

    /** Another filter, or another share. */
    private void filtered() {
        filtered(true);
    }

    /** @param events the events are what the user wants to see now, also where there is room for one part only */
    private void filtered(boolean events) {
        if (events) list(true);
        WorldFilter filter = filters.filter();
        Company company = filters.company();
        desk.memory().change(state -> state.withFilter(filter.themes(), filter.place(), filters.kind(),
                filters.kind() == WorldSubject.Kind.SHARE && company != null ? company.isin() : ""));
        if (!filter.place().equals(shownPlace)) {
            shownPlace = filter.place();
            if (filter.codes().size() == 1) globe.visit(filter.codes().iterator().next());
            else {
                globe.globe().select(null);
                for (MarketRegion region : MarketRegion.values()) if (region.label().equals(filter.place())) globe.globe().flyToRegion(region);
            }
        }
        if (asked.equals(new Asked(filters.kind(), company))) show();
        else resubject();
    }

    /** "Weltlage zur Aktie", from wherever in the program. */
    private void ask(Company company) {
        about(company);
        layout.openDetail(false);
        resubject();
    }

    private void about(Company company) {
        turned = false;
        filters.reset();
        filters.about(WorldSubject.Kind.SHARE, company);
        shownPlace = "";
        wish = CaseRow.Share.KEY;
        desk.memory().change(state -> state.withFilter(Set.of(), "", WorldSubject.Kind.SHARE, company.isin()).withEvent(CaseRow.Share.KEY));
    }

    /** The share the user works with in the other windows; for a warrant the one behind it. */
    private void focus() {
        Instrument instrument = workspace == null ? null : workspace.focusSelection().map(Selection::instrument).orElse(null);
        String id = instrument == null ? "" : instrument.id();
        if (id.equals(focused) && (filters.focus() != null || id.isEmpty())) return;
        focused = id;
        filters.focus(desk.own().share(instrument).orElse(null));
        if (filters.kind() == WorldSubject.Kind.FOCUS && !asked.equals(new Asked(WorldSubject.Kind.FOCUS, filters.focus()))) resubject();
    }

    /** A click on a country, on the globe or in a list of countries: its events. */
    private void country(String code) {
        filters.place(code);
        filtered(code != null && view.byCountry().containsKey(code));
    }

    /** Another line of the list, by mouse, keyboard or an advisor: its page and its countries. */
    private void chosen(CaseRow row) {
        chosen = row.key();
        wish = chosen;
        desk.memory().change(state -> state.withEvent(chosen));
        fly(row);
        showDetail();
    }

    /** A click on a line opens its page also where the page stands in place of the list. */
    private void opened(CaseRow row) {
        layout.openDetail(true);
    }

    private void back() {
        layout.openDetail(false);
    }

    /** Where there is room for either: the events, or the globe. */
    private void list(boolean wanted) {
        layout.showList(wanted);
        filters.showTurn(layout.arrangement() == WorldLayout.Arrangement.ONE_AT_A_TIME, layout.listWanted());
        desk.memory().change(state -> state.withList(wanted));
    }

    /** Turns the globe to where it happens: the partner country says more than the one that is in half of all events. */
    private void fly(CaseRow row) {
        String code = switch (row) {
            case CaseRow.Event event -> {
                WorldCase worldCase = event.entry().worldCase();
                yield !worldCase.partner().isEmpty() ? worldCase.partner() : worldCase.actors().isEmpty() ? "" : worldCase.actors().get(0);
            }
            case CaseRow.Share share -> subject.exposures().isEmpty() ? share.company().home() : subject.exposures().get(0).country();
            case CaseRow.Loose loose -> "";
        };
        if (!code.isEmpty()) globe.globe().flyToCountry(code);
    }

    /** What the user does on the page of an event. */
    private final class CaseActions implements CaseView.Actions {
        @Override public void country(String code) {
            globe.visit(code);
        }

        @Override public void assume(CaseDirection direction) {
            if (caseView.state() == null) return;
            assumed.put(caseView.state().impact().worldCase().id(), direction);
            showDetail();
        }

        @Override public void since(Since moment) {
            if (past()) {
                pastWish = moment.id();
            } else {
                sinceWish = moment.id();
                desk.memory().change(state -> state.withSince(moment.id()));
            }
            showDetail();
        }

        @Override public void chart(Company share) {
            shares.chart(share);
        }

        @Override public void menu(Company share, Node at) {
            shares.menu(share, at);
        }

        @Override public void looked(Company share) {
            desk.prepare(share);
        }

        @Override public void back() {
            WorldPanel.this.back();
        }
    }

    // ── Showing ─────────────────────────────────────────────────

    /** Brings list, page and map up to date with what is known and chosen. */
    private void show() {
        List<CaseRow> rows = rows();
        if (rows.isEmpty()) explain();
        list.show(rows);
        if (!rows.isEmpty()) {
            if (rows.stream().anyMatch(row -> row.key().equals(wish))) chosen = wish;
            else if (rows.stream().noneMatch(row -> row.key().equals(chosen))) chosen = first(rows);
        } else if (readOnce) {
            chosen = "";
        }
        if (list.selected() == null || !list.selected().key().equals(chosen)) {
            list.select(chosen);
            list.reveal();
        }
        if (!turned && list.selected() != null) {
            if (filters.filter().place().isEmpty()) fly(list.selected());
            turned = true;
        }
        showDetail();
        state();
    }

    private List<CaseRow> rows() {
        WorldFilter filter = filters.filter();
        List<CaseRow> rows = new ArrayList<>();
        if (subject.single()) {
            // For one share the surest comes first, not the most reported.
            List<CaseRow> events = new ArrayList<>();
            subject.steps().forEach((id, step) -> view.find(id).filter(filter::takes)
                    .ifPresent(entry -> events.add(new CaseRow.Event(entry, step, view.moment(), zone))));
            rows.add(new CaseRow.Share(subject.company(), subject.exposures().size(), events.size()));
            rows.addAll(events);
            return rows;
        }
        for (WorldView.Entry entry : view.entries()) {
            if (filter.takes(entry) && subject.takes(entry)) rows.add(new CaseRow.Event(entry, null, view.moment(), zone));
        }
        if (subject.kind() == WorldSubject.Kind.ALL) {
            List<CaseReport> loose = view.board().others().stream().filter(filter::takes).toList();
            if (!loose.isEmpty()) rows.add(new CaseRow.Loose(loose, filter.place()));
        }
        return rows;
    }

    /** What to look at first: the share asked for, else the event most reported among those that reach the user's shares. */
    private static String first(List<CaseRow> rows) {
        return rows.stream().filter(row -> row instanceof CaseRow.Event event && !event.entry().own().isEmpty()).findFirst()
                .filter(row -> !(rows.get(0) instanceof CaseRow.Share)).orElse(rows.get(0)).key();
    }

    /** Why the list is empty, and the way out. */
    private void explain() {
        EmptyState empty = list.empty();
        WorldFilter filter = filters.filter();
        if (view.entries().isEmpty() && view.board().others().isEmpty()) {
            if (!readOnce) empty.loading("Meldungen werden gelesen");
            else empty.show(Icons.NEWS, "Gerade ist keine Nachrichtenquelle erreichbar.").reason(String.join("\n", board.sources())).action("Noch einmal", this::read);
            return;
        }
        boolean onlyPlace = filter.themes().isEmpty() && filter.text().isEmpty() && !filter.place().isEmpty();
        String text = subject.kind() == WorldSubject.Kind.OWN && filter.everything() ? "Gerade trifft kein Vorgang deine Werte."
                : subject.kind() == WorldSubject.Kind.ALL && onlyPlace ? "Gerade läuft hier nichts: " + filter.place() + "." : "Kein Vorgang passt zu den Filtern.";
        empty.show(Icons.FILTER, text).action("Alle Vorgänge zeigen", () -> {
            filters.reset();
            filtered();
        });
    }

    private void showDetail() {
        CaseRow row = list.selected();
        switch (row) {
            case CaseRow.Event event -> event(event);
            case CaseRow.Loose loose -> looseView.show(loose.reports(), loose.place(), view.moment(), zone);
            case CaseRow.Share share -> shareView.show(share.company(), impact.own(share.company().isin()).map(Own::where).orElse(""),
                    subject.exposures(), reaching(), impact.companies().industries(), impact.cases().countries());
            case null -> nothing.show(Icons.GLOBE, readOnce ? "Kein Vorgang gewählt." : "");
        }
        for (Node page : List.of(nothing, caseView, shareView, looseView)) {
            page.setVisible(page == switch (row) {
                case CaseRow.Event event -> caseView;
                case CaseRow.Loose loose -> looseView;
                case CaseRow.Share share -> shareView;
                case null -> readOnce ? nothing : null;
            });
        }
        if (row == null) layout.openDetail(false);
        globe.show(CaseMarks.of(view, row, subject));
    }

    /** How many of the events that reach the share run in each country. */
    private Map<String, Integer> reaching() {
        Map<String, Integer> counts = new HashMap<>();
        for (String id : subject.steps().keySet()) {
            view.find(id).ifPresent(entry -> HeadlinePlaces.spread(entry.worldCase().countries()).forEach(code -> counts.merge(code, 1, Integer::sum)));
        }
        return counts;
    }

    private void event(CaseRow.Event event) {
        WorldCase worldCase = event.entry().worldCase();
        CaseImpact shown = event.entry().impact();
        CaseDirection direction = assumed.get(worldCase.id());
        if (direction != null && direction != shown.assumed()) {
            if (supposed != null && supposed.worldCase().equals(worldCase) && supposed.assumed() == direction) shown = supposed;
            else suppose(worldCase, direction);
        }
        List<Since> moments = moments(worldCase);
        String wanted = past() ? pastWish : sinceWish;
        Since since = moments.stream().filter(moment -> moment.id().equals(wanted)).findFirst().orElse(moments.get(0));
        prices(shown, since, event.step());
        caseView.show(new CaseView.State(shown, moments, since, reactions.get(since.time()), loadingPrices, view.ownShares(), event.step(), view.moment()));
    }

    /** Looking back, "since then" is the first thing one wants to compare with. */
    private List<Since> moments(WorldCase worldCase) {
        List<Since> moments = new ArrayList<>(impact.moments(worldCase));
        if (past()) {
            moments.add(0, new Since(LINE, "Zeitleiste (" + CaseText.day(view.moment(), zone) + ")", view.moment()));
        }
        return moments;
    }

    /** "What if": the impact for the other direction. */
    private void suppose(WorldCase worldCase, CaseDirection direction) {
        int turn = ++impactTurn;
        worker.execute(() -> {
            CaseImpact other = impact.impact(worldCase, direction);
            Platform.runLater(() -> {
                if (closed || turn != impactTurn) return;
                supposed = other;
                showDetail();
            });
        });
    }

    /** Reads what the prices did since then: first from what is stored, then fresh ones for the shares that matter here. */
    private void prices(CaseImpact shown, Since since, CaseImpact.CompanyStep about) {
        String wanted = shown.worldCase().id() + "|" + since.time() + "|" + (about == null ? "" : about.company().isin());
        if (wanted.equals(askedPrices)) return;
        askedPrices = wanted;
        loadingPrices = true;
        int turn = ++priceTurn;
        boolean stored = current.contains(since.time());
        Map<String, Company> some = new LinkedHashMap<>();
        if (about != null) some.put(about.company().isin(), about.company());
        shown.own().forEach(step -> some.putIfAbsent(step.company().isin(), step.company()));
        shown.companies().stream().filter(step -> step.named() > 0).limit(READ_NAMED).forEach(step -> some.putIfAbsent(step.company().isin(), step.company()));
        try {
            priceReader.execute(() -> {
                try {
                    if (turn != priceTurn) return;
                    if (!stored) {
                        CaseMoves.Reaction first = impact.reaction(since.time());
                        Platform.runLater(() -> put(turn, since, first, true));
                    }
                    if (turn != priceTurn) return;
                    CaseMoves.Reaction fresh = impact.reaction(since.time(), some.values());
                    Platform.runLater(() -> put(turn, since, fresh, false));
                } catch (RuntimeException failure) {
                    LOG.log(Level.WARNING, "Kurse zu einem Vorgang konnten nicht gelesen werden.", failure);
                    Platform.runLater(() -> put(turn, since, null, false));
                }
            });
        } catch (RejectedExecutionException closing) {
            // The window is being closed.
        }
    }

    private void put(int turn, Since since, CaseMoves.Reaction reaction, boolean more) {
        if (closed) return;
        if (reaction != null) {
            reactions.put(since.time(), reaction);
            current.add(since.time());
        }
        if (turn != priceTurn) return;
        loadingPrices = more;
        showDetail();
    }

    // ── The window ──────────────────────────────────────────────

    /** New days of the whole market arrive while this window is on the screen. */
    private void followPrices() {
        HistoryKeeper keeper = services == null ? null : services.find(HistoryKeeper.class).orElse(null);
        if (keeper == null) return;
        String owner = "world-" + System.identityHashCode(this);
        Runnable silence = keeper.listen(new HistoryKeeper.Listener() {
            @Override public void updated(HistoryKeeper.Update update) {
                Platform.runLater(() -> {
                    // At most every few seconds, however many shares arrive.
                    if (!closed && pricesChanged.getStatus() != Animation.Status.RUNNING) pricesChanged.playFromStart();
                });
            }
        });
        subscriptions.add(silence::run);
        String market = DemoMode.active() ? IndexUniverses.DEMO_US : "sp500";
        onScreen = root.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).orElse(false);
        ChangeListener<Boolean> follow = (observable, before, visible) -> {
            if (visible) keeper.show(owner, market);
            else keeper.hide(owner);
        };
        onScreen.addListener(follow);
        subscriptions.add(() -> {
            onScreen.removeListener(follow);
            keeper.hide(owner);
        });
    }

    private void arranged(WorldLayout.Arrangement arrangement) {
        caseView.showBack(arrangement.narrow());
        shareView.showBack(arrangement.narrow());
        looseView.showBack(arrangement.narrow());
        filters.showTurn(arrangement == WorldLayout.Arrangement.ONE_AT_A_TIME, layout.listWanted());
    }

    /** The choice of the map mode, for the middle of the window's title bar. */
    @Override public Node headerCentre() {
        return globe.modes();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(globeItem);
        items.addAll(globe.modeItems());
        items.add(new SeparatorMenuItem());
        items.add(caseView.table().columns());
        return items;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return globe.globe().presentation();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        globe.refresh();
        read();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        closed = true;
        newsTimer.stop();
        ownChanged.stop();
        pricesChanged.stop();
        subscriptions.forEach(Subscription::close);
        globe.close();
        newsReader.shutdownNow();
        priceReader.shutdownNow();
    }

    // ── For tests ───────────────────────────────────────────────

    WorldView view() {
        return view;
    }

    WorldFilters filters() {
        return filters;
    }

    CaseList list() {
        return list;
    }

    GlobePane globe() {
        return globe;
    }

    CaseView caseView() {
        return caseView;
    }

    ShareView shareView() {
        return shareView;
    }

    LooseView looseView() {
        return looseView;
    }

    WorldLayout layout() {
        return layout;
    }
}
