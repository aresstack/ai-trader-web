package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.reference.TrendCourse;
import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.analysis.reference.TrendReading;
import com.aresstack.aitrader.analysis.reference.TrendWords;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductKinds;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.Region;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/**
 * Where the security in a chart is heading over weeks, months and a year, in words beside the legend. The chart only tells
 * which security is on screen and at what price; the daily closes behind the words are read here, whatever range the chart
 * shows. Whether the words are shown holds for every chart and is remembered.
 *
 * <p>Belongs to the JavaFX thread.
 */
public final class TrendControl implements AutoCloseable {
    /** What the user calls it, in menus and for advisors. */
    public static final String NAME = "Trend in Worten";
    private static final Preferences PREFERENCES = Preferences.userNodeForPackage(TrendControl.class);
    private static final String SHOWN_KEY = "chart.trend";
    private static final List<TrendControl> OPEN = new ArrayList<>();
    /** How long after a failure the closes are asked for again, also where no price arrives in between. */
    private static final Duration AGAIN = Duration.ofMinutes(1);

    private final MarketOverview overview;
    private final TrendLine line = new TrendLine(this::describe, this::open);
    private TrendRecords records;
    private Instrument instrument;
    private Listing listing;
    private VenueHours hours;
    /** What the closes were asked for; null while they are not wanted or could not be read. */
    private LocalDate readOn;
    private Instant notBefore = Instant.MIN;
    private TrendCourse course;
    private double price = Double.NaN;
    private LocalDate day;
    private List<TrendReading> readings = List.of();
    private boolean closed;

    public TrendControl(MarketOverview overview) {
        this.overview = overview;
        ContextMenu menu = new ContextMenu();
        menu.setOnShowing(event -> menu.getItems().setAll(items()));
        menu.getItems().setAll(items());
        line.setOnContextMenuRequested(event -> {
            menu.show(line, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        OPEN.add(this);
    }

    /** The words, for a row that may be narrow: they shorten by themselves and take no room while nothing is known. */
    public Region line() {
        return line;
    }

    /** Who knows what became of such trends; without it the words stand alone. */
    public void setRecords(TrendRecords records) {
        this.records = records;
        show();
    }

    // ── What the chart shows ───────────────────────────────────

    /** Called with every new list of candles; the closes are read once a trading day. */
    public void security(Instrument charted, Listing venue, VenueHours at) {
        // What a warrant or a certificate costs falls with every day it has left; its averages say nothing.
        if (charted == null || venue == null || ProductKinds.derived(charted)) {
            cleared();
            return;
        }
        selected(venue);
        instrument = charted;
        listing = venue;
        hours = at;
        ask();
    }

    /** Another venue is chosen, or none: what was said about the one before goes at once. */
    public void selected(Listing next) {
        if (next == null || !next.equals(listing)) cleared();
    }

    /** The connection is there again: what could not be read before is asked for at once. */
    public void connected() {
        notBefore = Instant.MIN;
        ask();
    }

    private void cleared() {
        instrument = null;
        listing = null;
        readOn = null;
        notBefore = Instant.MIN;
        course = null;
        price = Double.NaN;
        day = null;
        show();
    }

    /**
     * The newest price, with every trade.
     *
     * @param traded the trading day of the venue it belongs to
     */
    public void price(double newest, LocalDate traded) {
        if (newest == price && traded != null && traded.equals(day)) return;
        price = newest;
        day = traded;
        show();
    }

    private void ask() {
        if (closed || listing == null || !shown()) return;
        Instant now = Instant.now();
        LocalDate today = hours.dateOf(now);
        if (today.equals(readOn) || now.isBefore(notBefore)) return;
        readOn = today;
        Listing about = listing;
        TrendCourses.ask(overview, about, today, read -> {
            if (closed || !about.equals(listing) || !today.equals(readOn)) return;
            if (read == null) {
                // The closes of yesterday, if there are any, stay until the next try.
                readOn = null;
                notBefore = Instant.now().plus(AGAIN);
                CompletableFuture.delayedExecutor(AGAIN.toMillis() + 100, TimeUnit.MILLISECONDS).execute(() -> Platform.runLater(this::ask));
                return;
            }
            course = read;
            show();
        });
    }

    private void show() {
        readings = course == null || !shown() ? List.of() : Double.isNaN(price) ? course.latest() : course.at(price, day);
        line.show(readings);
    }

    // ── What is said ───────────────────────────────────────────

    /** The trends as they are told right now, the shortest first; empty while they are not known or switched off. */
    public List<TrendReading> readings() {
        return readings;
    }

    /**
     * The daily candles of a venue that were read for its trend, for others who need some of the same days.
     *
     * @param readOn the trading day of the venue it is now
     * @return at least all from a day on; empty where they are not known
     */
    public List<com.aresstack.aitrader.domain.Candle> days(Listing venue, LocalDate readOn, LocalDate from) {
        return TrendCourses.candles(overview, venue, readOn, from);
    }

    private String describe(TrendReading reading) {
        String record = records == null || instrument == null ? "" : records.line(reading, instrument);
        return Ui.unitsKept(TrendWords.sentence(reading) + "\n" + TrendWords.reckoning(reading, listing == null ? "" : listing.currency())
                + (record.isEmpty() ? "" : "\n" + record));
    }

    private void open(TrendReading reading, Node under) {
        if (records != null && instrument != null) records.open(reading, instrument, under);
    }

    // ── Switching it on and off ────────────────────────────────

    /** Whether the charts tell the trend. */
    public static boolean shown() {
        return PREFERENCES.getBoolean(SHOWN_KEY, true);
    }

    public static void show(boolean on) {
        if (on == shown()) return;
        PREFERENCES.putBoolean(SHOWN_KEY, on);
        for (TrendControl control : List.copyOf(OPEN)) {
            control.ask();
            control.show();
        }
    }

    /** The same words in a menu, where a narrow window has no room for them, and the switch for the line. */
    public Menu menu(Node owner) {
        Menu menu = new Menu(NAME);
        menu.setId("chart-trend-menu");
        for (TrendReading reading : readings) {
            MenuItem item = new MenuItem(TrendWords.sentence(reading), TrendLine.sign(reading.trend()));
            item.setDisable(!reading.isKnown());
            item.setOnAction(event -> open(reading, line.entry(reading.horizon()).orElse(owner)));
            menu.getItems().add(MenuTips.tip(item, describe(reading)));
        }
        if (!readings.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(shownItem());
        return menu;
    }

    private List<MenuItem> items() {
        return List.of(shownItem());
    }

    private static CheckMenuItem shownItem() {
        CheckMenuItem item = new CheckMenuItem("Im Chart anzeigen");
        item.setId("chart-trend-shown");
        item.setSelected(shown());
        item.setOnAction(event -> show(item.isSelected()));
        return item;
    }

    // ── For advisors ───────────────────────────────────────────

    /**
     * The switch as a choice, for whoever sets it without the mouse.
     *
     * @param settings the name of the button whose menu holds {@link #menu}
     */
    public List<Presentable.Choice> choices(String settings) {
        return List.of(new Presentable.Choice(NAME, shown() ? "eingeblendet" : "ausgeblendet", List.of("eingeblendet", "ausgeblendet"),
                value -> show(value.equals("eingeblendet")), settings + " > " + NAME));
    }

    /** The trends as an advisor reads them, with their figures. */
    public List<Presentable.Item> named() {
        return readings.stream().map(reading -> new Presentable.Item(id(reading.horizon()), "Trend · " + describe(reading).replace("\n", ". ").replace("..", "."))).toList();
    }

    /**
     * Where a trend named by {@link #named} stands; empty when it is none of them.
     *
     * @param settings the button whose menu holds {@link #menu}: there it stands while the window has no room for the words
     */
    public Optional<Presentable.Spot> spot(String id, Node settings) {
        return readings.stream().map(TrendReading::horizon).filter(horizon -> id(horizon).equals(id)).findFirst().map(horizon -> {
            Node place = line.entry(horizon).orElse(settings);
            return new Presentable.Spot(place, place::getLayoutBounds);
        });
    }

    private static String id(TrendHorizon horizon) {
        return "trend:" + horizon.name().toLowerCase(Locale.ROOT);
    }

    @Override public void close() {
        closed = true;
        OPEN.remove(this);
    }
}
