package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.informer.MarketDataUpdates;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BinaryOperator;

/**
 * What the index list of the market overview and the advisors know about indexes, the same for both: which there are, what
 * is in them, and the stored days of the indexes and of their companies.
 *
 * <p>The indexes are one group whose days the {@link HistoryKeeper} keeps like those of any market, and so are the
 * companies of each index; the ones that can be chosen as a market anyway, such as the DAX, are that market. May be used
 * from any thread; listeners are called on the thread that brought the news.
 */
public final class IndexDesk {
    /** Begins the ids of the groups: one for all indexes, and one for the companies of each. */
    private static final String GROUP = "index:";
    static final String ALL = GROUP + "all";
    /** The days of more companies than this are not read only because somebody looks at their index. */
    private static final int MOST = 600;

    private final IndexDirectory directory;
    private final IndexAutoUpdate updates;
    private final IndexUniverses universes;
    private final StockDesk stocks;
    private final Executor worker;
    private final Runnable regrouped;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final BinaryOperator<String> names;
    private final Clock clock;
    private volatile MarketMap map;
    /** What the whole program calls a company, which is not always what an index does; by its ISIN. */
    private volatile Map<String, String> called = Map.of();
    private volatile List<Company> bestKnown = List.of();
    /** Guarded by this. */
    private boolean building, again;

    /**
     * @param directory null without collected indexes
     * @param updates   keeps the lists of the companies current; null where nobody can
     * @param universes the indexes that are markets of their own
     * @param stocks    reads the prices; null without a broker
     * @param names     what the program calls the company with an ISIN and the name its index has for it
     */
    IndexDesk(IndexDirectory directory, IndexAutoUpdate updates, IndexUniverses universes, StockDesk stocks, BinaryOperator<String> names, Clock clock, Executor worker) {
        this.directory = directory;
        this.updates = updates;
        this.universes = universes;
        this.stocks = stocks;
        this.names = names;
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
                .orElseGet(() -> create(context, null, null, Clock.systemDefaultZone()));
    }

    static IndexDesk create(DesktopContext context, IndexUniverses universes, StockDesk stocks, Clock clock) {
        MarketOverview market = context.overview();
        return new IndexDesk(context.indices(), MarketDataUpdates.of(context).orElse(null), universes, stocks,
                (isin, name) -> market == null ? name : market.commonName(new Instrument(isin, name, "", "", isin, "", BigDecimal.ONE, List.of())), clock, context.worker());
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
        MarketMap next = MarketMap.of(directory.catalog(), directory::composition);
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
                take(MarketMap.of(directory.catalog(), directory::composition));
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

    // ── Their days ──────────────────────────────────────────────

    private Optional<HistoryGroup> group(String id) {
        MarketMap known = map;
        if (known == null) return Optional.empty();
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
