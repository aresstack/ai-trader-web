package demo.ui.fx.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.world.LeadIndex;
import com.aresstack.aitrader.domain.world.MarketCentre;
import demo.ui.fx.DemoMode;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The globe as a workspace panel; it shows the world, not one instrument. Below the globe sits the one clock of
 * the stage: the map mode chooses what the countries are coloured by, the timeline which moment is shown. Day and
 * night, the trading places, the indexes, the news and the releases all follow that moment.
 */
public final class WorldPanel implements WorkspacePanel {
    /** How far back the news on the globe reaches from the moment shown. */
    static final int NEWS_DAYS = 3;
    /** How far ahead of the moment shown releases are counted. */
    static final int EVENT_DAYS = 7;
    /** How far the timeline reaches back and ahead, in days. */
    static final int DAYS_BACK = 30;
    static final int DAYS_AHEAD = 14;
    /** Trading days asked of the price source: the days back, with room for holidays. */
    private static final int SESSIONS = 30;
    private static final ZoneId MARKET_DAY = ZoneId.of("Europe/Berlin");

    /** What the countries are coloured by. */
    enum MapMode {
        MARKETS("Kurse", "Leitindex je Land, Veränderung zum Vortag", Icons.LINE_CHART),
        NEWS("Meldungen", "Wie viel über ein Land gemeldet wird", Icons.ALERT),
        EVENTS("Termine", "Wirtschaftsdaten der nächsten Tage", Icons.CALENDAR);

        private final String label;
        private final String hint;
        private final String icon;

        MapMode(String label, String hint, String icon) {
            this.label = label;
            this.hint = hint;
            this.icon = icon;
        }
    }

    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.WORLD.label());
    private final BorderPane root = new BorderPane();
    private final GlobeView globe;
    private final Executor worker;
    private final Function<Instant, List<NewsHeadline>> brokerNews;
    private final Supplier<CombinedNews> moreNews;
    private final Supplier<Optional<EventCalendar>> calendars;
    private final Clock clock;
    private final HeadlinePlaces places = HeadlinePlaces.bundled();
    private final List<LeadIndex> indexes = LeadIndexes.bundled();
    private final WorldMarketSource marketSource;
    private final AtomicBoolean loadingNews = new AtomicBoolean();
    private final AtomicBoolean loadingMarkets = new AtomicBoolean();
    private final Timeline newsTimer;
    private final Timeline marketTimer;
    private final PauseTransition settle = new PauseTransition(Duration.millis(160));
    /** One square button per map mode, for the middle of the window's title bar; exactly one is down. */
    private final HBox modes = new HBox(2);
    private final Map<MapMode, ToggleButton> modeButtons = new EnumMap<>(MapMode.class);
    private final Map<MapMode, RadioMenuItem> modeItems = new EnumMap<>(MapMode.class);
    private MapMode mode = MapMode.MARKETS;
    private final Slider timeline = new Slider(-DAYS_BACK, DAYS_AHEAD, 0);
    private final Button nowButton = new Button("Jetzt");
    private final ObservableSet<MapMode> available = FXCollections.observableSet(EnumSet.noneOf(MapMode.class));
    /** The moment the timeline was set to; null while the stage follows the running clock. */
    private Instant fixed;
    /** When the calendar's sources were last asked for a day's releases, so moving the timeline does not hammer them. */
    private final Map<LocalDate, Instant> eventsAsked = new ConcurrentHashMap<>();
    private final AtomicBoolean loadingEvents = new AtomicBoolean();

    /** While the indexes are read one after the other, the globe is brought up to date at most this often. */
    private static final long STEP_PAUSE_NANOS = 1_500_000_000L;
    private volatile long stepShown;
    private final List<MarketCentre> centres = MarketCentres.major();
    private volatile boolean closed;
    private volatile List<NewsHeadline> headlines = List.of();
    private volatile String newsProblem = "";
    private volatile WorldMarkets markets = WorldMarkets.none();
    private volatile boolean marketsRead;
    /** False until the headlines have been read for the first time, whatever came of it. */
    private volatile boolean newsRead;
    private boolean modeChosen;
    private int generation;

    public WorldPanel(DesktopContext context) {
        this(context.worker(), DemoMode.active() ? DemoMode.clock() : Clock.systemUTC(),
                DemoMode.active() ? new com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets(DemoMode.clock())
                        : new HistoryWorldMarkets(() -> context.research().find(DailyHistory.class)),
                since -> context.news() == null ? List.of() : context.news().load(since),
                () -> MarketIntel.get().news(), () -> context.research().find(EventCalendar.class));
    }

    /**
     * @param brokerNews the broker's headlines since a moment; may throw while there is no connection
     * @param moreNews   the additional news sources, null inside while none are installed
     */
    WorldPanel(Executor worker, Clock clock, WorldMarketSource marketSource, Function<Instant, List<NewsHeadline>> brokerNews,
               Supplier<CombinedNews> moreNews, Supplier<Optional<EventCalendar>> calendars) {
        this.worker = worker;
        this.clock = clock;
        this.marketSource = marketSource;
        this.brokerNews = brokerNews;
        this.moreNews = moreNews;
        this.calendars = calendars;
        globe = new GlobeView(centres, this::shown, worker);
        root.setCenter(globe);
        root.setBottom(buildBar());
        root.getStylesheets().add(WorldPanel.class.getResource("/demo/ui/fx/world.css").toExternalForm());
        settle.setOnFinished(event -> show());
        // The additional sources are read again every ten minutes at the earliest; asking more often changes nothing.
        newsTimer = new Timeline(new KeyFrame(Duration.minutes(10), event -> loadNews()));
        newsTimer.setCycleCount(Animation.INDEFINITE);
        newsTimer.play();
        // The price history answers from what it kept for twenty minutes; five keeps the globe close behind it.
        marketTimer = new Timeline(new KeyFrame(Duration.minutes(5), event -> loadMarkets()));
        marketTimer.setCycleCount(Animation.INDEFINITE);
        marketTimer.play();
        showMoment();
        show();
        loadNews();
        loadMarkets();
    }

    // ── The bar below the globe ─────────────────────────────────

    private Node buildBar() {
        ToggleGroup group = AdvisorMay.name(new ToggleGroup(), "Karte zeigt");
        ToggleGroup menuGroup = new ToggleGroup();
        for (MapMode value : MapMode.values()) {
            ToggleButton button = new ToggleButton();
            button.setGraphic(Icons.of(value.icon, 13));
            button.getStyleClass().setAll("world-mode");
            button.setAccessibleText(value.label);
            button.setTooltip(new Tooltip(value.label + ": " + value.hint));
            button.setToggleGroup(group);
            button.setSelected(value == mode);
            // A mode without data cannot be chosen: it would show a plain map and look like a fault.
            button.disableProperty().bind(Bindings.createBooleanBinding(() -> !available.contains(value), available));
            // A click on the mode that is shown leaves it shown; one of them is always down.
            button.setOnAction(event -> {
                if (value == mode) button.setSelected(true);
                else choose(value);
            });
            modeButtons.put(value, button);
            modes.getChildren().add(button);
            // The same choice in the window's menu, for a window too narrow to show the buttons well.
            RadioMenuItem item = new RadioMenuItem("Karte: " + value.label);
            item.setToggleGroup(menuGroup);
            item.setSelected(value == mode);
            item.disableProperty().bind(button.disableProperty());
            item.setOnAction(event -> {
                if (value == mode) item.setSelected(true);
                else choose(value);
            });
            modeItems.put(value, item);
        }
        modes.setAlignment(Pos.CENTER);
        modes.getStyleClass().add("world-modes");

        timeline.setFocusTraversable(false);
        timeline.setMajorTickUnit(7);
        timeline.setMinorTickCount(6);
        timeline.setShowTickMarks(true);
        timeline.setShowTickLabels(true);
        timeline.setBlockIncrement(1);
        timeline.setLabelFormatter(new StringConverter<>() {
            private final DateTimeFormatter day = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

            @Override public String toString(Double days) {
                return Math.abs(days) < 0.5 ? "jetzt" : day.format(LocalDate.now(clock.withZone(ZoneId.systemDefault())).plusDays(Math.round(days)));
            }

            @Override public Double fromString(String text) {
                return 0.0;
            }
        });
        timeline.setTooltip(new Tooltip("Zeitpunkt, den die Weltlage zeigt: " + DAYS_BACK + " Tage zurück bis " + DAYS_AHEAD + " Tage voraus"));
        timeline.setAccessibleText("Zeitpunkt in Tagen ab heute");
        timeline.valueProperty().addListener((observable, before, after) -> {
            // Away from now the stage holds one moment; it does not creep on with the clock.
            fixed = live() ? null : clock.instant().plusSeconds(Math.round(timeline.getValue() * 86_400));
            // Day and night and the trading places follow at once; colours and lists once the hand rests.
            showMoment();
            nowButton.setDisable(live());
            globe.refresh();
            settle.playFromStart();
        });
        HBox.setHgrow(timeline, Priority.ALWAYS);
        timeline.setMaxWidth(Double.MAX_VALUE);

        Button back = step("◀", "Einen Tag zurück", -1);
        Button ahead = step("▶", "Einen Tag voraus", 1);
        nowButton.setFocusTraversable(false);
        nowButton.setDisable(true);
        nowButton.setTooltip(new Tooltip("Zurück zur laufenden Uhr"));
        AdvisorMay.press(nowButton).setOnAction(event -> timeline.setValue(0));

        HBox bar = new HBox(8, back, timeline, ahead, nowButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("world-bar");
        return bar;
    }

    private Button step(String text, String hint, int days) {
        Button button = new Button(text);
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(hint));
        AdvisorMay.press(button).setOnAction(event -> timeline.setValue(Math.max(-DAYS_BACK, Math.min(DAYS_AHEAD, Math.round(timeline.getValue()) + days))));
        return button;
    }

    // ── The moment shown ────────────────────────────────────────

    /** True while the stage follows the running clock. */
    private boolean live() {
        return Math.abs(timeline.getValue()) < 1.0 / 48;
    }

    /**
     * Ask the calendar's sources for the releases of the days shown, on a thread of its own and at most every
     * fifteen minutes per day: without this the globe would only know what the calendar window happened to load.
     */
    private void loadEvents(LocalDate day) {
        Optional<EventCalendar> calendar = calendars.get();
        if (closed || calendar.isEmpty() || !calendar.get().hasSources()) return;
        Instant now = clock.instant();
        Instant asked = eventsAsked.get(day);
        if (asked != null && java.time.Duration.between(asked, now).toMinutes() < 15) return;
        if (!loadingEvents.compareAndSet(false, true)) return;
        eventsAsked.put(day, now);
        Thread thread = new Thread(() -> {
            try {
                calendar.get().refresh(EventQuery.between(day, day.plusDays(EVENT_DAYS)).ofKinds(Set.of(EventKind.ECONOMIC_RELEASE)));
            } catch (RuntimeException unreachable) {
                // The globe shows what the calendar holds; the calendar window reports failing sources.
            } finally {
                loadingEvents.set(false);
                Platform.runLater(this::show);
            }
        }, "world-events");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Away from now the moment shown stands on the globe itself, so it cannot be overlooked that this is not
     * the live view; at now there is nothing to say.
     */
    private void showMoment() {
        globe.showMoment(live() ? "" : WorldText.shown(shown(), clock.instant(), ZoneId.systemDefault(), false));
    }

    /** The moment the whole stage shows. */
    private Instant shown() {
        return fixed == null ? clock.instant() : fixed;
    }

    // ── Loading ─────────────────────────────────────────────────

    /**
     * Reads the headlines of the broker and of the additional sources. The additional sources need no broker
     * connection; without one the broker's part is simply missing.
     */
    private void loadNews() {
        CombinedNews combined = moreNews.get();
        if (closed || !loadingNews.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                Instant since = clock.instant().minus(java.time.Duration.ofDays(DAYS_BACK + NEWS_DAYS));
                List<NewsHeadline> broker = List.of();
                String problem = "";
                try {
                    broker = brokerNews.apply(since);
                } catch (RuntimeException unreachable) {
                    problem = "Broker-Nachrichten nicht erreichbar";
                }
                List<NewsHeadline> all = new ArrayList<>();
                if (combined == null) {
                    all.addAll(broker);
                } else {
                    CombinedNews.Result result = combined.combine(broker,
                            problem.isEmpty() ? NewsSourceState.ok(clock.instant()) : NewsSourceState.off(""), null);
                    all.addAll(result.headlines());
                    long failing = result.sources().stream()
                            .filter(source -> source.state().status() == NewsSourceState.Status.FAILED).count();
                    if (failing > 0) {
                        problem = (problem.isEmpty() ? "" : problem + ", ") + failing
                                + (failing == 1 ? " Zusatzquelle" : " Zusatzquellen") + " nicht erreichbar";
                    }
                }
                headlines = List.copyOf(all);
                newsProblem = problem;
                Platform.runLater(this::show);
            } catch (RuntimeException unreadable) {
                // The globe keeps what it showed; the news window reports failing sources.
            } finally {
                loadingNews.set(false);
                if (!newsRead) {
                    newsRead = true;
                    Platform.runLater(this::show);
                }
            }
        });
    }

    /** Reads the indexes' closes on a thread of its own: the first read asks the broker for every index. */
    private void loadMarkets() {
        if (closed || !loadingMarkets.compareAndSet(false, true)) return;
        Thread thread = new Thread(() -> {
            try {
                WorldMarkets read = WorldMarkets.read(indexes, marketSource, SESSIONS, step -> {
                    // A later read must not blank what an earlier one filled: steps only add.
                    if (step.byCountry().size() > markets.byCountry().size()) {
                        markets = step;
                        // The indexes arrive one by one. Showing each would paint the map and rebuild the
                        // overlays some thirty times within seconds; the globe fills in at a calm pace instead.
                        long now = System.nanoTime();
                        if (now - stepShown >= STEP_PAUSE_NANOS) {
                            stepShown = now;
                            Platform.runLater(this::show);
                        }
                    }
                });
                if (!read.byCountry().isEmpty() || markets.byCountry().isEmpty()) markets = read;
            } finally {
                marketsRead = true;
                loadingMarkets.set(false);
                Platform.runLater(this::show);
            }
        }, "world-markets");
        thread.setDaemon(true);
        thread.start();
    }

    // ── Showing ─────────────────────────────────────────────────

    /** For tests: the moment as days from now, as the timeline holds it. */
    void showDay(double days) {
        timeline.setValue(days);
    }

    void choose(MapMode value) {
        setMode(value);
        modeChosen = true;
        show();
    }

    private void setMode(MapMode value) {
        mode = value;
        modeButtons.get(value).setSelected(true);
        modeItems.get(value).setSelected(true);
    }

    /** Lay everything known about the moment shown over the globe. */
    private void show() {
        if (closed) return;
        int current = ++generation;
        boolean live = live();
        Instant moment = shown();
        Instant now = clock.instant();
        boolean future = moment.isAfter(now.plusSeconds(3600));
        LocalDate day = moment.atZone(MARKET_DAY).toLocalDate();
        List<NewsHeadline> all = headlines;
        WorldMarkets prices = markets;
        boolean loading = loadingMarkets.get() || !marketsRead;
        String problem = newsProblem;
        Optional<EventCalendar> calendar = calendars.get();
        loadEvents(day);
        worker.execute(() -> {
            WorldNews news = future ? WorldNews.none()
                    : WorldNews.of(all, places, moment.minus(java.time.Duration.ofDays(NEWS_DAYS)), live ? null : moment);
            WorldEvents events = WorldEvents.none();
            try {
                List<CalendarEntry> entries = calendar.map(value -> value.entries(EventQuery.between(day, day.plusDays(EVENT_DAYS))))
                        .orElse(List.of());
                events = WorldEvents.of(entries, places, day, day.plusDays(EVENT_DAYS));
            } catch (RuntimeException unreadable) {
                // Without releases the two other modes still show what they have.
            }
            WorldEvents releases = events;
            Platform.runLater(() -> {
                if (closed || current != generation) return;
                apply(news, releases, prices, day, future, loading, problem, calendar.isPresent());
            });
        });
    }

    private void apply(WorldNews news, WorldEvents events, WorldMarkets prices, LocalDate day, boolean future,
                       boolean loading, String problem, boolean calendarKnown) {
        boolean anyMove = !future && !prices.moves(day).isEmpty();
        Set<MapMode> now = EnumSet.noneOf(MapMode.class);
        if (anyMove) now.add(MapMode.MARKETS);
        if (news.placed() > 0) now.add(MapMode.NEWS);
        if (!events.byCountry().isEmpty()) now.add(MapMode.EVENTS);
        available.retainAll(now);
        available.addAll(now);
        // Until the user chooses, the stage shows the first kind of data that is there.
        if (!modeChosen && !loading && !available.contains(mode) && !available.isEmpty()) {
            setMode(available.iterator().next());
        }
        MapMode mode = this.mode;
        globe.showStatus(WorldText.markets(prices, day, indexes.size(), loading, future) + "\n"
                + (future ? "Meldungen · für die Zukunft gibt es keine" : WorldText.news(news, NEWS_DAYS, problem)) + "\n"
                + WorldText.events(events, EVENT_DAYS, calendarKnown));
        globe.showFacts(code -> facts(code, prices, events, day, future));
        globe.showNoNews(!newsRead ? "Meldungen werden geladen …"
                : problem.isEmpty() ? "" : "Keine Meldungen zu diesem Land (" + problem + ").");
        globe.showNews(news);
        int mostNews = news.most();
        int mostEvents = events.most();
        WorldTexture.Palette palette = WorldTexture.Palette.dark();
        globe.showColours(switch (mode) {
            case MARKETS -> code -> future ? null : prices.move(code, day).map(move -> WorldTexture.moved(move.percent())).orElse(null);
            case NEWS -> code -> WorldTexture.heated(palette, WorldText.heat(news.count(code), mostNews));
            case EVENTS -> code -> WorldTexture.heated(palette, WorldText.heat(events.count(code), mostEvents));
        });
        legend(mode, mostNews, mostEvents);
        globe.refresh();
    }

    /** The scale at the bottom right of the globe; its tooltip says what the colours mean in this mode. */
    private void legend(MapMode mode, int mostNews, int mostEvents) {
        switch (mode) {
            case MARKETS -> globe.showLegend("moves", String.format(Locale.GERMANY,
                    "Kurse: Veränderung des Leitindex eines Landes gegenüber dem Schluss des Handelstags davor. "
                            + "Volles Rot ab −%1$.0f %%, volles Grün ab +%1$.0f %%, dazwischen entsprechend blasser, "
                            + "grau bei weniger als 0,05 %%. Länder ohne Leitindex oder ohne Kurs bleiben ungefärbt.",
                    WorldTexture.FULL_MOVE));
            case NEWS -> globe.showLegend("heat", "Meldungen: wie viele Meldungen der letzten " + NEWS_DAYS
                    + " Tage ein Land nennen. Voll gefärbt ist das Land mit den meisten"
                    + (mostNews > 0 ? " (derzeit " + mostNews + ")" : "") + ", die übrigen im Verhältnis dazu; "
                    + "ein Land ohne Meldung bleibt ungefärbt.");
            case EVENTS -> globe.showLegend("heat", "Termine: wie viele Wirtschaftstermine ein Land in den nächsten "
                    + EVENT_DAYS + " Tagen hat. Voll gefärbt ist das Land mit den meisten"
                    + (mostEvents > 0 ? " (derzeit " + mostEvents + ")" : "") + ", die übrigen im Verhältnis dazu; "
                    + "ein Land ohne Termin bleibt ungefärbt.");
        }
    }

    /** The choice of the map mode, for the middle of the window's title bar. */
    @Override public Node headerCentre() {
        return modes;
    }

    /** The same choice in the window's menu. */
    @Override public List<MenuItem> options() {
        return List.copyOf(modeItems.values());
    }

    /** For tests: the map mode shown, and its button in the title bar. */
    MapMode mode() {
        return mode;
    }

    ToggleButton modeButton(MapMode value) {
        return modeButtons.get(value);
    }

    /** What the card of a country says about its index and its coming releases. */
    private List<GlobeView.CardSection> facts(String code, WorldMarkets prices, WorldEvents events, LocalDate day, boolean future) {
        List<GlobeView.CardSection> sections = new ArrayList<>();
        Optional<LeadIndex> index = indexes.stream().filter(candidate -> candidate.countryCode().equals(code)).findFirst();
        if (index.isPresent() && !future) {
            GlobeView.CardRow row = prices.move(code, day)
                    .map(move -> new GlobeView.CardRow(WorldText.move(move), WorldText.moveNote(move, dayState(code, move))))
                    .orElseGet(() -> new GlobeView.CardRow(index.get().name(), noPrice(prices)));
            sections.add(new GlobeView.CardSection("Leitindex", List.of(row)));
        }
        List<CalendarEntry> releases = events.of(code);
        if (!releases.isEmpty()) {
            List<GlobeView.CardRow> rows = new ArrayList<>();
            for (CalendarEntry entry : releases.subList(0, Math.min(4, releases.size()))) {
                rows.add(new GlobeView.CardRow(WorldText.release(entry), ""));
            }
            if (releases.size() > 4) rows.add(new GlobeView.CardRow("und " + (releases.size() - 4) + " weitere", ""));
            sections.add(new GlobeView.CardSection(releases.size() == 1 ? "1 Termin" : releases.size() + " Termine", rows));
        }
        return sections;
    }

    /**
     * What stands in place of an index figure: that it is on its way while the indexes are still read, why
     * there is none when reading failed, and only otherwise that there is none.
     */
    private String noPrice(WorldMarkets prices) {
        if (loadingMarkets.get() || !marketsRead) return "Kurs wird geladen …";
        return prices.failure().isEmpty() ? "kein Kurs" : "kein Kurs: " + prices.failure();
    }

    /**
     * Whether the day an index move belongs to is over. The newest day of the history is the running one while
     * the country's exchange trades; its figure is then a state, not a close.
     */
    private WorldText.DayState dayState(String code, WorldMarkets.Move move) {
        Instant moment = shown();
        // Looking back, the history holds the close of the day shown, whatever the hour.
        if (!live()) return WorldText.DayState.CLOSED;
        List<MarketCentre> here = centres.stream().filter(centre -> centre.countryCode().equals(code)).toList();
        if (here.isEmpty()) {
            return move.session().isBefore(moment.atZone(MARKET_DAY).toLocalDate()) ? WorldText.DayState.CLOSED : WorldText.DayState.UNKNOWN;
        }
        for (MarketCentre centre : here) {
            boolean today = move.session().equals(moment.atZone(centre.calendar().zone()).toLocalDate());
            if (today && centre.sessionAt(moment).phase() != MarketCentre.Phase.CLOSED) return WorldText.DayState.RUNNING;
        }
        return WorldText.DayState.CLOSED;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return globe.presentation();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        globe.refresh();
        loadNews();
        loadMarkets();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        closed = true;
        newsTimer.stop();
        marketTimer.stop();
        settle.stop();
        globe.close();
    }
}
