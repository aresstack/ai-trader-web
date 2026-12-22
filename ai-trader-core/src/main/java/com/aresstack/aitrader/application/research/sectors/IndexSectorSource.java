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
 * the other, and a board is reused for a few minutes, so the source is not flooded with single
 * requests. Indexes with more members than {@code maxMembers} are not offered. Market
 * capitalisation is not part of these data; stocks carry none. A member without prices stays in
 * the board without returns, so coverage is visible.
 */
public final class IndexSectorSource implements SectorBoardPort {
    /** Daily closing prices of one stock; blocking, may throw when the source is unreachable. */
    @FunctionalInterface
    public interface Prices {
        /** Empty when the source does not know the instrument. */
        Optional<Series> closes(String isin, String name);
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
                new Definition(MarketUniverse.NASDAQ100, "NASDAQ-100 (DRM)", "NASDAQ-100 (DRM)", ReturnBasis.PRICE));
    }

    private record Cached(SectorBoard board, Instant at) { }

    private final Supplier<MarketMap> map;
    private final Prices prices;
    private final BooleanSupplier connected;
    private final Clock clock;
    private final List<Definition> definitions;
    private final int maxMembers;
    private final Duration reuse;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, BooleanSupplier connected, Clock clock) {
        this(map, prices, connected, clock, defaults(), 120, Duration.ofMinutes(3));
    }

    public IndexSectorSource(Supplier<MarketMap> map, Prices prices, BooleanSupplier connected, Clock clock,
                             List<Definition> definitions, int maxMembers, Duration reuse) {
        this.map = map;
        this.prices = prices;
        this.connected = connected;
        this.clock = clock;
        this.definitions = List.copyOf(definitions);
        this.maxMembers = maxMembers;
        this.reuse = reuse;
    }

    @Override public String name() {
        return NAME;
    }

    /** The defined indexes whose members are collected and few enough to read one by one. */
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
        Cached cached = cache.get(universe.id());
        if (cached != null && Duration.between(cached.at(), now).compareTo(reuse) < 0) return cached.board();
        if (!connected.getAsBoolean()) {
            throw new IllegalStateException("Die Kurse für " + universe.label() + " kommen über die Brokerverbindung. Nach der Anmeldung wird von selbst geladen.");
        }

        Map<String, String> sectors = sectors(current);
        List<SectorStock> stocks = new ArrayList<>();
        int priced = 0;
        RuntimeException lastFailure = null;
        for (IndexMember member : members) {
            Series series = null;
            try {
                series = prices.closes(member.isin(), member.name()).orElse(null);
            } catch (RuntimeException failure) {
                lastFailure = failure;
            }
            Map<ReturnPeriod, PeriodReturn> returns = series == null ? Map.of() : returns(series, ReturnBasis.PRICE);
            if (!returns.isEmpty()) priced++;
            String symbol = series == null || series.symbol() == null || series.symbol().isBlank() ? member.isin() : series.symbol().strip();
            stocks.add(new SectorStock(symbol, member.name(), member.isin(), sectors.getOrDefault(member.isin().toUpperCase(Locale.ROOT), NO_SECTOR),
                    null, member.isin(), null, null, returns));
        }
        if (priced == 0) {
            String reason = lastFailure == null || lastFailure.getMessage() == null ? "" : " (" + lastFailure.getMessage() + ")";
            throw new IllegalStateException("Für kein Mitglied von " + universe.label() + " kamen Kurse" + reason + ".");
        }
        stocks = unique(stocks);

        Map<ReturnPeriod, PeriodReturn> benchmark = Map.of();
        Optional<MarketMap.IndexEntry> index = entry(current, definition.benchmark());
        if (index.isPresent()) {
            try {
                benchmark = prices.closes(index.get().index().isin(), index.get().index().name())
                        .map(series -> returns(series, definition.basis())).orElse(Map.of());
            } catch (RuntimeException unavailable) {
                benchmark = Map.of();
            }
        }
        SectorBoard board = new SectorBoard(universe.id(), universe.label(), CLASSIFICATION, NAME, now, false, null,
                index.map(value -> value.index().name()).orElse(definition.benchmark()), benchmark, List.of(), stocks);
        cache.put(universe.id(), new Cached(board, now));
        return board;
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
