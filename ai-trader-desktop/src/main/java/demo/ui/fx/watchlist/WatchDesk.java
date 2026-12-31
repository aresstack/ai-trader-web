package demo.ui.fx.watchlist;

import com.aresstack.aitrader.adapter.local.watchlist.JsonFiguresStore;
import com.aresstack.aitrader.adapter.local.watchlist.JsonWatchMemory;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.watchlist.AlarmHints;
import com.aresstack.aitrader.application.watchlist.DayLines;
import com.aresstack.aitrader.application.watchlist.FiguresBook;
import com.aresstack.aitrader.application.watchlist.HoldingHints;
import com.aresstack.aitrader.application.watchlist.IdeaHints;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.PriceHints;
import com.aresstack.aitrader.application.watchlist.WatchDates;
import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.aresstack.aitrader.application.watchlist.WatchHints;
import com.aresstack.aitrader.application.watchlist.WatchNews;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishAlarms;
import com.aresstack.aitrader.application.watchlist.WishHints;
import com.aresstack.aitrader.application.watchlist.WishPrices;
import com.aresstack.aitrader.application.watchlist.smart.SmartLists;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.events.EventKind;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * What all watchlist windows share: the daily figures and the small lines of the values, their dates and news, what the user has
 * noted down about them, the hints everybody contributes, and the lists that fill themselves. There is one for the whole
 * program, so ten windows ask the broker no more than one. The windows get it from {@link #of}; without the feature, e.g. in
 * tests, they get one that knows nothing and asks nobody.
 */
public final class WatchDesk implements AutoCloseable {
    /** The broker dates its daily candles in its own time zone, whatever the venue. */
    private static final ZoneId BROKER_ZONE = ZoneId.of("Europe/Berlin");
    /** Requests in a row leave the broker room for what the user does meanwhile. */
    private static final Duration PAUSE = Duration.ofMillis(40);
    /** The news are looked through at most so often, however quickly they come in. */
    private static final Duration NEWS_EVERY = Duration.ofSeconds(20);
    /** The calendar is filled this far ahead when nobody has opened it yet. */
    private static final int CALENDAR_DAYS = 8;

    private final DesktopContext context;
    private final Clock clock;
    private final WatchHints hints;
    private final FiguresBook figures;
    private final DayLines lines;
    private final WishPrices wishes;
    /** Null without the feature. */
    private final SmartDesk smart;
    private final SmartLists automatic;
    /** The open windows; their prices are the newest there are. */
    private final List<WatchModel> windows = new ArrayList<>();
    private PersonalBook book;
    private WatchDates dates;
    private WatchNews news;
    private boolean opened;
    /** Whether the calendar is being asked for the next days. */
    private volatile boolean filling;

    private WatchDesk(DesktopContext context, Clock clock, WatchHints hints, FiguresBook figures, DayLines lines, WishPrices wishes, SmartDesk smart) {
        this.context = context;
        this.clock = clock;
        this.hints = hints;
        this.figures = figures;
        this.lines = lines;
        this.wishes = wishes;
        this.smart = smart;
        automatic = smart == null ? new SmartLists(SmartLists.Store.inMemory()) : smart.lists();
    }

    /** The one of the running program. */
    static WatchDesk of(ResearchSetup setup) {
        DesktopContext context = setup.context();
        Clock clock = setup.environment().clock();
        Path folder = setup.folder("watchlist");
        FiguresBook figures = new FiguresBook((listing, from) -> daily(context.overview(), listing, from), new WatchPatterns(),
                new JsonFiguresStore(folder.resolve("cache").resolve("figures.json")), clock, context.worker(), PAUSE);
        DayLines lines = new DayLines((listing, request) -> context.overview().history(listing, request).candles(), clock, context.worker(), PAUSE);
        WatchHints hints = setup.services().find(WatchHints.class).orElseGet(WatchHints::new);
        setup.services().provide(WatchHints.class, hints);
        return new WatchDesk(context, clock, hints, figures, lines, new WishPrices(JsonWatchMemory.wishes(folder.resolve("wishes.json"))),
                SmartDesk.of(setup, PAUSE));
    }

    /** What the windows of this program share. */
    public static WatchDesk of(DesktopContext context) {
        WatchDesk desk = context.research().find(WatchDesk.class).orElse(null);
        if (desk == null) {
            Clock clock = Clock.systemUTC();
            Executor nobody = task -> { };
            desk = new WatchDesk(context, clock, context.research().find(WatchHints.class).orElseGet(WatchHints::new),
                    new FiguresBook((listing, from) -> List.of(), null, FiguresBook.Store.inMemory(), clock, nobody, Duration.ZERO),
                    new DayLines((listing, request) -> List.of(), clock, nobody, Duration.ZERO), new WishPrices(WishPrices.Store.inMemory()), null);
        }
        desk.open();
        return desk;
    }

    /** How much time and movement a warrant still needs, for the card of a value; it stays away for a share. */
    ProductView product() {
        return ProductView.of(context.research(), ProductView.Size.LINE);
    }

    /** The first window finds every other part of the program installed, whatever the order they were started in. */
    private void open() {
        if (opened) return;
        opened = true;
        if (smart == null) {
            book = new PersonalBook(new SecurityNotes(SecurityNotes.Store.inMemory(), clock), wishes, null, clock);
            return;
        }
        smart.open();
        book = new PersonalBook(context.research().find(SecurityNotes.class).orElseGet(() -> new SecurityNotes(SecurityNotes.Store.inMemory(), clock)),
                wishes, context.research().find(AlertDesk.class).map(desk -> new WishAlarms(desk, clock)).orElse(null), clock);
        hints.register(new WishHints(book));
        context.research().find(EventCalendar.class).ifPresent(calendar -> {
            dates = new WatchDates(calendar, context.worker());
            hints.register(dates);
            fill(calendar);
        });
        context.research().find(SecurityNews.class).ifPresent(all -> {
            ProductLinks links = context.research().findOr(ProductLinks.class, ProductLinks.none());
            news = new WatchNews(all, links::subject, clock, context.worker(), NEWS_EVERY);
            // What a warrant is on is only found out while it is on the list already.
            links.onChange(link -> news.again());
            NewsInGerman german = german();
            news.language(german::shown);
            german.onChange(() -> news.language(german::shown));
            hints.register(news);
        });
        hints.register(new PriceHints(dates, news, smart.falls().orElse(null), context.research().find(Evidence.class).orElse(null)));
        context.research().find(AlertDesk.class).ifPresent(desk -> hints.register(new AlarmHints(desk)));
        context.research().find(IdeasDesk.class).ifPresent(desk -> hints.register(new IdeaHints(desk.ideas()::board, SmartDesk.changes(desk.ideas()),
                desk::holding, () -> context.accountOverview() != null && context.accountOverview().practising())));
        holdings();
        ConnectionController connection = context.connection();
        if (connection == null) return;
        connection.stateProperty().addListener((observable, before, state) -> connected(state));
        connected(connection.state());
    }

    private void connected(ConnectionController.State state) {
        boolean online = state == ConnectionController.State.CONNECTED;
        figures.online(online);
        lines.online(online);
        smart.online(online);
    }

    /** The calendar only knows what somebody has looked up; a list wants to know the next days without being asked. */
    private void fill(EventCalendar calendar) {
        if (!calendar.hasSources()) return;
        LocalDate today = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate();
        filling = true;
        context.worker().execute(() -> {
            try {
                // One day back: figures of last night are the reason for this morning's move.
                calendar.refresh(EventQuery.between(today.minusDays(1), today.plusDays(CALENDAR_DAYS))
                        .ofKinds(Set.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND)));
            } finally {
                filling = false;
            }
        });
    }

    private void holdings() {
        AccountOverviewController accounts = context.accountOverview();
        if (accounts == null) return;
        HoldingHints held = new HoldingHints(context.research().findOr(CurrencyRates.class, CurrencyRates.none()));
        accounts.portfolioProperty().addListener((observable, before, portfolio) -> held.held(positions(portfolio)));
        held.held(positions(accounts.portfolioProperty().get()));
        hints.register(held);
    }

    private static Map<String, HoldingHints.Holding> positions(AccountPortfolio portfolio) {
        Map<String, HoldingHints.Holding> positions = new HashMap<>();
        if (portfolio == null) return positions;
        for (AccountPosition position : portfolio.positions()) {
            if (position.instrumentId() == null || position.quantity() == null) continue;
            positions.put(position.instrumentId(), new HoldingHints.Holding(position.quantity(), position.averageCost(),
                    portfolio.currency() == null ? "" : portfolio.currency()));
        }
        return positions;
    }

    private static List<DailyBar> daily(MarketOverview overview, Listing listing, LocalDate from) {
        List<DailyBar> bars = new ArrayList<>();
        for (Candle candle : overview.history(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles()) {
            if (candle.time() == null || candle.close() == null || candle.close().signum() <= 0) continue;
            bars.add(new DailyBar(candle.time().atZone(BROKER_ZONE).toLocalDate(), candle.open(), candle.high(), candle.low(),
                    candle.close(), candle.volume()));
        }
        return bars;
    }

    /** Whether figures, lines and hints will come at all; false without the feature. */
    boolean complete() {
        return smart != null;
    }

    /** The lists that fill themselves; none without the feature. */
    SmartLists automatic() {
        return automatic;
    }

    WatchHints hints() {
        return hints;
    }

    FiguresBook figures() {
        return figures;
    }

    DayLines lines() {
        return lines;
    }

    /** What the user has noted down about the values. */
    PersonalBook book() {
        return book;
    }

    /** The dates of the values; empty without a calendar. */
    Optional<WatchDates> dates() {
        return Optional.ofNullable(dates);
    }

    /** The headlines about the values; empty without a feed. */
    Optional<WatchNews> news() {
        return Optional.ofNullable(news);
    }

    /**
     * The headlines about a value in German; nobody is asked about one that nobody reads, so only a card that shows them
     * wishes for them.
     */
    void wishGerman(WatchlistEntry entry) {
        if (news == null) return;
        // The heaviest one stands in a hint, the newest one below.
        german().wish(Stream.concat(news.about(entry).stream().limit(1), news.latest(entry).stream()).map(NewsRanking.Ranked::headline).distinct().toList());
    }

    /** Whether headlines or dates are being read right now, so that more reasons for a look may be there in a moment. */
    boolean reading() {
        return filling || news != null && news.looking();
    }

    // ── The windows ────────────────────────────────────────────

    void opened(WatchModel window) {
        windows.add(window);
    }

    void closed(WatchModel window) {
        windows.remove(window);
    }

    /** The prices the open windows have for these listings at the moment. */
    Map<ListingId, MarketDataSnapshot> prices(Collection<Listing> listings) {
        Map<ListingId, MarketDataSnapshot> prices = new HashMap<>();
        for (Listing listing : listings) for (WatchModel window : windows) window.price(listing.id()).ifPresent(price -> prices.put(listing.id(), price));
        return prices;
    }

    /** A card that says what was written down about a value or deleted, with the way back on it. */
    void offerBack(Watched value, String done, Runnable back) {
        context.research().find(NoticeCenter.class).ifPresent(cards -> cards.mention(new Notice("watch-note-" + value.key(), Notice.Kind.INFO, done,
                value.entry().instrumentName(), value.instrument(), now().toInstant(), null).offering(Notice.Action.of("Rückgängig", back)), false));
    }

    private NewsInGerman german() {
        return context.research().findOr(NewsInGerman.class, NewsInGerman.none());
    }

    ZonedDateTime now() {
        return clock.instant().atZone(ZoneId.systemDefault());
    }

    /**
     * Everything known about a value at this moment, its hints included. From memory, so it may be asked at any time.
     *
     * @param before what was known until now; null for a value that has just come. Its price stays, one that was only
     *               remembered is looked up again
     */
    Watched look(WatchlistEntry entry, Watched before) {
        ZonedDateTime now = now();
        NextDate next = dates == null ? null : dates.next(entry, now).orElse(null);
        WatchFigures known = figures.of(entry.listing()).orElse(null);
        boolean delivered = before != null && before.price() != null && !before.remembered();
        MarketDataSnapshot price = delivered ? before.price() : known == null ? null : known.remembered(entry.listing());
        Watched value = new Watched(entry, price, known, next, book.of(entry), List.of(), now);
        return value.withHints(hints.of(value));
    }

    @Override public void close() {
        if (smart == null) return;
        smart.close();
        figures.close();
        lines.close();
    }
}
