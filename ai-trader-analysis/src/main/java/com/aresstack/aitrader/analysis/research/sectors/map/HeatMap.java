package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.sectors.GroupReference;
import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance;
import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance.Comparison;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The market map as a hierarchy sector → industry → stock, built from a {@link SectorBoard}:
 * the area of a stock is its market capitalisation in the common currency of the board, its
 * colour the return of the chosen period. Stocks without a capitalisation are listed apart
 * instead of being given an invented area; share classes of one company share one tile, so the
 * company's capitalisation counts once. When the board only holds aggregates the map is a map of
 * industries and says so; single stocks are never made up.
 */
public final class HeatMap {
    public static final String NO_SECTOR = "Ohne Sektor";
    public static final String NO_INDUSTRY = "Ohne Branche";

    public enum Kind { SECTOR, INDUSTRY, STOCK }

    /**
     * One tile or frame of the map.
     *
     * @param key           unique within its kind: sector name, industry name or primary symbol
     * @param symbols       for a stock all share classes on the tile, the primary first; otherwise empty
     * @param weight        area weight (capitalisation), for frames the sum of the children
     * @param returnPercent return of the period in percent, null when missing; zero is a value, not "missing"
     * @param gap           stock return minus industry return; unavailable for frames
     * @param hit           true when a screener hit sits on the tile
     * @param event         next known event of the stock, null when none is known
     */
    public record Cell(Kind kind, String key, String label, String name, String sector, String industry,
                       List<String> symbols, double weight, BigDecimal returnPercent, Comparison gap, boolean hit,
                       UpcomingEvents.Event event, List<Cell> children) {
        public boolean leaf() {
            return children.isEmpty();
        }

        public boolean missingReturn() {
            return returnPercent == null;
        }
    }

    /** A stock that could not be placed, with the reason. */
    public record Unplaced(String symbol, String name, String reason) { }

    /**
     * How much of the board the map shows.
     *
     * @param stocks     stocks on the board
     * @param placed     stocks with a tile (share classes counted each)
     * @param withReturn placed stocks whose tile has a return
     */
    public record Coverage(int stocks, int placed, int withReturn) {
        public String text() {
            return placed + " von " + stocks + " Werten auf der Karte, " + withReturn + " mit Rendite";
        }
    }

    private final List<Cell> sectors;
    private final List<Unplaced> unplaced;
    private final Coverage coverage;
    private final boolean aggregatesOnly;
    private final boolean equalAreas;
    private final ReturnPeriod period;
    private final String currency;

    private HeatMap(List<Cell> sectors, List<Unplaced> unplaced, Coverage coverage, boolean aggregatesOnly,
                    boolean equalAreas, ReturnPeriod period, String currency) {
        this.sectors = List.copyOf(sectors);
        this.unplaced = List.copyOf(unplaced);
        this.coverage = coverage;
        this.aggregatesOnly = aggregatesOnly;
        this.equalAreas = equalAreas;
        this.period = period;
        this.currency = currency;
    }

    public static HeatMap empty(ReturnPeriod period) {
        return new HeatMap(List.of(), List.of(), new Coverage(0, 0, 0), false, false, period, null);
    }

    public static HeatMap build(SectorBoard board, ReturnPeriod period, ScreenerHits hits, UpcomingEvents events, LocalDate today) {
        if (board.aggregatesOnly()) return aggregates(board, period);
        String currency = commonCurrency(board.stocks());
        List<Unplaced> unplaced = new ArrayList<>();
        // sector -> industry -> company -> share classes
        Map<String, Map<String, Map<String, List<SectorStock>>>> tree = new LinkedHashMap<>();
        for (SectorStock stock : board.stocks()) {
            String sector = stock.sector() == null ? NO_SECTOR : stock.sector();
            String industry = stock.industry() == null ? NO_INDUSTRY : stock.industry();
            tree.computeIfAbsent(sector, key -> new LinkedHashMap<>()).computeIfAbsent(industry, key -> new LinkedHashMap<>())
                    .computeIfAbsent(stock.company().toUpperCase(Locale.ROOT), key -> new ArrayList<>()).add(stock);
        }
        // While too few stocks have a capitalisation the map shows every stock, all tiles equally large, and says so.
        boolean equal = !board.stocks().isEmpty() && board.stocks().stream().filter(stock -> usableCap(stock, currency)).count()
                < GroupReference.MIN_CAP_SHARE * board.stocks().size();
        int placed = 0;
        int withReturn = 0;
        List<Cell> sectors = new ArrayList<>();
        for (Map.Entry<String, Map<String, Map<String, List<SectorStock>>>> sector : tree.entrySet()) {
            List<Cell> industries = new ArrayList<>();
            for (Map.Entry<String, Map<String, List<SectorStock>>> industry : sector.getValue().entrySet()) {
                PeriodReturn reference = GroupReference.of(board, GroupLevel.INDUSTRY, industry.getKey(), period).value();
                List<Cell> stocks = new ArrayList<>();
                for (List<SectorStock> classes : industry.getValue().values()) {
                    // The class with a usable capitalisation leads the tile; the company's value counts once.
                    Optional<SectorStock> primary = equal ? classes.stream().findFirst()
                            : classes.stream().filter(stock -> usableCap(stock, currency)).findFirst();
                    if (primary.isEmpty()) {
                        for (SectorStock stock : classes) unplaced.add(new Unplaced(stock.symbol(), stock.name(), reason(stock, currency)));
                        continue;
                    }
                    SectorStock lead = primary.get();
                    List<String> symbols = new ArrayList<>(List.of(lead.symbol()));
                    classes.stream().filter(stock -> stock != lead).forEach(stock -> symbols.add(stock.symbol()));
                    PeriodReturn performance = lead.performance(period).orElse(null);
                    boolean hit = symbols.stream().anyMatch(hits::contains);
                    UpcomingEvents.Event event = symbols.stream().map(symbol -> events.next(symbol, today).orElse(null))
                            .filter(java.util.Objects::nonNull).min(Comparator.comparing(UpcomingEvents.Event::date)).orElse(null);
                    stocks.add(new Cell(Kind.STOCK, lead.symbol(), String.join(" / ", symbols), lead.name(), sector.getKey(),
                            industry.getKey(), List.copyOf(symbols), equal ? 1 : lead.marketCap().doubleValue(),
                            performance == null ? null : performance.percent(),
                            RelativePerformance.compare(performance, reference), hit, event, List.of()));
                    placed += symbols.size();
                    if (performance != null) withReturn += symbols.size();
                }
                if (stocks.isEmpty()) continue;
                stocks.sort(Comparator.comparingDouble(Cell::weight).reversed());
                industries.add(frame(Kind.INDUSTRY, industry.getKey(), sector.getKey(), industry.getKey(),
                        reference == null ? null : reference.percent(), stocks));
            }
            if (industries.isEmpty()) continue;
            industries.sort(Comparator.comparingDouble(Cell::weight).reversed());
            PeriodReturn reference = GroupReference.of(board, GroupLevel.SECTOR, sector.getKey(), period).value();
            sectors.add(frame(Kind.SECTOR, sector.getKey(), sector.getKey(), null, reference == null ? null : reference.percent(), industries));
        }
        sectors.sort(Comparator.comparingDouble(Cell::weight).reversed());
        return new HeatMap(sectors, unplaced, new Coverage(board.stocks().size(), placed, withReturn), false, equal, period, currency);
    }

    /** A map of the delivered groups only: industries inside their sectors, or sectors alone. */
    private static HeatMap aggregates(SectorBoard board, ReturnPeriod period) {
        List<SectorGroup> industries = board.groups().stream().filter(group -> group.level() == GroupLevel.INDUSTRY).toList();
        List<SectorGroup> sectorGroups = board.groups().stream().filter(group -> group.level() == GroupLevel.SECTOR).toList();
        List<SectorGroup> leaves = industries.isEmpty() ? sectorGroups : industries;
        boolean equal = leaves.stream().anyMatch(group -> group.marketCap() == null || group.marketCap().signum() <= 0);
        Map<String, List<Cell>> bySector = new LinkedHashMap<>();
        for (SectorGroup group : leaves) {
            String sector = group.level() == GroupLevel.SECTOR ? group.name() : group.parent() == null ? NO_SECTOR : group.parent();
            double weight = equal ? 1 : group.marketCap().doubleValue();
            BigDecimal percent = group.performance(period).map(PeriodReturn::percent).orElse(null);
            Kind kind = group.level() == GroupLevel.SECTOR ? Kind.SECTOR : Kind.INDUSTRY;
            bySector.computeIfAbsent(sector, key -> new ArrayList<>()).add(new Cell(kind, group.name(), group.name(), group.name(),
                    sector, kind == Kind.INDUSTRY ? group.name() : null, List.of(), weight, percent,
                    new Comparison.Unavailable("Gruppenaggregat"), false, null, List.of()));
        }
        List<Cell> sectors = new ArrayList<>();
        Map<String, SectorGroup> known = new HashMap<>();
        sectorGroups.forEach(group -> known.put(group.name().toLowerCase(Locale.ROOT), group));
        for (Map.Entry<String, List<Cell>> entry : bySector.entrySet()) {
            if (industries.isEmpty()) {
                sectors.addAll(entry.getValue());
                continue;
            }
            List<Cell> children = new ArrayList<>(entry.getValue());
            children.sort(Comparator.comparingDouble(Cell::weight).reversed());
            SectorGroup group = known.get(entry.getKey().toLowerCase(Locale.ROOT));
            BigDecimal percent = group == null ? null : group.performance(period).map(PeriodReturn::percent).orElse(null);
            sectors.add(frame(Kind.SECTOR, entry.getKey(), entry.getKey(), null, percent, children));
        }
        sectors.sort(Comparator.comparingDouble(Cell::weight).reversed());
        return new HeatMap(sectors, List.of(), new Coverage(0, 0, 0), true, equal, period, null);
    }

    private static Cell frame(Kind kind, String name, String sector, String industry, BigDecimal percent, List<Cell> children) {
        double weight = children.stream().mapToDouble(Cell::weight).sum();
        boolean hit = children.stream().anyMatch(Cell::hit);
        return new Cell(kind, name, name, name, sector, industry, List.of(), weight, percent,
                new Comparison.Unavailable("Gruppe"), hit, null, List.copyOf(children));
    }

    private static boolean usableCap(SectorStock stock, String currency) {
        return stock.marketCap() != null && stock.marketCap().signum() > 0
                && (currency == null || stock.capCurrency() == null || currency.equalsIgnoreCase(stock.capCurrency()));
    }

    private static String reason(SectorStock stock, String currency) {
        if (stock.marketCap() == null || stock.marketCap().signum() <= 0) return "Marktkapitalisierung fehlt";
        return "Marktkapitalisierung in " + stock.capCurrency() + ", nicht in " + currency + " umgerechnet";
    }

    /** The currency most capitalisations are given in; areas are only compared within it. */
    private static String commonCurrency(List<SectorStock> stocks) {
        Map<String, Integer> counts = new HashMap<>();
        for (SectorStock stock : stocks) {
            if (stock.marketCap() != null && stock.capCurrency() != null) counts.merge(stock.capCurrency().toUpperCase(Locale.ROOT), 1, Integer::sum);
        }
        return counts.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse(null);
    }

    public List<Cell> sectors() {
        return sectors;
    }

    /** Stocks without a tile, e.g. without a capitalisation; shown as a list next to the map. */
    public List<Unplaced> unplaced() {
        return unplaced;
    }

    public Coverage coverage() {
        return coverage;
    }

    /** True when the map shows delivered group aggregates instead of single stocks. */
    public boolean aggregatesOnly() {
        return aggregatesOnly;
    }

    /** True when the aggregates came without capitalisation and all tiles have the same area. */
    public boolean equalAreas() {
        return equalAreas;
    }

    public ReturnPeriod period() {
        return period;
    }

    /** Currency of the areas, null when unknown. */
    public String currency() {
        return currency;
    }

    public boolean isEmpty() {
        return sectors.isEmpty();
    }

    /** All leaf tiles in map order. */
    public List<Cell> leaves() {
        List<Cell> leaves = new ArrayList<>();
        collect(sectors, leaves);
        return leaves;
    }

    private static void collect(List<Cell> cells, List<Cell> leaves) {
        for (Cell cell : cells) {
            if (cell.leaf()) leaves.add(cell);
            else collect(cell.children(), leaves);
        }
    }

    /** The stock tile that carries a symbol, whichever share class was asked for. */
    public Optional<Cell> stock(String symbol) {
        if (symbol == null) return Optional.empty();
        return leaves().stream().filter(cell -> cell.kind() == Kind.STOCK
                && cell.symbols().stream().anyMatch(symbol::equalsIgnoreCase)).findFirst();
    }

    public Optional<Cell> sector(String name) {
        if (name == null) return Optional.empty();
        return sectors.stream().filter(cell -> cell.key().equalsIgnoreCase(name)).findFirst();
    }

    public Optional<Cell> industry(String name) {
        if (name == null) return Optional.empty();
        return sectors.stream().flatMap(cell -> cell.children().stream())
                .filter(cell -> cell.kind() == Kind.INDUSTRY && cell.key().equalsIgnoreCase(name)).findFirst();
    }
}
