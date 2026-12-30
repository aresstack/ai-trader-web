package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The markets a search, the sectors and the market map offer: the large indexes and the user's own watchlists. Also the
 * groups the {@code HistoryKeeper} collects, so a watchlist is kept as current as an index.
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
    /** Both are guarded by {@code indexes} and forgotten when an index changes. */
    private final Map<String, Optional<HistoryGroup>> indexes = new LinkedHashMap<>();
    private Map<String, HomeMarket> homes;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param directory tells when the members of an index have changed; null when they never do
     * @param lists     the user's watchlists; null without any
     */
    public StockMarkets(IndexUniverses universes, IndexDirectory directory, Watchlists lists, StockSectors sectors) {
        this.universes = universes;
        this.lists = lists;
        this.sectors = sectors;
        if (directory != null) directory.observe(event -> {
            synchronized (indexes) {
                indexes.clear();
                homes = null;
            }
            changed();
        });
        if (lists != null) lists.observe(all -> changed());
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

    /** The members of a market as the collector of daily bars reads them; empty while they are not known. */
    public Optional<HistoryGroup> group(String id) {
        if (id == null || !id.startsWith(LIST)) return index(id);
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
            if (Isin.valid(entry.isin())) members.putIfAbsent(entry.isin(), new HistoryGroup.Member(entry.isin(), entry.instrumentName(), home(entry)));
        }
        return List.copyOf(members.values());
    }

    /** Where the share of a watchlist entry is at home, whatever venue the entry shows. */
    private HomeMarket home(WatchlistEntry entry) {
        String isin = entry.isin();
        // A share an index knows is read where the index reads it, so its days are kept only once.
        HomeMarket known = homes().get(isin);
        if (known != null) return known;
        if (isin.startsWith("US") || sectors.find(isin).filter(share -> !share.symbol().isEmpty()).isPresent()
                || "USD".equals(entry.listing().currency())) return HomeMarket.US;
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
