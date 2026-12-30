package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.DemoMode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The shares ideas are looked for in: the members of the collected indexes and what the user has on the watchlists,
 * a warrant there standing for the share behind it. The members' prices are read from disk, where the one collector
 * of the application keeps them; only a share outside every index is asked for here.
 */
final class MarketShares implements IdeaMarkets {
    /** An index is only compared with; a few years are enough for every yardstick. */
    private static final int INDEX_SESSIONS = 1_300;

    private record Benchmark(String isin, String name) {
    }

    private final ResearchServices services;
    private final Supplier<List<Watchlist>> lists;
    private final Function<Instrument, String> commonName;
    private final Function<IdeaSecurity, Optional<DailySeries>> broker;
    private volatile Map<String, IdeaSecurity> members = Map.of();

    /**
     * @param commonName the name everybody knows an instrument by
     * @param broker     daily prices of a security the collected ones do not cover
     */
    MarketShares(ResearchServices services, Supplier<List<Watchlist>> lists, Function<Instrument, String> commonName,
                 Function<IdeaSecurity, Optional<DailySeries>> broker) {
        this.services = services;
        this.lists = lists;
        this.commonName = commonName;
        this.broker = broker;
    }

    @Override public List<Market> choices() {
        List<Market> known = new ArrayList<>();
        services.find(IndexUniverses.class).ifPresent(universes -> {
            for (IndexUniverses.Definition market : universes.definitions()) {
                if (universes.find(market.code()).isPresent()) known.add(new Market(market.code(), market.label(), market.market().id()));
            }
        });
        return known;
    }

    @Override public List<IdeaSecurity> securities(IdeaPreferences preferences) {
        Map<String, IdeaSecurity> known = members();
        Map<String, IdeaSecurity> all = new LinkedHashMap<>();
        services.find(IndexUniverses.class).ifPresent(universes -> {
            for (String code : preferences.markets()) {
                universes.find(code).ifPresent(universe -> {
                    for (IndexMember member : universe.members()) {
                        IdeaSecurity security = known.get(key(member.isin()));
                        if (security != null) all.putIfAbsent(security.key(), security);
                    }
                });
            }
        });
        if (preferences.ownLists()) {
            for (Watchlist list : lists.get()) {
                // A list that mirrors an index adds nothing the choice of markets does not say.
                if (list.index().isEmpty()) for (WatchlistEntry entry : list.entries()) own(entry).ifPresent(security -> all.putIfAbsent(security.key(), security));
            }
        }
        return List.copyOf(all.values());
    }

    /** Every member of every collected index at its first home: New York before Xetra before the rest of the euro area. */
    private Map<String, IdeaSecurity> members() {
        Map<String, IdeaSecurity> all = new LinkedHashMap<>();
        services.find(IndexUniverses.class).ifPresent(universes -> {
            for (IndexUniverses.Definition market : universes.definitions()) {
                universes.find(market.code()).ifPresent(universe -> {
                    for (IndexMember member : universe.members()) {
                        String isin = key(member.isin());
                        if (!isin.isEmpty()) all.computeIfAbsent(isin, key -> known(key, member.name(), market.market()));
                    }
                });
            }
        });
        members = Map.copyOf(all);
        return all;
    }

    private static String key(String isin) {
        return isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
    }

    /** What is on a watchlist as a share; a product stands for its underlying, everything else is left out. */
    private Optional<IdeaSecurity> own(WatchlistEntry entry) {
        Instrument instrument = new Instrument(entry.listing().instrumentId(), entry.instrumentName(), "", "", entry.isin(), entry.wkn(), null, List.of());
        ProductLink link = services.findOr(ProductLinks.class, ProductLinks.none()).find(instrument);
        if (link.product() && !link.known()) return Optional.empty();
        Instrument share = link.subject();
        return share.isin().isBlank() || share.isIndex() ? Optional.empty() : Optional.of(of(share));
    }

    /** A security of the broker as the ideas name it, wherever it is at home. */
    IdeaSecurity of(Instrument instrument) {
        if (members.isEmpty()) members();
        String isin = key(instrument.isin());
        IdeaSecurity member = members.get(isin);
        if (member != null) return member;
        HomeMarket home = instrument.isIndex() ? Subject.INDEXES : isin.startsWith("US") ? HomeMarket.US : HomeMarket.GERMANY;
        if (isin.isEmpty()) {
            String currency = instrument.currency() == null || instrument.currency().isBlank() ? home.currency() : instrument.currency();
            return new IdeaSecurity("", instrument.id(), instrument.symbol(), commonName.apply(instrument), currency, home.id(), "");
        }
        IdeaSecurity share = known(isin, instrument.name(), home);
        // The broker's id opens its own price history, should the collected ones not cover the share.
        return new IdeaSecurity(isin, instrument.id(), share.symbol(), share.name(), share.currency(), share.market(), share.sector());
    }

    private IdeaSecurity known(String isin, String name, HomeMarket home) {
        Optional<DemoCompanies.Company> invented = DemoMode.active() ? DemoCompanies.byIsin(isin) : Optional.empty();
        Instrument instrument = invented.map(DemoCompanies.Company::instrument)
                .orElseGet(() -> new Instrument(isin, name, "", "", isin, "", null, List.of()));
        String symbol = invented.isPresent() ? instrument.symbol()
                : services.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).filter(match -> match.known() && match.certain())
                        .map(match -> match.symbol()).orElse("");
        String sector = invented.map(DemoCompanies.Company::sector).orElseGet(() -> CompanyDirectory.bundled().industryOf(isin));
        return new IdeaSecurity(isin, invented.isPresent() ? instrument.id() : "", symbol, commonName.apply(instrument), home.currency(), home.id(), sector);
    }

    @Override public Optional<Bars> bars(IdeaSecurity security) {
        return series(security).map(series -> new Bars(series.bars(), series.homeListing()));
    }

    /** The daily prices with the venue they come from; may take a moment for a share outside every index. */
    Optional<DailySeries> series(IdeaSecurity security) {
        DailyHistory history = services.find(DailyHistory.class).orElse(null);
        if (history == null || security.isin().isEmpty()) return broker.apply(security);
        HomeMarket home = home(security.market());
        if (members.containsKey(security.isin())) return history.stored(security.isin(), home).filter(MarketShares::filled);
        Optional<DailySeries> collected;
        try {
            // Asks the source at most once for each finished trading day and answers from disk without a connection.
            collected = history.series(security.isin(), security.name(), home, HistoryKeeper.ALL_SESSIONS).filter(MarketShares::filled);
        } catch (RuntimeException unreachable) {
            collected = history.stored(security.isin(), home).filter(MarketShares::filled);
        }
        return collected.isPresent() ? collected : broker.apply(security);
    }

    private static boolean filled(DailySeries series) {
        return !series.bars().isEmpty();
    }

    HomeMarket home(String id) {
        if (Subject.INDEXES.id().equals(id)) return Subject.INDEXES;
        return services.find(IndexUniverses.class).flatMap(universes -> universes.definitions().stream().map(IndexUniverses.Definition::market)
                .filter(market -> market.id().equals(id)).findFirst()).orElse("us".equals(id) ? HomeMarket.US : HomeMarket.GERMANY);
    }

    @Override public List<DailyBar> index(String homeMarket) {
        DailyHistory history = services.find(DailyHistory.class).orElse(null);
        if (history == null) return List.of();
        Benchmark benchmark = benchmark(homeMarket);
        try {
            return history.series(benchmark.isin(), benchmark.name(), Subject.INDEXES, INDEX_SESSIONS).map(DailySeries::bars).orElse(List.of());
        } catch (RuntimeException unreachable) {
            return history.stored(benchmark.isin(), Subject.INDEXES).map(DailySeries::bars).orElse(List.of());
        }
    }

    @Override public String indexName(String homeMarket) {
        return benchmark(homeMarket).name();
    }

    private static Benchmark benchmark(String homeMarket) {
        boolean american = HomeMarket.US.id().equals(homeMarket);
        if (DemoMode.active()) {
            Instrument index = american ? DemoIndexes.US_INSTRUMENT : DemoIndexes.INSTRUMENT;
            return new Benchmark(index.isin(), index.name());
        }
        if (american) return new Benchmark("US6488151084", "S&P 500");
        return HomeMarket.GERMANY.id().equals(homeMarket) ? new Benchmark("DE0008469008", "DAX") : new Benchmark("EU0009658145", "Euro Stoxx 50");
    }
}
