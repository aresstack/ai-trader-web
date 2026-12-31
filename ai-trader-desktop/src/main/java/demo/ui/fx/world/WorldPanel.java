package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.impact.WorldImpact.Since;
import com.aresstack.aitrader.application.impact.WorldScope;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.DemoMode;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.events.EventViews;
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
import javafx.collections.ObservableMap;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * What happens in the world and which shares it reaches: the running events on the left, the globe that shows where, and
 * the chosen event with the user's shares, the industries and the reasons. A click on a country narrows the events to
 * it; asked for one share, the list holds what reaches this share. The headlines run along the top. The globe can have
 * the window to itself; the card of a country then names its events, and a chosen one opens its page beside the globe.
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
    /** So many events the card of a country names while the map shows events, and otherwise; a click on the rest leads to the list. */
    private static final int CARD_EVENTS = 5, CARD_EVENTS_ASIDE = 2;
    private static final String MORE = "more";
    /** So many headlines run by that belong to no event. */
    private static final int LOOSE_HEADLINES = 15;
    /** In a lower window every line counts for the globe and the events, so no headlines run there. */
    private static final double LOW = 400;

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
    private final NewsTicker ticker;
    private final WorldFilters filters;
    private final LinkedScope linked;
    private final CaseList list;
    private final GlobePane globe;
    private final ShareActions shares;
    private final CaseView caseView;
    private final ShareView shareView;
    private final LooseView looseView;
    private final NewsInGerman german;
    private final EmptyState nothing = new EmptyState(Icons.GLOBE, "");
    private final WorldLayout layout;
    private final WorldStatus status;
    private final CheckMenuItem globeItem = new CheckMenuItem("Weltkugel zeigen");
    private final CheckMenuItem tickerItem = new CheckMenuItem("Schlagzeilen oben durchlaufen lassen");
    private final Timeline newsTimer;
    private final PauseTransition secondLook = new PauseTransition(Duration.minutes(1));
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
    /** What reaches the share asked for is being worked out. */
    private boolean seeking;
    private boolean readOnce;
    private int viewTurn, subjectTurn, impactTurn;
    private volatile int priceTurn;
    /** What the user chose last; the chosen line is another one while the filters hide it. */
    private String wish;
    private String chosen = "";
    /** The report behind each headline at the top, by the event's id and its own. */
    private Map<String, CaseReport> reports = Map.of();
    /** What the globe was turned to last because the events were narrowed to it. */
    private WorldFilter shownPlace = WorldFilter.ALL;
    /** What the globe says about industries; null until the companies of the countries have been read. */
    private IndustryMap industries;
    private boolean readingMoves;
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
        linked = new LinkedScope(workspace, filters, new WorldScope(cases.countries()), this::scopeChanged);
        list = new CaseList(this::chosen, this::opened);
        globe = new GlobePane(cases.situation(), desk.markets(), zone, worker, memory.map(), new GlobePane.Listener() {
            @Override public void country(String code) {
                WorldPanel.this.country(code);
            }

            @Override public void moment() {
                if (globe.time().live()) pastWish = LINE;
                recompute();
                moves();
            }

            @Override public void mapped(GlobePane.Mode mode) {
                desk.memory().change(state -> state.withMap(mode));
                moves();
            }

            @Override public void learnt() {
                // The first word comes while the globe is still being built.
                if (WorldPanel.this.globe != null && !closed) state();
            }
        });
        globe.globe().card().fold(memory.look().folded());
        globe.globe().card().onFold(folded -> desk.memory().change(state -> state.withLook(look -> look.withFolded(folded))));
        globe.globe().card().onRow(this::open);
        status = new WorldStatus(globe.centres(), zone, globe.globe()::flyToRegion);
        german = services == null ? NewsInGerman.none() : services.findOr(NewsInGerman.class, NewsInGerman.none());
        ContextMenu shareMenu = new ContextMenu();
        caseView = new CaseView(impact.companies(), zone, german, shareMenu, new CaseActions());
        shares.attach(shareMenu, () -> caseView.table().company(), caseView.table().node());
        shares.list(caseView.table());
        shareView = new ShareView(this::country, shares::chart, shares::menu, this::back);
        looseView = new LooseView(german, this::back);
        StackPane detail = new StackPane(nothing, caseView, shareView, looseView);
        detail.setMinSize(0, 0);
        detail.getStyleClass().add("world-detail");
        for (Node page : detail.getChildren()) page.setVisible(false);

        layout = new WorldLayout(list, globe, detail);
        layout.setBorders(memory.borders());
        layout.showGlobe(memory.look().globe());
        layout.showAlone(memory.look().alone());
        layout.showList(memory.look().list());
        globe.showEvents(this::events);
        filters.onTurn(this::turn);
        ticker = new NewsTicker(this::headline, coming -> german.wish(coming.stream().map(item -> reports.get(item.key())).filter(Objects::nonNull)
                .map(CaseReport::headline).toList()));
        ticker.managedProperty().bind(ticker.visibleProperty());
        ticker.visibleProperty().bind(tickerItem.selectedProperty().and(root.heightProperty().greaterThan(LOW).or(root.heightProperty().isEqualTo(0))));
        layout.onMoved(borders -> desk.memory().change(state -> state.withBorders(borders)));
        layout.onArranged(this::arranged);
        arranged(layout.arrangement());
        root.setTop(new VBox(ticker, filters));
        root.setCenter(layout);
        root.getStyleClass().add("world-panel");
        root.setUserData(this);
        root.getStylesheets().add(WorldPanel.class.getResource("/demo/ui/fx/world.css").toExternalForm());

        globeItem.setSelected(memory.look().globe());
        globeItem.selectedProperty().addListener((observable, before, wanted) -> {
            layout.showGlobe(wanted);
            arranged(layout.arrangement());
            // Without the globe there is no line to come back to now with.
            if (!wanted) globe.time().showDay(0);
            desk.memory().change(state -> state.withLook(look -> look.withGlobe(wanted)));
        });
        tickerItem.setSelected(memory.look().ticker());
        tickerItem.selectedProperty().addListener((observable, before, wanted) ->
                desk.memory().change(state -> state.withLook(look -> look.withTicker(wanted))));

        // Whoever opened the window for a share sees that share; otherwise it stands as it was left.
        Optional<WorldDesk.Question> wanted = desk.asked();
        filters.set(memory.themes(), memory.subject(), null);
        if (wanted.isPresent()) {
            about(wanted.get());
        } else if (memory.subject() == WorldSubject.Kind.SHARE && !memory.share().isEmpty()) {
            impact.companies().find(memory.share()).or(() -> desk.own().list().stream().map(Own::company)
                    .filter(company -> company.isin().equals(memory.share())).findFirst()).ifPresent(company -> filters.about(WorldSubject.Kind.SHARE, company));
        }
        subscriptions.add(desk.onAsk(this::ask));
        subscriptions.add(desk.opened(this));
        subscriptions.add(german.onChange(() -> Platform.runLater(() -> {
            if (closed) return;
            showDetail();
            headlines();
        })));

        ownChanged.setOnFinished(event -> recompute());
        subscriptions.add(desk.own().onChange(() -> Platform.runLater(ownChanged::playFromStart)));
        pricesChanged.setOnFinished(event -> {
            current.clear();
            askedPrices = "";
            showDetail();
            moves();
        });
        followPrices();
        industries();
        if (workspace != null) subscriptions.add(workspace.onEvent(event -> focus()));
        focus();

        // The news come in by themselves; the work is in putting the events together, so it is done now and then.
        newsTimer = new Timeline(new KeyFrame(Duration.minutes(10), event -> read()));
        newsTimer.setCycleCount(Animation.INDEFINITE);
        newsTimer.play();
        // Right after the start of the program not every source may have answered the first time.
        secondLook.setOnFinished(event -> read());
        secondLook.play();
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

    /** The large companies of the countries; the globe can show industries as soon as they are there. */
    private void industries() {
        worker.execute(() -> {
            CountryIndustries world;
            List<Own> own;
            try {
                world = desk.industries().get();
                own = impact.own();
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Branchen der Länder konnten nicht gelesen werden.", failure);
                return;
            }
            Platform.runLater(() -> {
                if (closed) return;
                industries = new IndustryMap(world, desk.industries()::reachable, () -> impact.clock().instant().atZone(zone).toLocalDate());
                industries.own(own);
                industries.choose(filters.filter().choice());
                filters.know(world);
                globe.show(industries);
                if (filters.filter().industry() != null) show();
                moves();
            });
        });
    }

    /** What the shares did today, for the industries on the globe; only read while they are shown, and only at now. */
    private void moves() {
        if (industries == null || globe.mode() != GlobePane.Mode.INDUSTRIES || readingMoves) return;
        if (!globe.time().live()) {
            industries.prices(null);
            globe.show(industries);
            return;
        }
        readingMoves = true;
        try {
            priceReader.execute(() -> {
                CaseMoves.Reaction read = null;
                try {
                    read = impact.reaction(impact.clock().instant());
                } catch (RuntimeException failure) {
                    LOG.log(Level.WARNING, "Kurse für die Branchen der Länder konnten nicht gelesen werden.", failure);
                }
                CaseMoves.Reaction next = read;
                Platform.runLater(() -> {
                    readingMoves = false;
                    if (closed || next == null) return;
                    industries.prices(globe.time().live() ? next : null);
                    globe.show(industries);
                });
            });
        } catch (RejectedExecutionException closing) {
            readingMoves = false;
        }
    }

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

    /** Reads the news there are now; what is shown stays until the events are put together. */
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
        List<WorldStatus.Line> known = new ArrayList<>(globe.status());
        List<String> lines = new ArrayList<>(board.sources());
        for (WorldStatus.Line line : known) lines.add(line.name() + ": " + line.text());
        filters.state(reading.get(), board.readAt(), lines);
        int running = (int) view.entries().stream().filter(entry -> entry.worldCase().state(view.moment()) != WorldCase.State.QUIET).count();
        String text = running == 0 && reading.get() ? "Meldungen werden gelesen"
                : WorldText.events(running) + (board.readAt() == null ? "" : " · Stand " + CaseText.time(board.readAt(), zone)) + (reading.get() ? ", wird erneuert" : "");
        known.add(0, new WorldStatus.Line(GlobePane.Mode.CASES.icon(), "Vorgänge aus den Meldungen", text, String.join("\n", board.sources())));
        status.show(globe.time().moment(), known);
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
                if (industries != null) {
                    industries.own(own);
                    globe.show(industries);
                }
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
            seeking = false;
            subject = subject(about, now);
            show();
            return;
        }
        seeking = true;
        worker.execute(() -> {
            WorldSubject found = subject(about, now);
            Platform.runLater(() -> {
                if (closed || turn != subjectTurn) return;
                seeking = false;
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
        if (events && layout.arrangement() == WorldLayout.Arrangement.ONE_AT_A_TIME) list(true);
        linked.chosen();
        WorldFilter filter = filters.filter();
        Company company = filters.company();
        desk.memory().change(state -> state.withFilter(filter.themes(), filters.kind(), filters.asked() == null ? "" : filters.asked().isin()));
        if (!filter.samePlace(shownPlace)) turnToPlace();
        mapIndustry();
        if (asked.equals(new Asked(filters.kind(), company))) show();
        else resubject();
    }

    /**
     * What the windows linked with this one are narrowed to now. It comes for the user's own choice as well, which is on the
     * screen by then.
     */
    @Override public void scopeChanged(MarketScope scope) {
        if (!closed && linked.heard(scope)) filtered(false);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return linked.gaps();
    }

    /** The globe turns to what the events are narrowed to and marks it; for the whole world it stays where it is. */
    private void turnToPlace() {
        WorldFilter filter = filters.filter();
        shownPlace = filter;
        GlobeView view = globe.globe();
        Optional<MarketRegion> region = Arrays.stream(MarketRegion.values()).filter(candidate -> candidate.label().equals(filter.place())).findFirst();
        if (filter.place().isEmpty() || region.isPresent()) {
            view.select(null);
            view.pin(List.of());
            view.mark(filter.codes());
            region.ifPresent(view::flyToRegion);
        } else {
            WorldCountries.Place place = impact.cases().countries().place(filter.place());
            view.present(place.known() && place.codes().equals(filter.codes()) ? place : new WorldCountries.Place(filter.place(), filter.codes(), true), false);
        }
    }

    /** The globe shows the industry that is chosen. */
    private void mapIndustry() {
        IndustryChoice industry = filters.filter().choice();
        if (industries == null || Objects.equals(industry, industries.choice().orElse(null))) return;
        industries.choose(industry);
        // Whoever chooses an industry wants to see where it is at home; without one the map stays as it is.
        if (industry != null && globe.mode() != GlobePane.Mode.INDUSTRIES) globe.choose(GlobePane.Mode.INDUSTRIES);
        else globe.show(industries);
    }

    /** "Weltlage zur Aktie", from wherever in the program. */
    private void ask(WorldDesk.Question question) {
        about(question);
        layout.openDetail(false);
        // The answer is the list of what reaches the share; the globe has the window to itself again next time.
        layout.showAlone(false);
        arranged(layout.arrangement());
        globe.showEvents(this::events);
        resubject();
    }

    private void about(WorldDesk.Question question) {
        Company company = question.company();
        turned = false;
        filters.reset();
        filters.about(WorldSubject.Kind.SHARE, company);
        linked.showAll(company);
        mapIndustry();
        // The answer is events; the industries were what the user looked at before.
        if (globe.mode() == GlobePane.Mode.INDUSTRIES) globe.choose(GlobePane.Mode.CASES);
        // The country looked at before has nothing to do with the share.
        globe.globe().select(null);
        globe.globe().mark(Set.of());
        globe.globe().pin(List.of());
        shownPlace = WorldFilter.ALL;
        String begin = question.event() == null ? CaseRow.Share.KEY : question.event();
        wish = begin;
        desk.memory().change(state -> state.withFilter(Set.of(), WorldSubject.Kind.SHARE, company.isin()).withEvent(begin));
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

    /** A click on a country, on the globe or in a list of countries: its events. Null for the sea, which stands for the whole world. */
    void country(String code) {
        WorldCountries countries = impact.cases().countries();
        filters.place(code == null ? null : new WorldCountries.Place(countries.country(code).isPresent() ? countries.name(code) : globe.globe().name(code), Set.of(code), true));
        // What somebody showed in between makes room, also when the user clicks what was chosen before.
        globe.globe().mark(Set.of());
        globe.globe().pin(List.of());
        // On the map of the industries the card of the country is the answer, not the list of events.
        filtered(code != null && view.byCountry().containsKey(code) && globe.mode() != GlobePane.Mode.INDUSTRIES);
    }

    // ── What somebody shows the user ────────────────────────────

    /** Shows on the globe what an advisor wants to explain, the way the user would bring it about. */
    void show(GlobeWish wish) {
        turned = true;
        if (wish.share() != null) {
            ask(new WorldDesk.Question(wish.share(), wish.event()));
        } else if (wish.about()) {
            filters.about(WorldSubject.Kind.ALL, null);
            filtered(false);
        }
        if (!globeItem.isSelected()) globeItem.setSelected(true);
        if (layout.arrangement().narrow()) {
            layout.openDetail(false);
            if (layout.arrangement() == WorldLayout.Arrangement.ONE_AT_A_TIME) list(false);
        }
        if (wish.event() != null && wish.share() == null) choose(wish.event());
        if (wish.trade()) industry(wish.industry());
        if (wish.map() != null) globe.choose(wish.map());
        // Otherwise the globe turns to the countries of the share as soon as they are known.
        if (wish.place() != null) turned = true;
        GlobeView view = globe.globe();
        if (wish.place() != null && wish.click() && view.clickable(wish.place())) {
            filters.place(wish.place());
            filtered(false);
            // Asked for again, it is turned to again: the user may have turned the globe away in between.
            turnToPlace();
        } else if (wish.place() != null) {
            view.present(wish.place(), wish.zoom() == GlobeWish.Zoom.NEAR);
        }
        switch (wish.zoom()) {
            case NEAR -> near(view);
            case WHOLE -> view.retreat();
            case IN -> view.zoom(true);
            case OUT -> view.zoom(false);
            case null -> {
            }
        }
    }

    /** As near as what is marked allows; without a mark one step nearer. */
    private static void near(GlobeView view) {
        if (!view.pins().isEmpty()) view.approach(view.pins().get(0).at());
        else if (!view.selectedKey().isEmpty()) view.approach(Set.of(view.selectedKey()));
        else if (!view.marked().isEmpty()) view.approach(view.marked());
        else view.zoom(true);
    }

    /** Chooses an event as a click on its line does; filters that hide it are taken off. */
    private void choose(String id) {
        if (rows().stream().noneMatch(row -> row.key().equals(id))) {
            filters.reset();
            linked.everything();
            filtered(false);
        }
        list.select(id);
        if (list.selected() == null) throw new IllegalArgumentException("Dieser Vorgang steht gerade nicht im Fenster Weltlage.");
        list.reveal();
        chosen(list.selected());
        // Where the page would cover the globe, the globe is what was asked for.
        if (!layout.arrangement().narrow()) opened(list.selected());
    }

    /** What the globe shows, in words. */
    String told() {
        long running = view.entries().stream().filter(filters.filter()::takes)
                .filter(entry -> entry.worldCase().state(view.moment()) != WorldCase.State.QUIET).count();
        return GlobeWords.of(globe, filters.filter(), running, industries, impact.cases().countries());
    }

    /** Whether everything is there that is needed to show this. */
    boolean ready(GlobeWish wish) {
        return (readOnce || !view.entries().isEmpty()) && (!wish.industries() || industries != null) && (wish.map() == null || !globe.coming(wish.map()));
    }

    /** The globe has arrived, and wears what it was told to show. */
    boolean settled() {
        return !seeking && !globe.globe().flying() && globe.globe().mapCurrent();
    }

    /** Another industry, from the card of a country or an advisor; null for all of them. */
    void industry(IndustryChoice choice) {
        filters.industry(choice);
        filtered(false);
    }

    /** A company on the card of a country: its chart. */
    private void company(String line) {
        Firm firm = industries.firm(line).orElse(null);
        if (firm == null) return;
        if (!firm.isin().isEmpty()) {
            shares.chart(impact.companies().find(firm.isin()).orElseGet(() -> impact.companies().outside(firm.isin(), firm.name(), firm.industry())));
            return;
        }
        industries.remark(firm, "wird gesucht …");
        globe.show(industries);
        desk.find(firm, found -> {
            if (closed) return;
            industries.remark(firm, found.isPresent() ? "" : "bei comdirect nicht gefunden");
            globe.show(industries);
            found.ifPresent(shares::chart);
        });
    }

    /** Another line of the list, by mouse, keyboard or an advisor: its page and its countries. */
    private void chosen(CaseRow row) {
        chosen = row.key();
        wish = chosen;
        desk.memory().change(state -> state.withEvent(chosen));
        fly(row);
        showDetail();
    }

    /** Opens an event from elsewhere in the window: its page and its countries. */
    private void open(String key) {
        if (key.equals(MORE)) {
            turn();
            return;
        }
        if (key.startsWith(GlobePane.DATE)) {
            String date = key.substring(GlobePane.DATE.length());
            calendar(() -> date);
            return;
        }
        if (key.startsWith(IndustryMap.MORE)) {
            industries.more(key);
            globe.show(industries);
            return;
        }
        if (key.startsWith(IndustryMap.INDUSTRY)) {
            industry(IndustryGroups.bundled().find(key.substring(IndustryMap.INDUSTRY.length())).map(IndustryChoice::of).orElse(null));
            return;
        }
        if (key.startsWith(IndustryMap.FIRM)) {
            company(key);
            return;
        }
        list.select(key);
        list.reveal();
        CaseRow row = list.selected();
        if (row == null) return;
        chosen(row);
        opened(row);
    }

    /** Opens the event calendar at a date. @param key names it; asked on the worker, since the calendar may have to take the date over first */
    private void calendar(Supplier<String> key) {
        EventViews calendar = services == null ? null : services.find(EventViews.class).orElse(null);
        if (calendar == null) return;
        worker.execute(() -> {
            String found = key.get();
            Platform.runLater(() -> calendar.open(workspace, found));
        });
    }

    /** A headline that ran by was clicked: the event it belongs to with its reports, and the globe turned there. */
    private void headline(String key) {
        CaseReport report = reports.get(key);
        String event = key.substring(0, key.indexOf('|'));
        open(event);
        if (report == null || list.selected() == null || !list.selected().key().equals(event)) return;
        if (event.equals(CaseRow.Loose.KEY)) {
            if (!report.countries().isEmpty()) globe.globe().flyToCountry(first(report));
            looseView.reports().reveal(report.id());
        } else {
            caseView.showReport(report.id());
        }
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
        arranged(layout.arrangement());
        desk.memory().change(state -> state.withLook(look -> look.withList(wanted)));
    }

    /** The other of the two: the events beside the globe, or the globe alone. */
    private void turn() {
        layout.openDetail(false);
        if (layout.arrangement() == WorldLayout.Arrangement.ONE_AT_A_TIME) {
            list(!layout.listWanted());
            return;
        }
        boolean alone = !layout.alone();
        layout.showAlone(alone);
        arranged(layout.arrangement());
        globe.showEvents(this::events);
        desk.memory().change(state -> state.withLook(look -> look.withAlone(alone)));
    }

    /** With the globe alone the card of a country names its events, which otherwise stand in the list beside it. */
    private List<CountryCard.Row> events(String code) {
        if (!layout.alone()) return List.of();
        List<WorldView.Entry> running = view.entries().stream().filter(passing()).filter(entry -> entry.places().contains(code)
                && entry.worldCase().state(view.moment()) != WorldCase.State.QUIET).toList();
        List<CountryCard.Row> rows = new ArrayList<>();
        int named = globe.mode() == GlobePane.Mode.CASES ? CARD_EVENTS : CARD_EVENTS_ASIDE;
        for (WorldView.Entry entry : running.subList(0, Math.min(named, running.size()))) {
            WorldCase worldCase = entry.worldCase();
            String own = entry.own().isEmpty() ? "" : " · trifft " + CaseText.own(entry.own().size());
            rows.add(new CountryCard.Row(worldCase.title(), CaseText.state(worldCase, view.moment(), zone) + own, worldCase.id()));
        }
        if (running.size() > named) rows.add(new CountryCard.Row(running.size() - named == 1 ? "und ein weiterer" : "und " + (running.size() - named) + " weitere", "", MORE));
        return rows;
    }

    /** What passes the filters anywhere in the world. */
    private Predicate<WorldView.Entry> passing() {
        WorldFilter filter = filters.filter().anywhere();
        WorldSubject about = subject;
        return entry -> filter.takes(entry) && about.takes(entry);
    }

    /** The headlines for the top: of each event the newest one, the most reported event first, then what belongs to no event. */
    private void headlines() {
        WorldFilter filter = filters.filter();
        Map<String, CaseReport> next = new LinkedHashMap<>();
        Set<String> named = new HashSet<>();
        for (WorldView.Entry entry : view.entries()) {
            WorldCase worldCase = entry.worldCase();
            if (worldCase.state(view.moment()) == WorldCase.State.QUIET || !filter.takes(entry) || !subject.takes(entry)) continue;
            // For a chosen country what is said about that very country.
            CaseReport report = worldCase.reports().stream().filter(candidate -> filter.codes().isEmpty()
                    || candidate.countries().stream().anyMatch(filter.codes()::contains)).findFirst().orElse(worldCase.reports().get(0));
            if (named.add(report.id())) next.put(worldCase.id() + "|" + report.id(), report);
        }
        if (subject.kind() == WorldSubject.Kind.ALL) {
            view.board().others().stream().filter(filter::takes).filter(report -> named.add(report.id())).limit(LOOSE_HEADLINES)
                    .forEach(report -> next.put(CaseRow.Loose.KEY + "|" + report.id(), report));
        }
        reports = next;
        List<NewsTicker.Item> items = new ArrayList<>();
        next.forEach((key, report) -> items.add(item(key, report)));
        String about = filter + "|" + subject.kind() + "|" + (subject.company() == null ? "" : subject.company().isin()) + "|" + past();
        ticker.show(about, items, !readOnce && view.entries().isEmpty() ? "Meldungen werden gelesen" : "Keine Meldungen zu dieser Auswahl");
    }

    private NewsTicker.Item item(String key, CaseReport report) {
        String headline = german.shown(report.headline());
        String day = report.time() == null ? "" : report.time().atZone(zone).toLocalDate().equals(view.moment().atZone(zone).toLocalDate())
                ? CaseText.time(report.time(), zone) : CaseText.day(report.time(), zone);
        String tip = headline + (headline.equals(report.headline()) ? "" : "\nIm Original: " + report.headline())
                + "\n" + (report.origin().isEmpty() ? "" : report.origin() + ", ") + (report.time() == null ? "ohne Datum" : CaseText.ago(report.time(), view.moment(), zone));
        return new NewsTicker.Item(key, day, place(report), headline, tip);
    }

    /** Where it happens, in front of a headline: the country asked for, else one or two countries; more say nothing. */
    private String place(CaseReport report) {
        var countries = impact.cases().countries();
        if (report.countries().stream().anyMatch(filters.filter().codes()::contains)) return countries.brief(first(report));
        return report.countries().size() > 2 ? "" : report.countries().stream().map(countries::brief).sorted().collect(Collectors.joining(", "));
    }

    /** The country a report is told under: of several the one the filter asks for, else the first by name. */
    private String first(CaseReport report) {
        Set<String> wanted = filters.filter().codes();
        return report.countries().stream().filter(wanted::contains).sorted().findFirst().or(() -> report.countries().stream().sorted().findFirst()).orElse("");
    }

    /** Turns the globe to where it happens: the partner country says more than the one that is in half of all events. */
    private void fly(CaseRow row) {
        String code = switch (row) {
            case CaseRow.Event event -> {
                WorldCase worldCase = event.entry().worldCase();
                yield !worldCase.partner().isEmpty() ? worldCase.partner() : worldCase.actors().isEmpty() ? "" : worldCase.actors().get(0);
            }
            case CaseRow.Share share -> {
                globe.globe().survey(globe.globe().arcs().shown().countries());
                yield "";
            }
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

        @Override public void date(CaseDates.Ahead date) {
            if (date.dayKnown()) calendar(() -> impact.dates().key(date));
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
        business();
        if (!turned && list.selected() != null) {
            // Whoever has narrowed the events to a place looks at that place; a share is shown with all it has to do with.
            if (filters.filter().place().isEmpty()) {
                if (subject.single()) globe.globe().survey(globe.globe().arcs().shown().countries());
                else fly(list.selected());
            }
            turned = true;
        }
        showDetail();
        state();
        headlines();
    }

    /** Draws on the globe where the share the list is about sells and buys; for another one than before the globe turns. */
    private void business() {
        GlobeArcs.Company company = subject.single() ? GlobeArcs.Company.of(subject.company(), subject.exposures(), impact.cases().countries()) : GlobeArcs.Company.NONE;
        boolean another = !company.home().equals(globe.globe().arcs().shown().home()) || !company.name().equals(globe.globe().arcs().shown().name());
        Map<String, String> parts = new HashMap<>();
        for (ShareView.Place place : ShareView.places(subject.exposures(), reaching(), impact.cases().countries())) {
            parts.merge(place.code(), place.what(), (one, more) -> one + ", " + more);
        }
        String name = subject.single() ? subject.company().name() : "";
        globe.show(company, code -> parts.containsKey(code) ? name + ": " + parts.get(code) : "");
        if (another && subject.single()) turned = false;
    }

    private List<CaseRow> rows() {
        WorldFilter filter = filters.filter();
        List<CaseRow> rows = new ArrayList<>();
        if (subject.single()) {
            // For one share the surest comes first, not the most reported.
            List<CaseRow> events = new ArrayList<>();
            subject.steps().forEach((id, step) -> view.find(id).filter(filter::takes)
                    .ifPresent(entry -> events.add(new CaseRow.Event(entry, step, view.moment(), zone))));
            rows.add(new CaseRow.Share(subject.company(), (int) subject.exposures().stream().map(Exposure::country).distinct().count(), events.size()));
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
        boolean onlyPlace = filter.themes().isEmpty() && filter.industry() == null && filter.text().isEmpty() && !filter.place().isEmpty();
        String text = subject.kind() == WorldSubject.Kind.OWN && filter.everything() ? "Gerade trifft kein Vorgang deine Werte."
                : subject.kind() == WorldSubject.Kind.ALL && onlyPlace ? "Gerade läuft hier nichts: " + filter.place() + "." : "Kein Vorgang passt zu den Filtern.";
        empty.show(Icons.FILTER, text).action("Alle Vorgänge zeigen", () -> {
            filters.reset();
            linked.everything();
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
        globe.show(CaseMarks.of(view.byCountry(passing()), row, subject));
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
        caseView.show(new CaseView.State(shown, moments, since, reactions.get(since.time()), loadingPrices, view.ownShares(), event.step(), event.entry().dates(), view.moment()));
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
        boolean one = arrangement == WorldLayout.Arrangement.ONE_AT_A_TIME;
        boolean events = one ? layout.listWanted() : !layout.alone();
        String back = events ? "Zurück zu den Vorgängen" : "Zurück zur Weltkugel";
        caseView.showBack(layout.closable(), back);
        shareView.showBack(layout.closable(), back);
        looseView.showBack(layout.closable(), back);
        filters.showTurn(globeItem.isSelected(), events, !one);
    }

    /** Date, open exchanges and what the window knows, for whoever rests the mouse on the window's name. */
    @Override public Node titleCard() {
        state();
        return status;
    }

    /** The choice of the map mode, for the middle of the window's title bar. */
    @Override public Node headerCentre() {
        return globe.modes();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(globeItem);
        items.add(tickerItem);
        items.add(new SeparatorMenuItem());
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
        return globe.globe().presentation(impact.cases().countries());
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
        secondLook.stop();
        ownChanged.stop();
        pricesChanged.stop();
        subscriptions.forEach(Subscription::close);
        ticker.close();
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

    NewsTicker ticker() {
        return ticker;
    }

    WorldStatus status() {
        return status;
    }
}
