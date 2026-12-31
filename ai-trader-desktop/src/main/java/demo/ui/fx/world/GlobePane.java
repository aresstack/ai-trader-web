package demo.ui.fx.world;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.domain.world.LeadIndex;
import com.aresstack.aitrader.domain.world.MarketCentre;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableSet;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    /** So many dates the card of a country names while the map shows dates, and otherwise. */
    private static final int CARD_DATES = 5, CARD_DATES_ASIDE = 2;
    /** What a click on a date of the card tells, followed by the key of the date in the calendar; alone for the calendar itself. */
    static final String DATE = "date:";
    private static final ZoneId MARKET_DAY = ZoneId.of("Europe/Berlin");
    /** While the indexes are read one after the other, the globe is brought up to date at most this often. */
    private static final long STEP_PAUSE_NANOS = 1_500_000_000L;

    /** What the countries are coloured by. */
    enum Mode {
        CASES("Vorgänge", "Welche Länder der gewählte Vorgang betrifft und wo sonst etwas läuft", Icons.ALERT),
        MARKETS("Kurse", "Leitindex je Land, Veränderung zum Vortag", Icons.LINE_CHART),
        EVENTS("Termine", "Wirtschaftsdaten, Notenbanken und Politik der nächsten Tage", Icons.CALENDAR),
        INDUSTRIES("Branchen", "Wofür die Länder bekannt sind, oder wo eine Branche zu Hause ist", Icons.SECTOR);

        private final String label;
        private final String hint;
        private final String icon;

        Mode(String label, String hint, String icon) {
            this.label = label;
            this.hint = hint;
            this.icon = icon;
        }

        String icon() {
            return icon;
        }

        String label() {
            return label;
        }

        String hint() {
            return hint;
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

        /** The globe knows more than before, or that something cannot be had. */
        void learnt();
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
    /** What lies around a mode's button: it says why the button is grey, which the button itself cannot. */
    private final Map<Mode, StackPane> modePlaces = new EnumMap<>(Mode.class);
    private final Map<Mode, Tooltip> modeReasons = new EnumMap<>(Mode.class);
    private final Map<Mode, RadioMenuItem> modeItems = new EnumMap<>(Mode.class);
    private final ObservableSet<Mode> available = FXCollections.observableSet(EnumSet.of(Mode.CASES));
    /** Changes with every step of what is being read, for whatever shows that something is under way. */
    private final SimpleIntegerProperty reads = new SimpleIntegerProperty();
    private final AtomicBoolean loadingMarkets = new AtomicBoolean();
    private final AtomicBoolean loadingDates = new AtomicBoolean();
    private volatile WorldMarkets markets = WorldMarkets.none();
    private volatile boolean marketsRead;
    private volatile long stepShown;
    private volatile boolean closed;
    /** What the user wants to see; while there is no data for it the events are shown, and it comes back by itself. */
    private Mode wanted;
    private Marks marks = Marks.NONE;
    /** The industries of the countries; null until they have been read. */
    private IndustryMap industries;
    /** What the company the window is about has to do with a country; empty for nothing. */
    private Function<String, String> business = code -> "";
    /** The events of a country for its card, when they stand nowhere else. */
    private Function<String, List<CountryCard.Row>> events = code -> List.of();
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
        ToggleGroup group = AdvisorMay.name(new ToggleGroup(), "Karte");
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
            // Turns around the sign of a mode whose data are on their way.
            ProgressIndicator reading = new ProgressIndicator();
            reading.getStyleClass().add("world-mode-reading");
            reading.setMouseTransparent(true);
            reading.visibleProperty().bind(Bindings.createBooleanBinding(() -> reading(value), available, reads));
            StackPane place = new StackPane(button, reading);
            Tooltip reason = new Tooltip();
            reason.setWrapText(true);
            reason.setMaxWidth(360);
            modePlaces.put(value, place);
            modeReasons.put(value, reason);
            button.disabledProperty().addListener((observable, before, grey) -> {
                if (grey) Tooltip.install(place, reason);
                else Tooltip.uninstall(place, reason);
            });
            if (button.isDisabled()) Tooltip.install(place, reason);
            modes.getChildren().add(place);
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

    /** Whether the data of a mode that cannot be chosen yet are being read right now. */
    private boolean reading(Mode value) {
        if (available.contains(value)) return false;
        return value == Mode.MARKETS && loading() && !time.future() || value == Mode.EVENTS && datesOf == null || value == Mode.INDUSTRIES;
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

    /** Why a mode cannot be chosen right now, as the tooltip of its grey button says it. */
    String reason(Mode value) {
        return modeReasons.get(value).getText();
    }

    /** The mode that is shown. */
    Mode mode() {
        return available.contains(wanted) ? wanted : Mode.CASES;
    }

    /** What the user wants to see; another one is shown while there is no data for it. */
    Mode wanted() {
        return wanted;
    }

    /** Whose countries are coloured strongly while the map shows events; empty for none. */
    String about() {
        return marks.about();
    }

    /** The moment shown while it is not now, as it stands on the globe. */
    String moment() {
        return time.live() ? "" : WorldText.shown(time.moment(), clock.instant(), zone, false);
    }

    boolean available(Mode value) {
        return available.contains(value);
    }

    /** The data of a mode that cannot be chosen yet are on their way. */
    boolean coming(Mode value) {
        return reading(value);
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

    /** The industries were read, another one was chosen, or its shares moved. */
    void show(IndustryMap map) {
        industries = map;
        paint();
    }

    /** @param part what the company has to do with a country, for the pointer; empty for nothing */
    void show(GlobeArcs.Company company, Function<String, String> part) {
        business = part;
        globe.connect(company);
    }

    /** @param byCode the running events of a country as rows of its card; none where they stand beside the globe anyway */
    void showEvents(Function<String, List<CountryCard.Row>> byCode) {
        events = byCode;
        globe.refresh();
    }

    /** Turns to a country and opens its card. */
    void visit(String code) {
        globe.select(code);
        globe.flyToCountry(code);
    }

    /** What the globe knows about the moment shown, one line per kind of data. */
    List<WorldStatus.Line> status() {
        return List.of(new WorldStatus.Line(Mode.MARKETS.icon, "Kurse der Leitindizes", WorldText.markets(markets, day(), indexes.size(), loading(), time.future()), missing()),
                new WorldStatus.Line(Mode.EVENTS.icon, "Termine der nächsten Tage", WorldText.events(dates, EVENT_DAYS, releases.calendar()), String.join(" ", releases.problems())));
    }

    /** Which indexes have no price although the others do; empty while they are read. */
    private String missing() {
        WorldMarkets prices = markets;
        if (loading() || prices.byCountry().isEmpty()) return "";
        List<String> names = indexes.stream().filter(index -> !prices.byCountry().containsKey(index.countryCode())).map(LeadIndex::name).toList();
        return names.isEmpty() ? "" : "Ohne Kurs: " + String.join(", ", names) + ".";
    }

    List<MarketCentre> centres() {
        return centres;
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
        globe.showMoment(moment());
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
        if (industries != null) now.add(Mode.INDUSTRIES);
        available.retainAll(now);
        available.addAll(now);
        reads.set(reads.get() + 1);
        modeReasons.get(Mode.MARKETS).setText(Mode.MARKETS.label + ": " + WorldText.markets(prices, day, indexes.size(), loading(), future));
        modeReasons.get(Mode.EVENTS).setText(Mode.EVENTS.label + ": " + (datesOf == null ? "werden gelesen" : WorldText.events(events, EVENT_DAYS, releases.calendar())));
        modeReasons.get(Mode.INDUSTRIES).setText(Mode.INDUSTRIES.label + ": werden gelesen");
        mark();
        listener.learnt();
        MapLayer layer = switch (mode()) {
            case CASES -> new MapLayer.Cases(marks);
            case MARKETS -> new MapLayer.Prices(prices, day);
            case EVENTS -> new MapLayer.Dates(events, EVENT_DAYS);
            case INDUSTRIES -> industries;
        };
        globe.showFacts(code -> facts(code, prices, events, day, future));
        globe.showSigns(layer.signs());
        globe.showHints(code -> Stream.of(layer.hint(code), business.apply(code)).filter(said -> !said.isEmpty()).collect(Collectors.joining(" · ")));
        globe.showColours(layer::colour, layer.atlas());
        MapLayer.Scale scale = layer.scale();
        if (scale == null) globe.hideLegend();
        else globe.showLegend(scale.look(), scale.meaning());
        globe.refresh();
    }

    /** What the card of a country says: its industries while the map shows them, otherwise its index, events and coming dates. */
    private GlobeView.CountryFacts facts(String code, WorldMarkets prices, WorldEvents events, LocalDate day, boolean future) {
        if (mode() == Mode.INDUSTRIES) {
            return new GlobeView.CountryFacts(false, industries.sections(code), industries.hint(code), "Für dieses Land ist keine Firmenliste vorhanden.");
        }
        List<CountryCard.Section> sections = new ArrayList<>();
        Optional<LeadIndex> index = indexes.stream().filter(candidate -> candidate.countryCode().equals(code)).findFirst();
        if (index.isPresent() && !future) {
            CountryCard.Row row = prices.move(code, day)
                    .map(move -> new CountryCard.Row(WorldText.move(move), WorldText.moveNote(move, dayState(code, move))))
                    .orElseGet(() -> new CountryCard.Row(index.get().name(), noPrice(code, prices)));
            sections.add(new CountryCard.Section("Leitindex", List.of(row)));
        }
        List<CountryCard.Row> running = this.events.apply(code);
        if (!running.isEmpty()) sections.add(new CountryCard.Section(WorldText.events(marks.counts().getOrDefault(code, running.size())), running));
        int count = events.count(code);
        if (count > 0) {
            boolean dates = mode() == Mode.EVENTS;
            List<CalendarItem> foremost = events.foremost(code, dates ? CARD_DATES : CARD_DATES_ASIDE);
            List<CountryCard.Row> rows = new ArrayList<>();
            for (CalendarItem item : foremost) {
                rows.add(new CountryCard.Row(WorldText.date(item, time.live() ? day : null), dates ? WorldText.expected(item) : "", DATE + item.key()));
            }
            int others = count - foremost.size();
            if (others > 0) rows.add(new CountryCard.Row(others == 1 ? "und ein weiterer" : "und " + others + " weitere", "", DATE));
            sections.add(new CountryCard.Section((count == 1 ? "1 Termin in " : count + " Termine in ") + EVENT_DAYS + " Tagen", rows));
        }
        String brief = sections.stream().flatMap(section -> section.lines().stream()).findFirst()
                .map(line -> line instanceof CountryCard.Row row ? row.text() : "").orElse("");
        return new GlobeView.CountryFacts(true, sections, brief, "Kein Handelsplatz und keine Termine hinterlegt.");
    }

    /**
     * What stands in place of an index figure: that it is on its way while the indexes are still read, why
     * this very index has none when it could not be had, and only otherwise that there is none.
     */
    private String noPrice(String code, WorldMarkets prices) {
        String reason = prices.missing().get(code);
        if (reason == null && loading()) return "Kurs wird geladen …";
        return reason == null ? "kein Kurs für diesen Tag" : "kein Kurs: " + WorldText.noPrice(reason);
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
