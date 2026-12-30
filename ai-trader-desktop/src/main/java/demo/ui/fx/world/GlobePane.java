package demo.ui.fx.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.domain.world.LeadIndex;
import com.aresstack.aitrader.domain.world.MarketCentre;
import demo.ui.fx.toolwindow.Icons;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.util.Duration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The globe with the one clock of the window below it. The map mode chooses what the countries are coloured by, the
 * timeline which moment is shown; day and night, the trading places, the indexes and the dates all follow that moment.
 * Indexes and dates it reads itself; what the events say about the countries it is told.
 */
final class GlobePane extends BorderPane {
    /** How far ahead of the moment shown dates are counted. */
    static final int EVENT_DAYS = 7;
    /** Trading days asked of the price source: the days back, with room for holidays. */
    private static final int SESSIONS = 30;
    private static final int CARD_DATES = 3;
    private static final ZoneId MARKET_DAY = ZoneId.of("Europe/Berlin");
    /** While the indexes are read one after the other, the globe is brought up to date at most this often. */
    private static final long STEP_PAUSE_NANOS = 1_500_000_000L;

    /** What the countries are coloured by. */
    enum Mode {
        CASES("Vorgänge", "Welche Länder der gewählte Vorgang betrifft und wo sonst etwas läuft", Icons.ALERT),
        MARKETS("Kurse", "Leitindex je Land, Veränderung zum Vortag", Icons.LINE_CHART),
        EVENTS("Termine", "Wirtschaftsdaten, Notenbanken und Politik der nächsten Tage", Icons.CALENDAR);

        private final String label;
        private final String hint;
        private final String icon;

        Mode(String label, String hint, String icon) {
            this.label = label;
            this.hint = hint;
            this.icon = icon;
        }
    }

    /**
     * What the events say about the countries.
     *
     * @param counts   how many running events each country is part of, by ISO code
     * @param strength how strongly each country is coloured, 0 to 1
     * @param about    what the strong colours stand for, for the tooltip of the scale
     */
    record Marks(Map<String, Integer> counts, Map<String, Double> strength, String about) {
        static final Marks NONE = new Marks(Map.of(), Map.of(), "");
    }

    interface Listener {
        /** The user has clicked a country; null for the sea. */
        void country(String code);

        /** Another moment is shown, and the hand rests. */
        void moment();

        void mapped(Mode mode);
    }

    private final WorldSituation situation;
    private final WorldMarketSource marketSource;
    private final List<LeadIndex> indexes = LeadIndexes.bundled();
    private final List<MarketCentre> centres = MarketCentres.major();
    private final Clock clock;
    private final ZoneId zone;
    private final Executor worker;
    private final Listener listener;
    private final TimeBar time;
    private final GlobeView globe;
    private final PauseTransition settle = new PauseTransition(Duration.millis(160));
    private final Timeline marketTimer;
    /** One square button per map mode, for the middle of the window's title bar; exactly one is down. */
    private final HBox modes = new HBox(2);
    private final Map<Mode, ToggleButton> modeButtons = new EnumMap<>(Mode.class);
    private final Map<Mode, RadioMenuItem> modeItems = new EnumMap<>(Mode.class);
    private final ObservableSet<Mode> available = FXCollections.observableSet(EnumSet.of(Mode.CASES));
    private final AtomicBoolean loadingMarkets = new AtomicBoolean();
    private final AtomicBoolean loadingDates = new AtomicBoolean();
    private volatile WorldMarkets markets = WorldMarkets.none();
    private volatile boolean marketsRead;
    private volatile long stepShown;
    private volatile boolean closed;
    /** What the user wants to see; while there is no data for it the events are shown, and it comes back by itself. */
    private Mode wanted;
    private Marks marks = Marks.NONE;
    private WorldSituation.Releases releases = new WorldSituation.Releases(List.of(), true, List.of());
    private WorldEvents dates = WorldEvents.none();
    private LocalDate datesOf;

    /**
     * @param situation    the shared reading of the calendar
     * @param marketSource the indexes' closes; asked for one after the other on a thread of its own
     */
    GlobePane(WorldSituation situation, WorldMarketSource marketSource, ZoneId zone, Executor worker, Mode wanted, Listener listener) {
        this.situation = situation;
        this.marketSource = marketSource;
        this.clock = situation.clock();
        this.zone = zone;
        this.worker = worker;
        this.wanted = wanted;
        this.listener = listener;
        time = new TimeBar(clock, zone, this::moved);
        globe = new GlobeView(centres, time::moment, worker);
        globe.onCountry(listener::country);
        setMinSize(0, 0);
        setCenter(globe);
        setBottom(time);
        buildModes();
        settle.setOnFinished(event -> {
            show();
            listener.moment();
        });
        // The price history answers from what it kept for twenty minutes; five keeps the globe close behind it.
        marketTimer = new Timeline(new KeyFrame(Duration.minutes(5), event -> loadMarkets()));
        marketTimer.setCycleCount(Animation.INDEFINITE);
        marketTimer.play();
        show();
        loadMarkets();
    }

    private void buildModes() {
        ToggleGroup group = new ToggleGroup();
        ToggleGroup menuGroup = new ToggleGroup();
        for (Mode value : Mode.values()) {
            ToggleButton button = new ToggleButton();
            button.setGraphic(Icons.of(value.icon, 13));
            button.getStyleClass().setAll("world-mode");
            button.setAccessibleText(value.label);
            button.setTooltip(new Tooltip(value.label + ": " + value.hint));
            button.setToggleGroup(group);
            // A mode without data cannot be chosen: it would show a plain map and look like a fault.
            button.disableProperty().bind(Bindings.createBooleanBinding(() -> !available.contains(value), available));
            button.setOnAction(event -> choose(value));
            modeButtons.put(value, button);
            modes.getChildren().add(button);
            // The same choice in the window's menu, for a window too narrow to show the buttons well.
            RadioMenuItem item = new RadioMenuItem("Karte: " + value.label);
            item.setToggleGroup(menuGroup);
            item.disableProperty().bind(button.disableProperty());
            item.setOnAction(event -> choose(value));
            modeItems.put(value, item);
        }
        modes.setAlignment(Pos.CENTER);
        modes.getStyleClass().add("world-modes");
        mark();
    }

    /** One of the buttons is always down: the mode that is shown. */
    private void mark() {
        modeButtons.get(mode()).setSelected(true);
        modeItems.get(mode()).setSelected(true);
    }

    // ── What the window asks and says ───────────────────────────

    /** The choice of the map mode, for the middle of the window's title bar. */
    Node modes() {
        return modes;
    }

    /** The same choice in the window's menu. */
    List<MenuItem> modeItems() {
        return List.copyOf(modeItems.values());
    }

    ToggleButton modeButton(Mode value) {
        return modeButtons.get(value);
    }

    /** The mode that is shown. */
    Mode mode() {
        return available.contains(wanted) ? wanted : Mode.CASES;
    }

    void choose(Mode value) {
        wanted = value;
        mark();
        paint();
        listener.mapped(value);
    }

    GlobeView globe() {
        return globe;
    }

    TimeBar time() {
        return time;
    }

    void show(Marks value) {
        if (marks.equals(value)) return;
        marks = value;
        paint();
    }

    /** Turns to a country and opens its card. */
    void visit(String code) {
        globe.select(code);
        globe.flyToCountry(code);
    }

    /** What the globe knows about the moment shown, one line per kind of data. */
    List<String> status() {
        return List.of(WorldText.markets(markets, day(), indexes.size(), loading(), time.future()), WorldText.events(dates, EVENT_DAYS, releases.calendar()));
    }

    void refresh() {
        globe.refresh();
        loadMarkets();
        show();
    }

    void close() {
        closed = true;
        marketTimer.stop();
        settle.stop();
        globe.close();
    }

    // ── The moment shown ────────────────────────────────────────

    /** Day and night and the trading places follow the line at once; colours, dates and events once the hand rests. */
    private void moved() {
        showMoment();
        globe.refresh();
        settle.playFromStart();
    }

    /**
     * Away from now the moment shown stands on the globe itself, so it cannot be overlooked that this is not
     * the live view; at now there is nothing to say.
     */
    private void showMoment() {
        globe.showMoment(time.live() ? "" : WorldText.shown(time.moment(), clock.instant(), zone, false));
    }

    private LocalDate day() {
        return time.moment().atZone(MARKET_DAY).toLocalDate();
    }

    // ── Loading ─────────────────────────────────────────────────

    /** Lays what is known about the moment over the globe and sees to its dates. */
    private void show() {
        if (closed) return;
        LocalDate day = day();
        if (!day.equals(datesOf)) worker.execute(() -> show(day, situation.knownReleases(day, day.plusDays(EVENT_DAYS))));
        loadDates(day);
        paint();
    }

    /** Asks the calendar's sources, which may take a while: without this only what the calendar window loaded would be there. */
    private void loadDates(LocalDate day) {
        if (!loadingDates.compareAndSet(false, true)) return;
        daemon("world-dates", () -> {
            try {
                show(day, situation.releases(day, day.plusDays(EVENT_DAYS)));
            } catch (RuntimeException unreadable) {
                // The globe keeps the dates it has; the calendar window reports failing sources.
            } finally {
                loadingDates.set(false);
                // The hand may have moved on while the sources answered.
                Platform.runLater(() -> {
                    if (!closed && !day.equals(day())) loadDates(day());
                });
            }
        });
    }

    private void show(LocalDate day, WorldSituation.Releases found) {
        WorldEvents placed = WorldEvents.of(found.releases());
        Platform.runLater(() -> {
            if (closed || !day.equals(day())) return;
            datesOf = day;
            releases = found;
            dates = placed;
            paint();
        });
    }

    /** Reads the indexes' closes on a thread of its own: the first read asks the broker for every index. */
    private void loadMarkets() {
        if (closed || !loadingMarkets.compareAndSet(false, true)) return;
        daemon("world-markets", () -> {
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
                            Platform.runLater(this::paint);
                        }
                    }
                });
                if (!read.byCountry().isEmpty() || markets.byCountry().isEmpty()) markets = read;
            } finally {
                marketsRead = true;
                loadingMarkets.set(false);
                Platform.runLater(this::paint);
            }
        });
    }

    private static void daemon(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    private boolean loading() {
        return loadingMarkets.get() || !marketsRead;
    }

    // ── Showing ─────────────────────────────────────────────────

    /** Brings colours, numbers, card and scale up to date; nothing is painted when nothing changed. */
    private void paint() {
        if (closed) return;
        WorldMarkets prices = markets;
        WorldEvents events = dates;
        LocalDate day = day();
        boolean future = time.future();
        Set<Mode> now = EnumSet.of(Mode.CASES);
        if (!future && !prices.moves(day).isEmpty()) now.add(Mode.MARKETS);
        if (!events.byCountry().isEmpty()) now.add(Mode.EVENTS);
        available.retainAll(now);
        available.addAll(now);
        mark();
        WorldTexture.Palette palette = WorldTexture.Palette.dark();
        Marks shown = marks;
        int most = events.most();
        globe.showFacts(code -> facts(code, prices, events, day, future));
        globe.showCounts(shown.counts());
        globe.showColours(switch (mode()) {
            case CASES -> code -> WorldTexture.heated(palette, shown.strength().getOrDefault(code, 0.0));
            case MARKETS -> code -> prices.move(code, day).map(move -> WorldTexture.moved(move.percent())).orElse(null);
            case EVENTS -> code -> WorldTexture.heated(palette, WorldText.heat(events.count(code), most));
        });
        legend(most);
        globe.refresh();
    }

    /** The scale at the bottom right of the globe; its tooltip says what the colours mean in this mode. */
    private void legend(int mostDates) {
        switch (mode()) {
            case CASES -> globe.showLegend("heat", (marks.about().isEmpty() ? "" : "Kräftig: " + marks.about() + ". ")
                    + "Schwach: Länder, in denen sonst etwas läuft. Die Zahl nennt, zu wie vielen laufenden Vorgängen ein Land gehört.");
            case MARKETS -> globe.showLegend("moves", String.format(Locale.GERMANY,
                    "Kurse: Veränderung des Leitindex eines Landes gegenüber dem Schluss des Handelstags davor. "
                            + "Volles Rot ab −%1$.0f %%, volles Grün ab +%1$.0f %%, dazwischen entsprechend blasser, "
                            + "grau bei weniger als 0,05 %%. Länder ohne Leitindex oder ohne Kurs bleiben ungefärbt.",
                    WorldTexture.FULL_MOVE));
            case EVENTS -> globe.showLegend("heat", "Termine: wie viele Termine ein Land in den nächsten "
                    + EVENT_DAYS + " Tagen hat. Voll gefärbt ist das Land mit den meisten"
                    + (mostDates > 0 ? " (derzeit " + mostDates + ")" : "") + ", die übrigen im Verhältnis dazu; "
                    + "ein Land ohne Termin bleibt ungefärbt.");
        }
    }

    /** What the card of a country says about its index and its coming dates. */
    private List<GlobeView.CardSection> facts(String code, WorldMarkets prices, WorldEvents events, LocalDate day, boolean future) {
        List<GlobeView.CardSection> sections = new ArrayList<>();
        Optional<LeadIndex> index = indexes.stream().filter(candidate -> candidate.countryCode().equals(code)).findFirst();
        if (index.isPresent() && !future) {
            GlobeView.CardRow row = prices.move(code, day)
                    .map(move -> new GlobeView.CardRow(WorldText.move(move), WorldText.moveNote(move, dayState(code, move))))
                    .orElseGet(() -> new GlobeView.CardRow(index.get().name(), noPrice(prices)));
            sections.add(new GlobeView.CardSection("Leitindex", List.of(row)));
        }
        List<CalendarEntry> found = events.of(code);
        if (!found.isEmpty()) {
            List<GlobeView.CardRow> rows = new ArrayList<>();
            for (CalendarEntry entry : found.subList(0, Math.min(CARD_DATES, found.size()))) rows.add(new GlobeView.CardRow(WorldText.release(entry), ""));
            if (found.size() > CARD_DATES) rows.add(new GlobeView.CardRow("und " + (found.size() - CARD_DATES) + " weitere", ""));
            sections.add(new GlobeView.CardSection(found.size() == 1 ? "1 Termin" : found.size() + " Termine", rows));
        }
        return sections;
    }

    /**
     * What stands in place of an index figure: that it is on its way while the indexes are still read, why
     * there is none when reading failed, and only otherwise that there is none.
     */
    private String noPrice(WorldMarkets prices) {
        if (loading()) return "Kurs wird geladen …";
        return prices.failure().isEmpty() ? "kein Kurs" : "kein Kurs: " + prices.failure();
    }

    /**
     * Whether the day an index move belongs to is over. The newest day of the history is the running one while
     * the country's exchange trades; its figure is then a state, not a close.
     */
    private WorldText.DayState dayState(String code, WorldMarkets.Move move) {
        Instant moment = time.moment();
        // Looking back, the history holds the close of the day shown, whatever the hour.
        if (!time.live()) return WorldText.DayState.CLOSED;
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
}
