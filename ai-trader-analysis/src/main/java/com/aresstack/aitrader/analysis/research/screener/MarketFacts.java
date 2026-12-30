package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * The shares of a market side by side: what every one of them did on the same trading day, how its sector and the whole
 * market did, and which day that is. Immutable; a newer state is a new object.
 *
 * <p>While a market is open the shares are read one after the other, so for some minutes a few already have today's bar and
 * the others do not. The day of the market is therefore the newest one at least half of its shares have. A share that is
 * already further is looked at one day earlier, a share that does not have that day yet is not {@link #current}.
 *
 * <p>A watchlist may hold shares from New York and from Frankfurt. Each currency has its own day then, and a share is
 * compared with the sector at its own home, because on most days the two markets do not move alike. Sizes are compared
 * in euros there, see {@link #size}.
 */
public final class MarketFacts {
    /** Fewer shares than this are no sector to compare with. */
    private static final int SECTOR_MINIMUM = 3;
    /** Sizes count when nearly all of them are known; otherwise every share counts the same. */
    private static final double SIZES_KNOWN = 0.8;

    private record Span(Object group, int sessions, int back) {
    }

    private record Peers(Sector sector, String currency) {
    }

    private final String code;
    private final String label;
    private final int members;
    private final Map<String, StockFacts> stocks = new LinkedHashMap<>();
    private final Map<Peers, List<StockFacts>> sectors = new HashMap<>();
    private final Map<String, Integer> ahead = new HashMap<>();
    private final Map<String, LocalDate> sessions = new HashMap<>();
    private final LocalDate session;
    private final LocalDate today;
    private final Function<StockFacts, LocalDate> reports;
    private final Map<Span, Double> averages = new ConcurrentHashMap<>();
    /** The shares of a company that has several, by the ISIN of each. */
    private final Map<String, List<StockFacts>> classes = new HashMap<>();
    /** The value of one unit of a currency in {@link #sizeCurrency}; NaN when no rate is known. */
    private final Map<String, Double> units = new HashMap<>();
    private final String sizeCurrency;

    /**
     * @param code       the market's short name, e.g. {@code sp500}
     * @param members    how many shares the market has, whether their days are known or not
     * @param neighbours further shares of the same home market; a sector is judged by them too, so that the two banks of a
     *                   small index are compared with all banks and not with each other
     * @param today      today's date
     * @param reports    the next known day a company reports on; null when unknown
     */
    public MarketFacts(String code, String label, int members, Collection<StockFacts> stocks, Collection<StockFacts> neighbours,
                       LocalDate today, Function<StockFacts, LocalDate> reports) {
        this(code, label, members, stocks, neighbours, today, reports, currency -> "EUR".equals(currency) ? 1 : Double.NaN);
    }

    /** @param euros the value of one unit of a currency in euros, NaN when unknown; asked only when the shares have several */
    public MarketFacts(String code, String label, int members, Collection<StockFacts> stocks, Collection<StockFacts> neighbours,
                       LocalDate today, Function<StockFacts, LocalDate> reports, ToDoubleFunction<String> euros) {
        this.code = Objects.requireNonNull(code, "code");
        this.label = Objects.requireNonNull(label, "label");
        this.members = Math.max(members, stocks.size());
        this.today = Objects.requireNonNull(today, "today");
        this.reports = reports == null ? stock -> null : reports;
        for (StockFacts stock : stocks) if (stock.size() > 0) this.stocks.put(stock.isin(), stock);
        Map<String, StockFacts> all = new LinkedHashMap<>(this.stocks);
        for (StockFacts stock : neighbours) if (stock.size() > 0) all.putIfAbsent(stock.isin(), stock);
        Map<String, List<StockFacts>> homes = this.stocks.values().stream().collect(Collectors.groupingBy(StockFacts::currency));
        homes.forEach((currency, shares) -> sessions.put(currency, commonDay(shares)));
        this.session = homes.entrySet().stream().max(Comparator.comparingInt(home -> home.getValue().size())).map(home -> sessions.get(home.getKey())).orElse(null);
        for (StockFacts stock : all.values()) {
            stock.sector().ifPresent(sector -> sectors.computeIfAbsent(new Peers(sector, stock.currency()), key -> new ArrayList<>()).add(stock));
            LocalDate common = sessions.get(stock.currency());
            int days = 0;
            while (common != null && days < stock.size() && stock.day(days).isAfter(common)) days++;
            ahead.put(stock.isin(), days);
        }
        List<String> currencies = all.values().stream().map(StockFacts::currency).distinct().toList();
        sizeCurrency = currencies.size() == 1 ? currencies.getFirst() : "EUR";
        for (String currency : currencies) units.put(currency, currency.equals(sizeCurrency) ? 1 : euros.applyAsDouble(currency));
        all.values().stream().filter(stock -> issuer(stock) != null).collect(Collectors.groupingBy(MarketFacts::issuer)).values().stream()
                .filter(shares -> shares.size() > 1).forEach(shares -> {
                    List<StockFacts> ordered = shares.stream()
                            .sorted(Comparator.comparingDouble((StockFacts share) -> known(share.value(Measure.TURNOVER, 0))).reversed()).toList();
                    ordered.forEach(share -> classes.put(share.isin(), ordered));
                });
    }

    /** An American ISIN names the company in its first eight characters, the class of the share comes after them. */
    private static String issuer(StockFacts stock) {
        StockFigures figures = stock.figures().orElse(null);
        return figures == null || !stock.isin().startsWith("US") || stock.isin().length() != 12 ? null
                : stock.isin().substring(0, 8) + "/" + figures.shares() + "/" + figures.revenue();
    }

    private static double known(double value) {
        return Double.isNaN(value) ? 0 : value;
    }

    private static LocalDate commonDay(Collection<StockFacts> stocks) {
        TreeMap<LocalDate, Integer> newest = new TreeMap<>();
        for (StockFacts stock : stocks) newest.merge(stock.session(), 1, Integer::sum);
        int have = 0;
        for (Map.Entry<LocalDate, Integer> day : newest.descendingMap().entrySet()) {
            have += day.getValue();
            if (have * 2 >= stocks.size()) return day.getKey();
        }
        return null;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** How many shares the market has; {@link #stocks()} are the ones whose days are known. */
    public int members() {
        return members;
    }

    public Collection<StockFacts> stocks() {
        return stocks.values();
    }

    public Optional<StockFacts> find(String isin) {
        return Optional.ofNullable(isin == null ? null : stocks.get(isin));
    }

    /** The trading day all numbers belong to, in a mixed list that of most shares; null while no share is known. */
    public LocalDate session() {
        return session;
    }

    public LocalDate today() {
        return today;
    }

    /** The market's last trading days up to {@link #session}, oldest first; fewer when no share is known that long. */
    public List<LocalDate> days(int count) {
        StockFacts longest = stocks.values().stream().filter(stock -> current(stock) && session.equals(stock.day(ahead(stock))))
                .max(Comparator.comparingInt(StockFacts::size)).orElse(null);
        if (longest == null) return List.of();
        List<LocalDate> days = new ArrayList<>();
        for (int back = Math.min(count, longest.size() - ahead(longest)) - 1; back >= 0; back--) days.add(longest.day(back + ahead(longest)));
        return days;
    }

    /** Whether the market's day was over when most of its shares were read; before that their last prices are no closes. */
    public boolean dayOver() {
        long open = stocks.values().stream().filter(stock -> current(stock) && ahead(stock) == 0 && !stock.dayOver()).count();
        return open * 2 < stocks.values().stream().filter(this::current).count();
    }

    /** When the prices of the market's day were read, in the middle of its shares; empty while no share is known. */
    public Optional<Instant> readAt() {
        List<Instant> times = stocks.values().stream().filter(this::current).map(StockFacts::readAt).sorted().toList();
        return times.isEmpty() ? Optional.empty() : Optional.of(times.get(times.size() / 2));
    }

    /** Whether the share has the market's day; others are neither searched nor averaged. */
    public boolean current(StockFacts stock) {
        LocalDate common = sessions.get(stock.currency());
        return common != null && common.equals(stock.day(ahead(stock)));
    }

    /** How many of the share's days are newer than the market's day. */
    int ahead(StockFacts stock) {
        return ahead.getOrDefault(stock.isin(), 0);
    }

    /** The day a company reports next; empty when unknown. */
    public Optional<LocalDate> reports(StockFacts stock) {
        return Optional.ofNullable(reports.apply(stock)).filter(day -> !day.isBefore(today));
    }

    /**
     * A number of the share, {@code back} trading days before the market's day.
     *
     * @return NaN when unknown
     */
    public double value(StockFacts stock, Measure measure, int back) {
        return switch (measure) {
            case AGAINST_SECTOR -> againstSector(stock, 1, back);
            case AGAINST_SECTOR_WEEK -> againstSector(stock, StockFacts.WEEK, back);
            case AGAINST_SECTOR_MONTH -> againstSector(stock, StockFacts.MONTH, back);
            case AGAINST_MARKET -> change(stock, 1, back) - marketChange(1, back);
            case AGAINST_MARKET_MONTH -> change(stock, StockFacts.MONTH, back) - marketChange(StockFacts.MONTH, back);
            case EARNINGS_IN -> reports(stock).map(day -> (double) ChronoUnit.DAYS.between(today, day) + back).orElse(Double.NaN);
            default -> stock.value(measure, back + ahead(stock));
        };
    }

    /** Close against the close so many trading days earlier, in percent. */
    public double change(StockFacts stock, int sessions, int back) {
        return stock.change(sessions, back + ahead(stock));
    }

    private double againstSector(StockFacts stock, int sessions, int back) {
        return change(stock, sessions, back) - sectorChange(stock, sessions, back);
    }

    /** How the shares of the share's sector did together; NaN when too few of them are known. */
    public double sectorChange(StockFacts stock, int sessions, int back) {
        List<StockFacts> peers = peers(stock);
        return peers.size() < SECTOR_MINIMUM ? Double.NaN : average(new Peers(stock.sector().orElseThrow(), stock.currency()), peers, sessions, back);
    }

    /** The shares of the same sector at the same home, the share itself and neighbours outside this market included. */
    public List<StockFacts> peers(StockFacts stock) {
        return stock.sector().map(sector -> sectors.getOrDefault(new Peers(sector, stock.currency()), List.of())).orElse(List.of());
    }

    /** How the whole market did, larger companies counting more. */
    public double marketChange(int sessions, int back) {
        return average(code, stocks.values(), sessions, back);
    }

    private double average(Object group, Collection<StockFacts> shares, int sessions, int back) {
        return averages.computeIfAbsent(new Span(group, sessions, back), span -> average(shares, sessions, back));
    }

    /**
     * What an investment in these shares would have made, each weighted with its company's value at the start; every share
     * the same when the values of too many are unknown.
     */
    public double average(Collection<StockFacts> shares, int sessions, int back) {
        double sum = 0, weights = 0, plain = 0;
        int known = 0, sized = 0;
        for (StockFacts stock : shares) {
            if (!current(stock)) continue;
            double change = change(stock, sessions, back);
            if (Double.isNaN(change)) continue;
            known++;
            plain += change;
            double size = size(stock, sessions, back);
            if (Double.isNaN(size)) continue;
            sized++;
            sum += size * change;
            weights += size;
        }
        if (known == 0) return Double.NaN;
        return sized >= known * SIZES_KNOWN && weights > 0 ? sum / weights : plain / known;
    }

    private double size(StockFacts stock, int sessions, int back) {
        double price = stock.close(back + sessions + ahead(stock));
        double size = stock.figures().map(figures -> figures.marketCap(price)).orElse(Double.NaN);
        return size > 0 ? size * units.getOrDefault(stock.currency(), Double.NaN) / classes(stock).size() : Double.NaN;
    }

    /**
     * What the share stands for in the market: the value of its company at the market's day, in {@link #sizeCurrency}. A
     * company with several classes of shares counts once, each class for its part; NaN when unknown.
     */
    public double size(StockFacts stock) {
        return size(stock, 0, 0);
    }

    /** An amount of money of this share, e.g. its turnover, in {@link #sizeCurrency}; NaN when no rate is known. */
    public double inSizeCurrency(StockFacts stock, double amount) {
        return amount * units.getOrDefault(stock.currency(), Double.NaN);
    }

    /** The currency all sizes are compared in: that of the shares, or the euro when they have several. */
    public String sizeCurrency() {
        return sizeCurrency;
    }

    /** All shares of the same company in this market, the most traded one first; usually only the share itself. */
    public List<StockFacts> classes(StockFacts stock) {
        return classes.getOrDefault(stock.isin(), List.of(stock));
    }
}
