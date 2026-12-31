package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.BranchMeasure;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.indexes.BranchBoard;
import com.aresstack.aitrader.application.indexes.BranchBoard.Home;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.informer.MarketDataUpdates;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BinaryOperator;
import java.util.function.Function;

/**
 * What the lists of the market overview and the advisors know about indexes and lines of business, the same for both: which
 * there are, what is in them, their stored days and those of their companies.
 *
 * <p>The indexes are one group whose days the {@link HistoryKeeper} keeps like those of any market, and so are the
 * companies of each index, of each place and of each line of business there; the ones that can be chosen as a market anyway,
 * such as the DAX, are that market. May be used from any thread; listeners are called on the thread that brought the news.
 */
public final class IndexDesk {
    /**
     * The lines of business of a place and what each of them is measured by.
     *
     * @param measures in alphabetical order
     */
    record Branches(BranchBoard board, List<BranchMeasure> measures) {
        Branches {
            measures = List.copyOf(measures);
        }
    }

    /** What the lines of business were worked out from; as long as these are the same objects the result is the same. */
    private record Basis(MarketMap map, MarketFacts indexes, MarketFacts companies) {
        boolean is(Basis other) {
            return other != null && map == other.map && indexes == other.indexes && companies == other.companies;
        }
    }

    /** The newest result for one place; guarded by itself. */
    private static final class Worked {
        private Basis basis;
        private Branches found;
        private boolean busy;
    }

    /** Begins the ids of the groups: one for all indexes, one for the companies of each, of a place and of a line of business there. */
    private static final String GROUP = "index:";
    static final String ALL = GROUP + "all";
    private static final String HOME = GROUP + "home:", BRANCH = GROUP + "branch:";
    /** The days of more companies than this are not read only because somebody looks at their index. */
    private static final int MOST = 600;
    /** So many places are kept worked out. */
    private static final int PLACES = 12;

    private final IndexDirectory directory;
    private final IndexAutoUpdate updates;
    private final IndexUniverses universes;
    private final StockDesk stocks;
    private final Executor worker;
    private final Runnable regrouped;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final BinaryOperator<String> names;
    private final Function<String, Optional<Classified>> businesses;
    private final Clock clock;
    /** By the place and what is chosen for it; those nobody has looked at for the longest time make room. */
    private final Map<List<Object>, Worked> worked = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<List<Object>, Worked> eldest) {
            return size() > PLACES;
        }
    });
    private final Map<String, Home> homes = new ConcurrentHashMap<>();
    private volatile MarketMap map;
    /** What the whole program calls a company, which is not always what an index does; by its ISIN. */
    private volatile Map<String, String> called = Map.of();
    private volatile List<Company> bestKnown = List.of();
    /** Guarded by this. */
    private boolean building, again;

    /**
     * @param directory  null without collected indexes
     * @param updates    keeps the lists of the companies current; null where nobody can
     * @param universes  the indexes that are markets of their own
     * @param stocks     reads the prices; null without a broker
     * @param names      what the program calls the company with an ISIN and the name its index has for it
     * @param businesses the sector and industry of a company by its ISIN
     */
    IndexDesk(IndexDirectory directory, IndexAutoUpdate updates, IndexUniverses universes, StockDesk stocks, BinaryOperator<String> names,
              Function<String, Optional<Classified>> businesses, Clock clock, Executor worker) {
        this.directory = directory;
        this.updates = updates;
        this.universes = universes;
        this.stocks = stocks;
        this.names = names;
        this.businesses = businesses;
        this.clock = clock;
        this.worker = worker;
        regrouped = stocks == null ? () -> { } : stocks.markets().beside(GROUP, this::group);
        if (directory != null) directory.observe(event -> {
            if (map != null && (event instanceof IndexDirectory.Event.CatalogUpdated || event instanceof IndexDirectory.Event.CompositionUpdated)) build();
        });
        if (stocks != null) stocks.listen(new StockDesk.Listener() {
            @Override public void changed(String market) {
                if (market.startsWith(GROUP) || offered(market)) tell();
            }

            @Override public void progressed(HistoryKeeper.Progress progress) {
                if (progress.groupId().startsWith(GROUP) || offered(progress.groupId())) tell();
            }
        });
    }

    /** The one of the application; without its features one that knows the indexes and no prices. */
    static IndexDesk of(DesktopContext context) {
        return (context.research() == null ? Optional.<IndexDesk>empty() : context.research().find(IndexDesk.class))
                .orElseGet(() -> create(context, new ResearchServices(), Clock.systemDefaultZone()));
    }

    /** @param services where the state of the markets and the sectors of the companies are, as far as there are any */
    static IndexDesk create(DesktopContext context, ResearchServices services, Clock clock) {
        MarketOverview market = context.overview();
        return new IndexDesk(context.indices(), MarketDataUpdates.of(context).orElse(null), services.find(IndexUniverses.class).orElse(null), services.find(StockDesk.class).orElse(null),
                (isin, name) -> market == null ? name : market.commonName(new Instrument(isin, name, "", "", isin, "", BigDecimal.ONE, List.of())),
                services.find(StockSectors.class).orElseGet(StockSectors::new)::find, clock, context.worker());
    }

    void listen(Runnable listener) {
        listeners.add(listener);
    }

    void forget(Runnable listener) {
        listeners.remove(listener);
    }

    private void tell() {
        listeners.forEach(Runnable::run);
    }

    /** Null where nobody can bring other lists. */
    IndexAutoUpdate updates() {
        return updates;
    }

    Clock clock() {
        return clock;
    }

    // ── Which indexes there are ─────────────────────────────────

    /** The indexes with their companies; empty until they are read for the first time, which begins with this call. */
    MarketMap map() {
        MarketMap known = map;
        if (known != null) return known;
        build();
        return MarketMap.empty();
    }

    /** The same, read here when nobody has read it yet; for worker threads. */
    MarketMap read() {
        MarketMap known = map;
        if (known != null || directory == null) return known == null ? MarketMap.empty() : known;
        MarketMap next = MarketMap.of(directory.catalog(), directory::composition, businesses);
        take(next);
        return next;
    }

    /** Reads files, so it happens in the background; what arrives meanwhile is read once more. */
    private void build() {
        if (directory == null) return;
        synchronized (this) {
            if (building) {
                again = true;
                return;
            }
            building = true;
        }
        try {
            worker.execute(this::collect);
        } catch (RejectedExecutionException ending) {
            synchronized (this) {
                building = false;
            }
        }
    }

    private void collect() {
        while (true) {
            synchronized (this) {
                again = false;
            }
            try {
                take(MarketMap.of(directory.catalog(), directory::composition, businesses));
            } catch (RuntimeException unreadable) {
                System.getLogger(IndexDesk.class.getName()).log(System.Logger.Level.WARNING, "Indizes nicht lesbar: " + unreadable.getMessage(), unreadable);
            }
            synchronized (this) {
                if (again) continue;
                building = false;
                return;
            }
        }
    }

    private void take(MarketMap next) {
        Map<String, String> now = new HashMap<>();
        for (Company company : next.companies()) now.put(company.isin(), names.apply(company.isin(), company.name()));
        called = now;
        InstrumentDirectory known = InstrumentDirectory.bundled();
        bestKnown = next.companies().stream().sorted(Comparator.comparingInt(company -> known.place(company.isin()))).toList();
        map = next;
        regrouped.run();
        tell();
    }

    /** What the program calls a company. */
    String name(Company company) {
        return called.getOrDefault(company.isin(), company.name());
    }

    /** The companies a choice leaves, the best known first: of thousands nobody looks for the one that begins with a number. */
    List<Company> companies(MarketMap.Filter filter) {
        Set<String> left = new HashSet<>();
        for (Company company : map().companies(filter)) left.add(company.isin());
        return bestKnown.stream().filter(company -> left.contains(company.isin())).toList();
    }

    // ── Lines of business ───────────────────────────────────────

    /**
     * The lines of business at the place a choice means, as far as they are worked out. What is new since then is worked out
     * in the background, and the listeners are told; until then the last result stays.
     */
    Optional<Branches> branches(Filter filter) {
        MarketMap known = map();
        if (known.isEmpty()) return Optional.empty();
        Home home = home(known, filter);
        Worked place = worked.computeIfAbsent(Arrays.asList(home, filter.region(), filter.country(), filter.area().orElse(null)), unknown -> new Worked());
        synchronized (place) {
            if (!place.busy && !basis(home).is(place.basis)) {
                place.busy = true;
                try {
                    worker.execute(() -> work(place, home, filter));
                } catch (RejectedExecutionException ending) {
                    place.busy = false;
                }
            }
            return Optional.ofNullable(place.found);
        }
    }

    /** Which place a choice means. */
    Home home(Filter filter) {
        return home(map(), filter);
    }

    private Home home(MarketMap known, Filter filter) {
        Home home = Home.of(filter, known);
        homes.put(home.name(), home);
        return home;
    }

    private Basis basis(Home home) {
        return new Basis(map(), prices().orElse(null), prices(home).orElse(null));
    }

    private void work(Worked place, Home home, Filter filter) {
        Basis basis = basis(home);
        Branches found = null;
        try {
            BranchBoard board = BranchBoard.of(basis.map(), filter);
            found = new Branches(board, BranchMeasure.of(board,
                    isin -> basis.indexes() == null ? null : basis.indexes().find(isin).orElse(null), basis.companies()));
        } catch (RuntimeException failure) {
            System.getLogger(IndexDesk.class.getName()).log(System.Logger.Level.WARNING, "Branchen nicht berechnet: " + failure.getMessage(), failure);
        }
        synchronized (place) {
            // Also after a failure: the same basis would only fail again.
            place.basis = basis;
            if (found != null) place.found = found;
            place.busy = false;
        }
        tell();
    }

    /** The group the companies of a place are kept as, whose prices stand for it. */
    private String market(Home home) {
        List<String> known = home.known(map());
        return known.size() == 1 && home.wider().isEmpty() ? known.getFirst() : HOME + home.name();
    }

    private static String companies(Home home, String branch) {
        return BRANCH + home.name() + ":" + branch;
    }

    /** The companies of a place as far as they are read, and those of a line of business there. */
    private Optional<MarketFacts> prices(Home home) {
        return stocks == null ? Optional.empty() : stocks.facts(market(home));
    }

    Optional<MarketFacts> prices(Home home, String branch) {
        return stocks == null ? Optional.empty() : stocks.facts(companies(home, branch));
    }

    Optional<HistoryKeeper.Progress> progress(Home home) {
        return stocks == null ? Optional.empty() : stocks.progress(market(home));
    }

    Optional<HistoryKeeper.Progress> progress(Home home, String branch) {
        return stocks == null ? Optional.empty() : stocks.progress(companies(home, branch));
    }

    /** A window shows the lines of business of this place; null for none any more. */
    void show(String owner, Home home) {
        if (stocks == null) return;
        if (home == null) stocks.hide(owner + ":home");
        else stocks.show(owner + ":home", market(home));
    }

    /** A window shows the companies of this line of business as well. */
    void show(String owner, Home home, String branch) {
        if (stocks != null) stocks.show(owner + ":companies", companies(home, branch));
    }

    // ── Their days ──────────────────────────────────────────────

    private Optional<HistoryGroup> group(String id) {
        MarketMap known = map;
        if (known == null) return Optional.empty();
        if (id.startsWith(HOME)) return Optional.ofNullable(homes.get(id.substring(HOME.length()))).flatMap(home -> group(id, home.name(), home.priced(known)));
        if (id.startsWith(BRANCH)) {
            int colon = id.lastIndexOf(':');
            String branch = id.substring(colon + 1);
            Map<String, String> companies = new LinkedHashMap<>();
            Optional.ofNullable(homes.get(id.substring(BRANCH.length(), colon))).ifPresent(home ->
                    BranchBoard.companies(known, home, branch).forEach(company -> companies.put(company.isin(), company.name())));
            return companies.size() > MOST ? Optional.empty() : group(id, branch, companies);
        }
        if (id.equals(ALL)) {
            IndexGuide guide = IndexGuide.bundled();
            // The best known first: their days are read first.
            List<HistoryGroup.Member> all = known.indexes().stream().filter(entry -> !entry.index().isin().isBlank())
                    .sorted(Comparator.comparingInt((IndexEntry entry) -> guide.about(entry.index().isin()).map(about -> about.place() + (about.main() ? 0 : guide.size())).orElse(-1)))
                    .map(entry -> new HistoryGroup.Member(entry.index().isin(), entry.name(), Subject.INDEXES)).toList();
            return all.isEmpty() ? Optional.empty() : Optional.of(new HistoryGroup(ALL, "Indizes", all));
        }
        return known.index(id.substring(GROUP.length())).filter(entry -> entry.composition() != null && entry.composition().members().size() <= MOST)
                .map(entry -> new HistoryGroup(id, entry.name(), entry.composition().members().stream().filter(member -> member.isin() != null && !member.isin().isBlank())
                        .map(member -> stocks.markets().share(member.isin(), member.name())).toList())).filter(group -> !group.members().isEmpty());
    }

    private Optional<HistoryGroup> group(String id, String name, Map<String, String> companies) {
        return companies.isEmpty() ? Optional.empty()
                : Optional.of(new HistoryGroup(id, name, companies.entrySet().stream().map(company -> stocks.markets().share(company.getKey(), company.getValue())).toList()));
    }

    /** The group the companies of an index are kept as. */
    String companies(IndexEntry entry) {
        if (universes != null) {
            for (IndexUniverses.Definition market : universes.definitions()) if (market.index().equalsIgnoreCase(entry.index().name())) return market.code();
        }
        return GROUP + entry.index().isin();
    }

    private boolean offered(String market) {
        return universes != null && universes.definition(market).isPresent();
    }

    /** A window shows the list; the days of the indexes are collected first. */
    void show(String owner) {
        if (stocks != null) stocks.show(owner, ALL);
    }

    /** A window shows the companies of this index as well. */
    void show(String owner, IndexEntry entry) {
        if (stocks != null) stocks.show(owner + ":companies", companies(entry));
    }

    /** A window shows the companies of all indexes: the stored days of every market that is kept anyway are part of it. */
    void showAll() {
        if (stocks != null && universes != null) universes.definitions().forEach(market -> stocks.need(market.code()));
    }

    void hide(String owner) {
        if (stocks == null) return;
        stocks.hide(owner);
        stocks.hide(owner + ":home");
        stocks.hide(owner + ":companies");
    }

    /** The indexes with their days as far as they are read. */
    Optional<MarketFacts> prices() {
        return stocks == null ? Optional.empty() : stocks.facts(ALL);
    }

    Optional<StockFacts> index(String isin) {
        return prices().flatMap(all -> all.find(isin));
    }

    /** The companies of an index with their days as far as they are read. */
    Optional<MarketFacts> prices(IndexEntry entry) {
        return stocks == null ? Optional.empty() : stocks.facts(companies(entry));
    }

    /** Every company whose days are known, by its ISIN. */
    Map<String, StockFacts> known() {
        return stocks == null ? new HashMap<>() : stocks.all();
    }

    Optional<HistoryKeeper.Progress> progress() {
        return stocks == null ? Optional.empty() : stocks.progress(ALL);
    }

    Optional<HistoryKeeper.Progress> progress(IndexEntry entry) {
        return stocks == null ? Optional.empty() : stocks.progress(companies(entry));
    }

    /** Where the price of a company is read, the same venue for every window. */
    HomeMarket home(Company company) {
        return stocks == null ? HomeMarket.GERMANY : stocks.markets().share(company.isin(), company.name()).market();
    }

    /** For the tools: the state of the shared prices. */
    StockDesk stocks() {
        return stocks;
    }
}
