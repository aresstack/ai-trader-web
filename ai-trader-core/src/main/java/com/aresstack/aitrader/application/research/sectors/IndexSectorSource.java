package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Sector boards from what the application already has: the collected index members with their
 * membership in sector indexes, and daily closing prices read through the broker connection.
 *
 * <p>One price series per member yields the returns of all periods, members are read one after
 * the other, a series is reused for a few minutes, and one load makes a limited number of
 * requests, so the source is not flooded: a large index fills over several loads. Market
 * capitalisation and industry come from master data that is already stored; where it is missing
 * the stock carries none. A member without prices stays in the board without returns, so
 * coverage is visible.
 */
public final class IndexSectorSource implements SectorBoardPort {
    /** Daily closing prices of one stock; blocking, may throw when the source is unreachable. */
    @FunctionalInterface
    public interface Prices {
        /** Empty when the source does not know the instrument. */
        Optional<Series> closes(String isin, String name);

        /** The closes of a member of the given universe, so the listing of the universe's home market can be chosen. */
        default Optional<Series> closes(String isin, String name, String universeId) {
            return closes(isin, name);
        }

        /**
         * Which market the prices of a universe's members come from. Prices of the same security
         * read for different markets are kept apart.
         */
        default String market(String universeId) {
            return "";
        }
    }

    /** @param closes daily closes in any order; one per session */
    public record Series(String symbol, String currency, List<Close> closes) {
        public Series {
            closes = closes == null ? List.of() : closes.stream().sorted(Comparator.comparing(Close::session)).toList();
        }
    }

    public record Close(LocalDate session, BigDecimal price) { }

    /**
     * An index the source can show as a universe.
     *
     * @param members   name of the catalog index whose members form the universe
     * @param benchmark name of the catalog index the stocks are compared with
     * @param basis     whether that benchmark is a price or a total return index
     */
    public record Definition(MarketUniverse universe, String members, String benchmark, ReturnBasis basis) { }

    public static final int SESSIONS_PER_WEEK = 5;
    public static final int SESSIONS_PER_MONTH = 21;
    public static final String NAME = "comdirect (Indexmitglieder und Tagesschlusskurse)";
    /** Group of the members that belong to none of the collected sector indexes. */
    public static final String NO_SECTOR = "Ohne Branchenindex";
    public static final String CLASSIFICATION = "comdirect-Branchenindizes";

    /** The indexes offered when their members are collected. Benchmarks are price indexes where one exists. */
    public static List<Definition> defaults() {
        return List.of(
                new Definition(MarketUniverse.DAX, "DAX Performance-Index", "DAX Kursindex", ReturnBasis.PRICE),
                new Definition(MarketUniverse.MDAX, "MDAX Performance-Index", "MDAX Kursindex", ReturnBasis.PRICE),
                new Definition(new MarketUniverse("sdax", "SDAX"), "SDAX Performance-Index", "SDAX Performance-Index", ReturnBasis.TOTAL),
                new Definition(new MarketUniverse("tecdax", "TecDAX"), "TecDAX", "TecDAX", ReturnBasis.UNKNOWN),
                new Definition(new MarketUniverse("eurostoxx50", "EURO STOXX 50"), "EURO STOXX 50 Index (Kurs) (EUR)",
                        "EURO STOXX 50 Index (Kurs) (EUR)", ReturnBasis.PRICE),
                new Definition(new MarketUniverse("dowjones", "Dow Jones"), "Dow Jones Industrial Average Index",
                        "Dow Jones Industrial Average Index", ReturnBasis.PRICE),
                new Definition(new MarketUniverse("sp100", "S&P 100"), "S&P 100 INDEX,RTH", "S&P 100 INDEX,RTH", ReturnBasis.PRICE),
                new Definition(MarketUniverse.NASDAQ100, "NASDAQ-100 (DRM)", "NASDAQ-100 (DRM)", ReturnBasis.PRICE),
                new Definition(MarketUniverse.SP500, "S&P 500 INDEX,RTH", "S&P 500 INDEX,RTH", ReturnBasis.PRICE),
                new Definition(new MarketUniverse("hdax", "HDAX"), "HDAX Performance-Index", "HDAX Performance-Index", ReturnBasis.TOTAL),
                new Definition(new MarketUniverse("stoxx600", "STOXX Europe 600"), "STOXX 600 Index (Kurs) (EUR)",
                        "STOXX 600 Index (Kurs) (EUR)", ReturnBasis.PRICE));
    }

    /** Master data of one company as far as it is already known; never fetched by this source. */
    @FunctionalInterface
    public interface MasterData {
        Optional<Profile> of(String isin);

        static MasterData none() {
            return isin -> Optional.empty();
        }
    }

    /**
     * @param marketCap market capitalisation in {@code currency}, null when unknown
     * @param industry  the provider's industry of the company, null when unknown
     */
    public record Profile(BigDecimal marketCap, String currency, String industry) { }

    /** @param series null when the source did not know the instrument or the request failed */
    private record Fetched(Series series, Instant at) { }

    private final Supplier<MarketMap> map;
    private final Prices prices;
    private final MasterData masterData;
    private final BooleanSupplier connected;
    private final Clock clock;
    private final List<Definition> definitions;
    private final int maxMembers;
    private final int budget;
    private final Duration reuse;
    private final Map<String, Fetched> fetched = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean assembleNext = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean lastAssembled;

    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, BooleanSupplier connected, Clock clock) {
        this(map, prices, MasterData.none(), connected, clock, defaults(), 600, 80, Duration.ofMinutes(3));
    }

    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, MasterData masterData, BooleanSupplier connected, Clock clock) {
        this(map, prices, masterData, connected, clock, defaults(), 600, 80, Duration.ofMinutes(3));
    }

    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, BooleanSupplier connected, Clock clock,
                             List<Definition> definitions, int maxMembers, Duration reuse) {
        this(map, prices, MasterData.none(), connected, clock, definitions, maxMembers, maxMembers + 1, reuse);
    }

    /**
     * @param maxMembers indexes with more members are not offered
     * @param budget     price requests one load may make; the remaining members keep what was read
     *                   before and are read by the following loads, see {@link #pending}
     * @param reuse      how long a price series counts as current
     */
    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, MasterData masterData, BooleanSupplier connected, Clock clock,
                             List<Definition> definitions, int maxMembers, int budget, Duration reuse) {
        this.map = map;
        this.prices = prices;
        this.masterData = masterData == null ? MasterData.none() : masterData;
        this.connected = connected;
        this.clock = clock;
        this.definitions = List.copyOf(definitions);
        this.maxMembers = maxMembers;
        this.budget = Math.max(1, budget);
        this.reuse = reuse;
    }

    @Override public String name() {
        return NAME;
    }

    /** The defined indexes whose members are collected and not more than the limit. */
    @Override public List<MarketUniverse> universes() {
        MarketMap current = map.get();
        if (current == null) return List.of();
        List<MarketUniverse> universes = new ArrayList<>();
        for (Definition definition : definitions) {
            int size = members(current, definition).size();
            if (size > 0 && size <= maxMembers) universes.add(definition.universe());
        }
        return universes;
    }

    /**
     * Members of the universe whose prices are missing or older than the reuse time, i.e. what the
     * following loads still have to read. 0 without a connection and after a load that only put
     * the known data together, because then no further load would read anything.
     */
    public int pending(String universeId) {
        MarketMap current = map.get();
        if (current == null || lastAssembled || !connected.getAsBoolean()) return 0;
        Instant now = Instant.now(clock);
        return definitions.stream().filter(known -> known.universe().id().equals(universeId)).findFirst()
                .map(definition -> (int) members(current, definition).stream().filter(member -> due(memberKey(universeId, member.isin()), now)).count())
                .orElse(0);
    }

    /**
     * The next load makes no price requests and only puts together what is known, e.g. to show
     * master data that arrived meanwhile without asking for all prices again.
     */
    public void assembleNext() {
        assembleNext.set(true);
    }

    /** The ISINs of a universe's members, e.g. to complete their master data in the background. */
    public List<String> memberIsins(String universeId) {
        MarketMap current = map.get();
        if (current == null) return List.of();
        return definitions.stream().filter(known -> known.universe().id().equals(universeId)).findFirst()
                .map(definition -> members(current, definition).stream().map(IndexMember::isin).toList()).orElse(List.of());
    }

    @Override public SectorBoard load(MarketUniverse universe) {
        Definition definition = definitions.stream().filter(known -> known.universe().id().equals(universe.id())).findFirst()
                .orElseThrow(() -> new IllegalStateException(universe.label() + " ist kein Index dieser Quelle."));
        MarketMap current = map.get();
        List<IndexMember> members = current == null ? List.of() : members(current, definition);
        if (members.isEmpty()) throw new IllegalStateException("Für " + universe.label() + " sind noch keine Indexmitglieder gesammelt.");
        if (members.size() > maxMembers) {
            throw new IllegalStateException(universe.label() + " hat " + members.size()
                    + " Mitglieder; so viele Einzelabrufe würden die Kursquelle überlasten.");
        }
        Instant now = Instant.now(clock);
        boolean assemble = assembleNext.getAndSet(false) && members.stream().anyMatch(member -> fetched.containsKey(memberKey(universe.id(), member.isin())));
        lastAssembled = assemble;
        boolean online = !assemble && connected.getAsBoolean();
        if (!online && members.stream().noneMatch(member -> fetched.containsKey(memberKey(universe.id(), member.isin())))) {
            throw new IllegalStateException("Die Kurse für " + universe.label() + " kommen über die Brokerverbindung. Nach der Anmeldung wird von selbst geladen.");
        }

        // Never-read members first, then the oldest; a load spends at most its budget of requests.
        RuntimeException lastFailure = null;
        if (online) {
            List<IndexMember> due = members.stream().filter(member -> due(memberKey(universe.id(), member.isin()), now))
                    .sorted(Comparator.comparing(member -> age(memberKey(universe.id(), member.isin())))).limit(budget).toList();
            for (IndexMember member : due) {
                Series series = null;
                try {
                    series = prices.closes(member.isin(), member.name(), universe.id()).orElse(null);
                } catch (RuntimeException failure) {
                    lastFailure = failure;
                    Fetched before = fetched.get(memberKey(universe.id(), member.isin()));
                    // A failed request keeps the series read before.
                    if (before != null && before.series() != null) series = before.series();
                }
                fetched.put(memberKey(universe.id(), member.isin()), new Fetched(series, now));
            }
        }

        Map<String, String> sectors = sectors(current);
        List<SectorStock> stocks = new ArrayList<>();
        int priced = 0;
        for (IndexMember member : members) {
            Fetched known = fetched.get(memberKey(universe.id(), member.isin()));
            Series series = known == null ? null : known.series();
            Map<ReturnPeriod, PeriodReturn> returns = series == null ? Map.of() : returns(series, ReturnBasis.PRICE);
            if (!returns.isEmpty()) priced++;
            String symbol = series == null || series.symbol() == null || series.symbol().isBlank() ? member.isin() : series.symbol().strip();
            Profile profile = profile(member.isin());
            stocks.add(new SectorStock(symbol, member.name(), member.isin(), sectors.getOrDefault(member.isin().toUpperCase(Locale.ROOT), NO_SECTOR),
                    profile == null ? null : blank(profile.industry()), member.isin(), profile == null ? null : profile.marketCap(),
                    profile == null ? null : blank(profile.currency()), returns));
        }
        if (priced == 0) {
            String reason = lastFailure == null || lastFailure.getMessage() == null ? "" : " (" + lastFailure.getMessage() + ")";
            throw new IllegalStateException("Für kein Mitglied von " + universe.label() + " kamen Kurse" + reason + ".");
        }
        stocks = unique(stocks);

        Map<ReturnPeriod, PeriodReturn> benchmark = Map.of();
        Optional<MarketMap.IndexEntry> index = entry(current, definition.benchmark());
        if (index.isPresent()) {
            String isin = index.get().index().isin();
            if (online && due(key(isin), now)) {
                try {
                    fetched.put(key(isin), new Fetched(prices.closes(isin, index.get().index().name()).orElse(null), now));
                } catch (RuntimeException unavailable) {
                    fetched.putIfAbsent(key(isin), new Fetched(null, now));
                }
            }
            Fetched known = fetched.get(key(isin));
            if (known != null && known.series() != null) benchmark = returns(known.series(), definition.basis());
        }
        boolean industries = stocks.stream().anyMatch(stock -> stock.industry() != null);
        return new SectorBoard(universe.id(), universe.label(), industries ? CLASSIFICATION + ", Branche laut comdirect-Stammdaten" : CLASSIFICATION,
                NAME, now, false, null, index.map(value -> value.index().name()).orElse(definition.benchmark()), benchmark, List.of(), stocks);
    }

    private boolean due(String key, Instant now) {
        Fetched known = fetched.get(key);
        return known == null || Duration.between(known.at(), now).compareTo(reuse) >= 0;
    }

    private Instant age(String key) {
        Fetched known = fetched.get(key);
        return known == null ? Instant.MIN : known.at();
    }

    private Profile profile(String isin) {
        try {
            return masterData.of(isin).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Member prices are kept per market, because the same security has another listing and currency elsewhere. */
    private String memberKey(String universeId, String isin) {
        String market;
        try {
            market = prices.market(universeId);
        } catch (RuntimeException unknown) {
            market = "";
        }
        return (market == null ? "" : market) + ":" + key(isin);
    }

    private static String key(String isin) {
        return isin.toUpperCase(Locale.ROOT);
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** Day, week and month from one series of daily closes: the last close against 1, 5 and 21 sessions before. */
    public static Map<ReturnPeriod, PeriodReturn> returns(Series series, ReturnBasis basis) {
        List<Close> closes = series.closes().stream().filter(close -> close.price() != null && close.price().signum() > 0).toList();
        Map<ReturnPeriod, PeriodReturn> returns = new EnumMap<>(ReturnPeriod.class);
        if (closes.size() < 2) return returns;
        Close last = closes.get(closes.size() - 1);
        for (ReturnPeriod period : ReturnPeriod.values()) {
            int back = switch (period) {
                case DAY -> 1;
                case WEEK -> SESSIONS_PER_WEEK;
                case MONTH -> SESSIONS_PER_MONTH;
            };
            int from = closes.size() - 1 - back;
            if (from < 0) continue;
            Close start = closes.get(from);
            BigDecimal percent = last.price().subtract(start.price()).multiply(BigDecimal.valueOf(100))
                    .divide(start.price(), MathContext.DECIMAL64);
            returns.put(period, new PeriodReturn(percent, last.session(), start.session(), basis, series.currency()));
        }
        return returns;
    }

    private static List<IndexMember> members(MarketMap map, Definition definition) {
        return entry(map, definition.members()).flatMap(MarketMap.IndexEntry::members)
                .map(composition -> composition.members()).orElse(List.of());
    }

    private static Optional<MarketMap.IndexEntry> entry(MarketMap map, String name) {
        return map.indexes().stream().filter(entry -> entry.index().name().equalsIgnoreCase(name)).findFirst();
    }

    /** ISIN to the first sector the company is listed under; companies outside every sector index have none. */
    private static Map<String, String> sectors(MarketMap map) {
        Map<String, String> sectors = new java.util.HashMap<>();
        for (MarketMap.Company company : map.companies()) {
            if (!company.sectors().isEmpty()) sectors.put(company.isin().toUpperCase(Locale.ROOT), company.sectors().get(0));
        }
        return sectors;
    }

    /** Two members must not share a symbol; the later one falls back to its ISIN. */
    private static List<SectorStock> unique(List<SectorStock> stocks) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<SectorStock> result = new ArrayList<>();
        for (SectorStock stock : stocks) {
            if (seen.add(stock.symbol().toUpperCase(Locale.ROOT))) {
                result.add(stock);
            } else if (seen.add(stock.isin().toUpperCase(Locale.ROOT))) {
                result.add(new SectorStock(stock.isin(), stock.name(), stock.isin(), stock.sector(), stock.industry(),
                        stock.companyKey(), stock.marketCap(), stock.capCurrency(), stock.returns()));
            }
        }
        return result;
    }
}
