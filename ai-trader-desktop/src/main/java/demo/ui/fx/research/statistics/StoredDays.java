package demo.ui.fx.research.statistics;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.analysis.statistics.IndustryMeasure;
import com.aresstack.aitrader.analysis.statistics.LocalSecurityStatistics;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.briefing.Surroundings.Benchmark;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The daily prices the application has stored, as the statistics want them. Shares are only read from disk; the few
 * indexes that stand for a market are read from the broker when their days are missing or old, and are kept where the
 * globe and the pullback radar keep them, so nobody loads them twice.
 */
final class StoredDays implements LocalSecurityStatistics.Source {
    /** The running day and days without trade are left out, so a few more are read. */
    private static final int SPARE = 10;
    /** The members of an index are read from files and change a few times a year. */
    private static final Duration LISTS = Duration.ofMinutes(5);
    private static final String EUROPE = "estoxx50";

    private final ResearchServices services;
    private final StoredDividends dividends;
    private final Supplier<IndexCatalog> catalog;
    private final Clock clock;
    private final boolean demo;
    /** The classified shares of every market; guarded by this. */
    private Map<String, List<Classified>> shares = Map.of();
    private Instant sharesUntil = Instant.MIN;

    /** @param catalog the known indexes; may supply null */
    StoredDays(ResearchServices services, StoredDividends dividends, Supplier<IndexCatalog> catalog, Clock clock, boolean demo) {
        this.services = services;
        this.dividends = dividends;
        this.catalog = catalog;
        this.clock = clock;
        this.demo = demo;
    }

    @Override public Optional<HomeMarket> home(String isin) {
        DailyHistory history = services.find(DailyHistory.class).orElse(null);
        if (history == null) return Optional.empty();
        HomeMarket foreign = null;
        for (HomeMarket market : homes()) {
            Optional<DailySeries> stored = history.stored(isin, market, 1);
            // An index has no home venue; its folder is the home.
            if (stored.isPresent() && (stored.get().homeListing() || market.equals(Subject.INDEXES))) return Optional.of(market);
            if (stored.isPresent() && foreign == null) foreign = market;
        }
        return Optional.ofNullable(foreign);
    }

    /** New York before Xetra before the rest of the euro area, as an index may list a share that is at home elsewhere. */
    private Set<HomeMarket> homes() {
        Set<HomeMarket> homes = new LinkedHashSet<>(List.of(HomeMarket.US, HomeMarket.GERMANY));
        services.find(IndexUniverses.class).ifPresent(universes -> universes.definitions().forEach(index -> homes.add(index.market())));
        homes.add(Subject.INDEXES);
        return homes;
    }

    @Override public Optional<PriceHistory> days(String isin, HomeMarket market, int sessions) {
        return services.find(DailyHistory.class).flatMap(history -> history.stored(isin, market, sessions + SPARE))
                .map(series -> clean(series, series.name(), market));
    }

    private PriceHistory clean(DailySeries series, String name, HomeMarket market) {
        // A bar read during trading hours is not the last word, even when the day is over by now.
        LocalDate unfinished = SessionTimes.lastFinalDay(market, series.checkedAt()).plusDays(1);
        List<PriceHistory.Dividend> known = market.equals(Subject.INDEXES) ? List.of() : dividends.of(series.isin(), series.listing().currency());
        return PriceHistory.of(series.isin(), name, Situation.Market.of(market.id()), series.bars(), unfinished, known);
    }

    @Override public Optional<PriceHistory> index(HomeMarket market, int sessions) {
        return benchmark(market).flatMap(index -> services.find(DailyHistory.class).flatMap(history -> {
            Optional<DailySeries> stored = history.stored(index.isin(), Subject.INDEXES, sessions + SPARE);
            Optional<DailySeries> series = stored.filter(known -> enough(known, sessions)).isPresent() ? stored
                    : history.series(index.isin(), index.name(), Subject.INDEXES, sessions + SPARE);
            return series.map(known -> clean(known.newest(sessions + SPARE), index.name(), Subject.INDEXES));
        }));
    }

    /** Whether the stored days reach far enough back and up to the last day that is over. */
    private boolean enough(DailySeries stored, int sessions) {
        LocalDate over = SessionTimes.lastFinalDay(Subject.INDEXES, clock.instant());
        return stored.bars().size() >= sessions && stored.last().filter(bar -> !bar.session().isBefore(over)).isPresent()
                && !SessionTimes.lastFinalDay(Subject.INDEXES, stored.checkedAt()).isBefore(over);
    }

    private Optional<Benchmark> benchmark(HomeMarket market) {
        if (market.id().equals(HomeMarket.US.id())) return demo ? Optional.of(new Benchmark(DemoIndexes.US_ISIN, DemoIndexes.US_NAME)) : lead("US");
        if (market.id().equals(HomeMarket.GERMANY.id())) {
            return demo ? Optional.of(new Benchmark(DemoIndexes.ALL_ISIN, DemoIndexes.INSTRUMENT.name())) : lead("DE");
        }
        IndexCatalog known = catalog.get();
        if (known == null || market.equals(Subject.INDEXES)) return Optional.empty();
        return services.find(IndexUniverses.class).flatMap(universes -> universes.definition(EUROPE)).filter(europe -> europe.market().id().equals(market.id()))
                .flatMap(europe -> known.indexes().stream().filter(index -> index.name().equalsIgnoreCase(europe.index())).findFirst()
                        .map(index -> new Benchmark(index.isin(), europe.label())));
    }

    private static Optional<Benchmark> lead(String country) {
        return LeadIndexes.bundled().stream().filter(index -> index.countryCode().equals(country)).findFirst()
                .map(index -> new Benchmark(index.isin(), index.name()));
    }

    @Override public Optional<LocalSecurityStatistics.Industry> industry(String isin, HomeMarket market) {
        Optional<Classified> own = services.find(StockSectors.class).flatMap(sectors -> sectors.find(isin));
        if (own.isEmpty()) return Optional.empty();
        List<String> industry = others(own.get(), market, other -> other.industry().equals(own.get().industry()));
        return Optional.of(industry.size() >= IndustryMeasure.FEWEST ? new LocalSecurityStatistics.Industry(own.get().industry(), industry)
                : new LocalSecurityStatistics.Industry(own.get().sector().label(), others(own.get(), market, other -> other.sector() == own.get().sector())));
    }

    private List<String> others(Classified share, HomeMarket market, Predicate<Classified> alike) {
        return shares(market).stream().filter(alike).map(Classified::isin).filter(isin -> !isin.equalsIgnoreCase(share.isin())).toList();
    }

    private synchronized List<Classified> shares(HomeMarket market) {
        Instant now = clock.instant();
        if (!now.isBefore(sharesUntil)) {
            Map<String, Map<String, Classified>> read = new HashMap<>();
            StockSectors sectors = services.find(StockSectors.class).orElseThrow();
            services.find(IndexUniverses.class).ifPresent(universes -> universes.definitions().forEach(index -> universes.group(index.code())
                    .ifPresent(group -> group.members().forEach(member -> sectors.find(member.isin()).ifPresent(share ->
                            read.computeIfAbsent(member.market().id(), id -> new LinkedHashMap<>()).putIfAbsent(share.isin(), share))))));
            Map<String, List<Classified>> all = new HashMap<>();
            read.forEach((id, members) -> all.put(id, new ArrayList<>(members.values())));
            shares = all;
            sharesUntil = now.plus(LISTS);
        }
        return shares.getOrDefault(market.id(), List.of());
    }
}
