package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The markets a search, the sectors and the market map offer: the large indexes and the user's own watchlists. Also the
 * groups the {@code HistoryKeeper} collects, so a watchlist is kept as current as an index.
 *
 * <p>A watchlist stands for the shares in it. Behind a warrant or a knock-out that is the share it refers to; funds,
 * indexes and currencies are left out.
 */
public final class StockMarkets {
    /** @param watchlist whether it is one of the user's lists */
    public record Market(String id, String label, boolean watchlist) {
        @Override public String toString() {
            return label;
        }
    }

    static final String LIST = "list:";
    /** Every member of it is in the S&P 500 too; one more entry to choose from would tell nobody anything. */
    private static final Set<String> NOT_OFFERED = Set.of("sp100");
    /** Shares at home elsewhere: the first listing in euros. */
    private static final HomeMarket EURO = new HomeMarket("eur", "Euro-Handelsplätze", "EUR", HomeMarket.GERMANY.exchangeIds(),
            HomeMarket.GERMANY.venueWords(), HomeMarket.GERMANY.zone());

    private final IndexUniverses universes;
    private final Watchlists lists;
    private final StockSectors sectors;
    private final Supplier<ProductLinks> products;
    private final AtomicBoolean asking = new AtomicBoolean();
    /** Both are guarded by {@code indexes} and forgotten when an index changes. */
    private final Map<String, Optional<HistoryGroup>> indexes = new LinkedHashMap<>();
    private Map<String, HomeMarket> homes;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** By the beginning of their ids; see {@link #beside}. */
    private final Map<String, Function<String, Optional<HistoryGroup>>> beside = new ConcurrentHashMap<>();

    /**
     * @param directory tells when the members of an index have changed; null when they never do
     * @param lists     the user's watchlists; null without any
     * @param products  knows the share behind a warrant; looked up when it is needed, because it may come later
     */
    public StockMarkets(IndexUniverses universes, IndexDirectory directory, Watchlists lists, StockSectors sectors, Supplier<ProductLinks> products) {
        this.universes = universes;
        this.lists = lists;
        this.sectors = sectors;
        this.products = products;
        if (directory != null) directory.observe(event -> {
            if (!touches(event)) return;
            synchronized (indexes) {
                indexes.clear();
                homes = null;
            }
            changed();
        });
        if (lists != null) lists.observe(all -> changed());
    }

    /** The lists of all indexes are renewed one after the other; only those of the markets on offer matter here. */
    private boolean touches(IndexDirectory.Event event) {
        return switch (event) {
            case IndexDirectory.Event.CatalogUpdated all -> true;
            case IndexDirectory.Event.CompositionUpdated one -> universes.definitions().stream()
                    .anyMatch(market -> market.index().equalsIgnoreCase(one.composition().indexName()));
            case IndexDirectory.Event.Progress running -> false;
            case IndexDirectory.Event.Failed failed -> false;
        };
    }

    /** Called on the thread that changed an index or a watchlist. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    /** The indexes whose members are known, then the watchlists that hold a share. */
    public List<Market> all() {
        List<Market> markets = new ArrayList<>();
        for (IndexUniverses.Definition definition : universes.definitions()) {
            if (!NOT_OFFERED.contains(definition.code()) && index(definition.code()).isPresent()) {
                markets.add(new Market(definition.code(), definition.label(), false));
            }
        }
        if (lists != null) {
            for (Watchlist list : lists.all()) if (!members(list).isEmpty()) markets.add(new Market(LIST + list.id(), list.name(), true));
        }
        return markets;
    }

    public Optional<Market> find(String id) {
        return all().stream().filter(market -> market.id().equals(id)).findFirst();
    }

    /** A market as somebody types or says it: "s&p500" and "S&P 500" are the same one. */
    public Optional<Market> named(String text) {
        String asked = letters(text);
        if (asked.isEmpty()) return Optional.empty();
        List<Market> all = all();
        return all.stream().filter(market -> market.id().equalsIgnoreCase(text.strip()) || letters(market.label()).equals(asked)).findFirst()
                .or(() -> all.stream().filter(market -> letters(market.label()).contains(asked) || asked.contains(letters(market.label()))).findFirst());
    }

    private static String letters(String text) {
        return text == null ? "" : text.toLowerCase(java.util.Locale.GERMAN).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }

    /**
     * Securities whose days are kept and read like those of a market although nobody can choose them as one, e.g. the funds of
     * the ETF screener.
     *
     * @param prefix begins the ids of these groups, e.g. "etf:"
     * @param groups the members of such a group by its whole id
     * @return to be called when the members of one of them have changed
     */
    public Runnable beside(String prefix, Function<String, Optional<HistoryGroup>> groups) {
        beside.put(prefix, groups);
        return this::changed;
    }

    /** Whether the id is that of a market and not of a group beside them. */
    boolean market(String id) {
        return id != null && beside.keySet().stream().noneMatch(id::startsWith);
    }

    /** The members of a market as the collector of daily bars reads them; empty while they are not known. */
    public Optional<HistoryGroup> group(String id) {
        if (id == null) return Optional.empty();
        for (Map.Entry<String, Function<String, Optional<HistoryGroup>>> one : beside.entrySet()) if (id.startsWith(one.getKey())) return one.getValue().apply(id);
        if (!id.startsWith(LIST)) return index(id);
        return lists == null ? Optional.empty() : lists.find(id.substring(LIST.length()))
                .map(list -> new HistoryGroup(id, list.name(), members(list))).filter(group -> !group.members().isEmpty());
    }

    private Optional<HistoryGroup> index(String code) {
        synchronized (indexes) {
            Optional<HistoryGroup> known = indexes.get(code);
            if (known != null) return known;
        }
        Optional<HistoryGroup> group = universes.group(code);
        // An index that has not been collected yet is looked for again next time.
        if (group.isPresent()) {
            synchronized (indexes) {
                indexes.put(code, group);
            }
        }
        return group;
    }

    private List<HistoryGroup.Member> members(Watchlist list) {
        Map<String, HistoryGroup.Member> members = new LinkedHashMap<>();
        for (WatchlistEntry entry : list.entries()) {
            share(entry).ifPresent(member -> members.putIfAbsent(member.isin(), member));
        }
        return List.copyOf(members.values());
    }

    /** The share an entry is about; empty for a fund, an index, or a product whose share is not known yet. */
    private Optional<HistoryGroup.Member> share(WatchlistEntry entry) {
        String isin = entry.isin();
        // Known as a share: nothing to ask.
        if (homes().containsKey(isin) || sectors.find(isin).isPresent()) return Optional.of(member(isin, entry.instrumentName(), entry.listing().currency()));
        if (isin.isEmpty() && entry.wkn().isEmpty() && entry.listing().instrumentId().isBlank()) return Optional.empty();
        ProductLink link = links().find(new InstrumentRef(entry.listing().instrumentId(), entry.wkn(), isin, entry.instrumentName()));
        if (link.product() && !link.known()) return Optional.empty();
        Instrument subject = link.subject();
        boolean itself = !link.known();
        String found = itself && !isin.isEmpty() ? isin : subject.isin();
        if (!Isin.valid(found) || SecurityForm.of(subject) != SecurityForm.STOCK) return Optional.empty();
        return Optional.of(member(found, itself ? entry.instrumentName() : subject.name(), itself ? entry.listing().currency() : subject.currency()));
    }

    private ProductLinks links() {
        ProductLinks links = products.get();
        if (links == null) return ProductLinks.none();
        // An answer that comes later may add a share to a list.
        if (asking.compareAndSet(false, true)) links.onChange(link -> changed());
        return links;
    }

    /** A share as any market reads it, so that its days are kept only once, whoever looks at it. */
    public HistoryGroup.Member share(String isin, String name) {
        return member(isin, name, "");
    }

    private HistoryGroup.Member member(String isin, String name, String currency) {
        return new HistoryGroup.Member(isin, name, home(isin, currency));
    }

    /** Where a share of a watchlist is at home, whatever venue the entry shows. */
    private HomeMarket home(String isin, String currency) {
        // A share an index knows is read where the index reads it, so its days are kept only once.
        HomeMarket known = homes().get(isin);
        if (known != null) return known;
        if (isin.startsWith("US") || sectors.find(isin).filter(share -> !share.symbol().isEmpty()).isPresent() || "USD".equals(currency)) return HomeMarket.US;
        return isin.startsWith("DE") ? HomeMarket.GERMANY : EURO;
    }

    private Map<String, HomeMarket> homes() {
        synchronized (indexes) {
            if (homes != null) return homes;
        }
        Map<String, HomeMarket> all = new HashMap<>();
        for (IndexUniverses.Definition definition : universes.definitions()) {
            index(definition.code()).ifPresent(group -> group.members().forEach(member -> all.putIfAbsent(member.isin(), member.market())));
        }
        synchronized (indexes) {
            homes = all;
        }
        return all;
    }

    /** The market a share belongs to, the first index before any watchlist. */
    public Optional<Market> of(String isin) {
        if (isin == null || isin.isBlank()) return Optional.empty();
        return all().stream().filter(market -> group(market.id())
                .filter(group -> group.members().stream().anyMatch(member -> member.isin().equals(isin))).isPresent()).findFirst();
    }

    /** Further markets of the same home, whose shares help to judge a sector. */
    static List<String> neighbours(String id) {
        return switch (id == null ? "" : id) {
            case "ndx", "dji" -> List.of("sp500");
            case "dax", "mdax", "sdax", "tecdax" -> List.of("dax", "mdax", "sdax", "tecdax");
            default -> List.of();
        };
    }
}
