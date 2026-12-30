package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.Theme;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The calendar window with invented companies, a watchlist and a clock that stands still. Nobody outside is asked:
 * no broker, no source of dates. The one own company, Nordlicht Energy, has eight former reports with prices.
 */
final class CalendarBench implements AutoCloseable {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    static final String OWN_ISIN = "US000DEMO017";
    /** Days on which the own company reported after the close, and the move of the next session. */
    static final Map<LocalDate, Double> REPORTS = Map.of(LocalDate.of(2026, 10, 21), -9.0, LocalDate.of(2026, 7, 22), 6.0,
            LocalDate.of(2026, 4, 22), 4.0, LocalDate.of(2026, 1, 21), -5.0, LocalDate.of(2025, 10, 22), 3.0, LocalDate.of(2025, 7, 23), 8.0,
            LocalDate.of(2025, 4, 23), -2.0, LocalDate.of(2025, 1, 22), 7.0);

    private final Path home;
    private Instant now;
    final Clock clock = new Clock() {
        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };
    final ExecutorService worker = Executors.newCachedThreadPool();
    final EventCalendar calendar;
    final Watchlists watchlists;
    /** What is known about products, by their identifier. */
    private final Map<String, ProductLink> products = new ConcurrentHashMap<>();
    /** Whether daily prices can be had; they cannot before the login. */
    volatile boolean prices = true;
    volatile boolean connected;
    ConnectionController connection;
    EventDesk desk;
    EventChoices choices;
    private DesktopContext context;
    private final List<EventCalendarView> views = new ArrayList<>();
    Stage stage;

    CalendarBench(Path home, LocalDateTime berlin) throws Exception {
        this.home = home;
        at(berlin);
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        calendar = new EventCalendar(clock);
        watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() {
                connected = true;
            }

            @Override public boolean isConnected() {
                return connected;
            }

            @Override public void close() {
                connected = false;
            }
        };
        AccountDataPort accounts = new AccountDataPort() {
            @Override public List<AccountId> accounts() {
                return List.of();
            }

            @Override public AccountPortfolio portfolio(AccountId account) {
                return null;
            }

            @Override public List<AccountCash> cash(AccountId account) {
                return List.of();
            }
        };
        onFx(() -> {
            connection = new ConnectionController(broker);
            context = new DesktopContext(new MarketOverview(query -> List.of(), i -> List.of(), null, null, List::of), new LiveNews(List::of),
                    new ReadNewsArticle(id -> ""), watchlists, new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker);
            return null;
        });
        context.research().provide(ProductLinks.class, links());
        EventDesk.Sources sources = new EventDesk.Sources(instrument -> instrument.isin().equals(OWN_ISIN) ? Set.of("NORD") : Set.of(),
                ticker -> ticker.equals("NORD") ? OWN_ISIN : "", () -> documents(), PastFigures::none, () -> history(), (isin, name, sessions) -> index());
        desk = onFx(() -> new EventDesk(context, calendar, worker, sources));
        choices = new EventChoices(home.resolve("view.properties"));
    }

    void at(LocalDateTime berlin) {
        now = berlin.atZone(BERLIN).toInstant();
    }

    // --- What is known -------------------------------------------------------------------------

    /** A day on which the exchanges of a country stay closed. */
    static MarketEvent closed(String country, LocalDate day, String holiday) {
        return dated(EventKind.EXCHANGE_HOLIDAY, EventSubject.country(country), day, holiday).withDetails(new EventDetails.Economic("Börse geschlossen", null, null, null));
    }

    /** @param words what the source calls it, empty when it says no more than the kind */
    static MarketEvent dated(EventKind kind, EventSubject subject, LocalDate day, String words) {
        return MarketEvent.of(kind, subject, EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(words), EventStatus.CONFIRMED,
                EventSource.of("comdirect", Instant.EPOCH));
    }

    /** Puts the own company on a watchlist. */
    void watch() throws Exception {
        onFx(() -> watchlists.add(watchlists.create("Beobachtet").id(),
                new WatchlistEntry("Nordlicht Energy", listing(), "", OWN_ISIN, "")));
        await("the own company", () -> !desk.own().isEmpty());
    }

    /** Puts a warrant on the own company on a watchlist, which ends on the given day. */
    void watchWarrant(String name, LocalDate end) throws Exception {
        String isin = "DE000DEMO017";
        Instrument share = new Instrument("NORD.NYS", "Nordlicht Energy", "NYS", "USD", OWN_ISIN, "", null, List.of(), "NORD", "Aktie");
        products.put(isin, ProductLink.searching(new Instrument(isin, name, "STU", "EUR", isin, "", null, List.of(), "", "Optionsschein"))
                .withTerms(new DerivativeTerms(InstrumentRef.ofWkn("DEMO01", name), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR", new BigDecimal("100"), null, null,
                        new BigDecimal("0.1"), end, end, null, false, false, "Testemittent", Set.of(), "Testquelle", now), Optional.empty(), now)
                .to(share, Optional.empty()));
        onFx(() -> watchlists.add(watchlists.create("Scheine").id(),
                new WatchlistEntry(name, new Listing(new ListingId(isin + ".STU"), isin, "STU", "Stuttgart", "EUR", BigDecimal.ONE), "", isin, "")));
        await("the end of the warrant", () -> desk.between(end, end).stream().anyMatch(CalendarItem::mine));
    }

    private ProductLinks links() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return products.getOrDefault(instrument.isin(), ProductLink.itself(instrument));
            }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    private static Listing listing() {
        return new Listing(new ListingId("NORD.NYS"), "NORD", "NYS", "New York", "USD", BigDecimal.ONE);
    }

    static MarketEvent report(String symbol, String name, double billions, LocalDate day, MarketPhase phase, String expected, String actual) {
        EventSubject subject = EventSubject.company(symbol, "", name).withClassification("Industrie", "Maschinenbau").withMarketCap(BigDecimal.valueOf(billions * 1e9), "USD");
        return MarketEvent.earnings(subject, EventTiming.us(day, phase), EventStatus.CONFIRMED, EventSource.of("Testquelle", Instant.EPOCH))
                .withDetails(new EventDetails.Earnings(number(expected), number(actual), null, null, "USD"));
    }

    static MarketEvent economic(String title, String country, LocalDate day, LocalTime newYork, String previous, String expected, String actual) {
        return MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country(country), EventTiming.at(day, newYork, MarketSession.NEW_YORK), EventStatus.CONFIRMED,
                EventSource.of("Testquelle", Instant.EPOCH)).withDetails(new EventDetails.Economic(title, reading(previous), reading(expected), reading(actual)));
    }

    private static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }

    private static EventDetails.Reading reading(String text) {
        return text == null ? null : new EventDetails.Reading(new BigDecimal(text), "%", "Dec 2026");
    }

    private static ReportDays documents() {
        return (symbol, most) -> symbol.equals("NORD") ? REPORTS.keySet().stream().sorted(Comparator.reverseOrder()).limit(most)
                .map(day -> new ReportDays.ReportDay(ZonedDateTime.of(day, LocalTime.of(16, 5), MarketSession.NEW_YORK).toInstant(), "8-K", "https://example.org/" + day))
                .toList() : List.of();
    }

    private DailyHistory history() {
        return (isin, name, market, sessions) -> !prices || !isin.equals(OWN_ISIN) ? Optional.empty()
                : Optional.of(new DailySeries(isin, "NORD", "NORD", name, "", listing(), true,
                        LocalDate.of(2024, 12, 2), bars(LocalDate.of(2024, 12, 2), REPORTS), now));
    }

    /** An index that falls by one percent on the day the last inflation figure came out. */
    private List<DailyBar> index() {
        return prices ? bars(LocalDate.of(2026, 11, 2), Map.of(LocalDate.of(2026, 12, 14), -1.0)) : List.of();
    }

    /** @param after moves of the session after each day */
    private List<DailyBar> bars(LocalDate from, Map<LocalDate, Double> after) {
        List<DailyBar> bars = new ArrayList<>();
        double price = 100;
        for (LocalDate day = from; !day.isAfter(LocalDate.now(clock)); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            price *= 1 + after.getOrDefault(day.minusDays(1), 0.0) / 100;
            BigDecimal close = BigDecimal.valueOf(price);
            bars.add(new DailyBar(day, close, close, close, close, BigDecimal.TEN));
        }
        return bars;
    }

    // --- The window ----------------------------------------------------------------------------

    EventCalendarView open(double width, double height) throws Exception {
        EventCalendarView view = onFx(() -> {
            EventCalendarView created = new EventCalendarView(desk, choices, null);
            views.add(created);
            if (stage != null) stage.close();
            stage = new Stage();
            Scene scene = new Scene(created, width, height);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            return created;
        });
        await("the first dates", () -> onFx(() -> view.page() != null));
        settle(view);
        return view;
    }

    void size(double width, double height) throws Exception {
        onFx(() -> {
            stage.setWidth(width + stage.getWidth() - stage.getScene().getWidth());
            stage.setHeight(height + stage.getHeight() - stage.getScene().getHeight());
            return null;
        });
        await("the new size", () -> onFx(() -> Math.abs(stage.getScene().getWidth() - width) < 2 && Math.abs(stage.getScene().getHeight() - height) < 2));
        onFx(() -> {
            stage.getScene().getRoot().layout();
            return null;
        });
    }

    /** Waits until everything that was started for the shown dates is painted. */
    static void settle(EventCalendarView view) throws Exception {
        Thread.sleep(200);
        onFx(() -> {
            view.applyCss();
            view.layout();
            return null;
        });
    }

    /** Picks an entry of one of the two dropdowns, as the user does. */
    static void pick(EventCalendarView view, String menu, String label) throws Exception {
        onFx(() -> {
            ((ChoiceMenu<?>) view.lookup(menu)).getItems().stream().filter(item -> label.equals(item.getText())).map(RadioMenuItem.class::cast).findFirst()
                    .orElseThrow(() -> new AssertionError(menu + " has no entry " + label)).fire();
            return null;
        });
        settle(view);
    }

    static void press(EventCalendarView view, String button) throws Exception {
        onFx(() -> {
            ((javafx.scene.control.ButtonBase) view.lookup(button)).fire();
            return null;
        });
        settle(view);
    }

    static void click(EventCalendarView view, Node node) throws Exception {
        onFx(() -> {
            node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true,
                    false, true, null));
            return null;
        });
        settle(view);
    }

    /** The tiles that can be seen, by their names. */
    static List<String> tiles(EventCalendarView view) throws Exception {
        return onFx(() -> view.lookupAll(".event-tile").stream().filter(CalendarBench::seen).map(EventTile.class::cast).map(tile -> tile.item().title()).toList());
    }

    static EventTile tile(EventCalendarView view, String title) throws Exception {
        return onFx(() -> view.lookupAll(".event-tile").stream().filter(CalendarBench::seen).map(EventTile.class::cast)
                .filter(tile -> tile.item().title().equals(title)).findFirst().orElseThrow(() -> new AssertionError("no tile " + title)));
    }

    /** Everything a part of the window says, line by line, with ordinary spaces. */
    static String text(EventCalendarView view, String selector) throws Exception {
        return onFx(() -> {
            StringBuilder text = new StringBuilder();
            Node part = view.lookup(selector);
            if (part != null && seen(part)) collect(part, text);
            return text.toString().replace('\u00A0', ' ');
        });
    }

    private static void collect(Node node, StringBuilder text) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank()) text.append(label.getText()).append('\n');
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> collect(child, text));
    }

    static boolean seen(Node node) {
        for (Node at = node; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return node.getScene() != null;
    }

    // --- Threads -------------------------------------------------------------------------------

    static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("waited in vain for " + what);
            Thread.sleep(40);
        }
    }

    static <T> T onFx(Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(20, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            views.forEach(EventCalendarView::close);
            if (stage != null) stage.close();
            return null;
        });
        worker.shutdown();
        // Something may still be saving into the folder that is about to be deleted.
        if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
    }
}
