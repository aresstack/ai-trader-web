package demo.ui.fx.watchlist;

import com.aresstack.aitrader.adapter.local.watchlist.JsonWatchMemory;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.watchlist.WatchDates;
import com.aresstack.aitrader.application.watchlist.WatchFalls;
import com.aresstack.aitrader.application.watchlist.smart.DepotList;
import com.aresstack.aitrader.application.watchlist.smart.EntryFinder;
import com.aresstack.aitrader.application.watchlist.smart.IdeasList;
import com.aresstack.aitrader.application.watchlist.smart.MoversList;
import com.aresstack.aitrader.application.watchlist.smart.RecentList;
import com.aresstack.aitrader.application.watchlist.smart.RecentlyViewed;
import com.aresstack.aitrader.application.watchlist.smart.ReportsList;
import com.aresstack.aitrader.application.watchlist.smart.SmartLists;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The lists that fill themselves and what they rest on: what lies in the depot, what the user has looked at, what moves, what
 * reports soon, and what the program would look at itself. There is one for the whole program.
 */
final class SmartDesk implements AutoCloseable {
    private static final Map<PullbackUniverse, TraderProfile.Market> REGIONS = Map.of(PullbackUniverse.USA, TraderProfile.Market.USA,
            PullbackUniverse.GERMANY, TraderProfile.Market.GERMANY, PullbackUniverse.EUROPE, TraderProfile.Market.EUROPE);

    private final DesktopContext context;
    private final Clock clock;
    private final SmartLists lists;
    private final EntryFinder finder;
    private final RecentlyViewed viewed;
    private final LookedAt looked;
    private WatchFalls falls;

    private SmartDesk(DesktopContext context, Clock clock, SmartLists lists, EntryFinder finder, RecentlyViewed viewed, LookedAt looked) {
        this.context = context;
        this.clock = clock;
        this.lists = lists;
        this.finder = finder;
        this.viewed = viewed;
        this.looked = looked;
    }

    /** What the user looks at is noticed from the start of the program, whether there is a watchlist on screen or not. */
    static SmartDesk of(ResearchSetup setup, Duration pause) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        Path folder = setup.folder("watchlist");
        EntryFinder finder = new EntryFinder(() -> context.watchlists().all(), new BrokerEntries(context),
                JsonWatchMemory.found(folder.resolve("cache").resolve("found.json")), setup.environment().clock(), context.worker(), pause);
        RecentlyViewed viewed = new RecentlyViewed(JsonWatchMemory.recent(folder.resolve("recent.json")), context.worker());
        LookedAt looked = new LookedAt(() -> services.find(ActiveDesk.class).orElse(null), viewed);
        return new SmartDesk(context, setup.environment().clock(), new SmartLists(JsonWatchMemory.hidden(folder.resolve("lists.json"))), finder, viewed, looked);
    }

    SmartLists lists() {
        return lists;
    }

    /** Stocks that have fallen; empty when nobody looks for them. */
    Optional<WatchFalls> falls() {
        return Optional.ofNullable(falls);
    }

    /** Offer the lists. Every other part of the program is installed by now; one that is missing takes its list with it. */
    void open() {
        ResearchServices services = context.research();
        services.find(PullbackRadar.class).ifPresent(radar -> falls = new WatchFalls(radar, this::worthALook, clock, context.worker()));
        Holdings holdings = services.find(Holdings.class).orElse(null);
        if (holdings != null) lists.register(new DepotList(holdings, finder));
        lists.register(new RecentList(viewed));
        lists.register(new MoversList(context.watchlists()));
        services.find(EventCalendar.class).ifPresent(calendar -> lists.register(new ReportsList(context.watchlists(), holdings, finder,
                new WatchDates(calendar, context.worker()), () -> clock.instant().atZone(ZoneId.systemDefault()).toLocalDate())));
        Optional<TradeIdeas> ideas = services.find(IdeasDesk.class).map(IdeasDesk::ideas);
        if (ideas.isEmpty() && falls == null) return;
        Supplier<IdeaBoard> board = ideas.<Supplier<IdeaBoard>>map(found -> found::board).orElse(IdeaBoard::empty);
        lists.register(new IdeasList(board, ideas.map(SmartDesk::changes).orElse(listener -> () -> { }), falls, finder));
    }

    /** How somebody hears of new ideas. */
    static Function<Runnable, Subscription> changes(TradeIdeas ideas) {
        return listener -> ideas.listen(listener)::run;
    }

    /** The stocks that are worth a look at this time of day, among the markets the user trades in. */
    private PullbackUniverse worthALook() {
        PullbackUniverse now = PullbackUniverse.byClock(clock.instant());
        Set<TraderProfile.Market> traded = context.research().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).markets();
        if (traded.isEmpty() || traded.contains(REGIONS.get(now))) return now;
        return List.of(PullbackUniverse.USA, PullbackUniverse.GERMANY, PullbackUniverse.EUROPE).stream()
                .filter(region -> traded.contains(REGIONS.get(region))).findFirst().orElse(now);
    }

    void online(boolean connected) {
        finder.online(connected);
    }

    @Override public void close() {
        looked.close();
        finder.close();
    }
}
