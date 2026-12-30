package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A market taken apart: its sectors, their industries and the shares in them, each with what it did over a day, a week, a
 * month and a quarter and how that compares with the whole market. Computed once from the state of a market and immutable.
 *
 * <p>A group stands for an investment in all its shares, larger companies counting more ({@link MarketFacts#average}). An
 * industry with the name of its sector, or the only one in it, says nothing new: its shares stand directly in the sector.
 */
public final class SectorTree {
    public enum Level { MARKET, SECTOR, INDUSTRY, STOCK }

    /** What is said about shares nobody has classified. */
    public static final String UNKNOWN = "Ohne Branche";
    /** The line in front of a row shows this many trading days. */
    private static final int LINE = StockFacts.QUARTER;

    /** The market, a sector, an industry or a share. */
    public static final class Row {
        private final Level level;
        private final String key;
        private final String name;
        private final Sector sector;
        private final String industry;
        private final List<StockFacts> stocks;
        private final List<Row> rows;
        private final double[] changes = new double[Period.values().length];
        private final double[] leads = new double[Period.values().length];
        private final double[] line;
        private final int rising;
        private final int counted;

        private Row(MarketFacts facts, Row market, Level level, String key, String name, Sector sector, String industry, List<StockFacts> stocks,
                    List<Row> rows) {
            this.level = level;
            this.key = key;
            this.name = name;
            this.sector = sector;
            this.industry = industry;
            this.stocks = List.copyOf(stocks);
            this.rows = List.copyOf(rows);
            for (Period period : Period.values()) {
                double change = facts.average(stocks, period.sessions(), 0);
                changes[period.ordinal()] = change;
                leads[period.ordinal()] = market == null ? 0 : change - market.change(period);
            }
            this.line = path(facts, stocks, LINE);
            int up = 0, known = 0;
            for (StockFacts stock : stocks) {
                double change = facts.current(stock) ? facts.change(stock, 1, 0) : Double.NaN;
                if (Double.isNaN(change)) continue;
                known++;
                if (change > 0) up++;
            }
            this.rising = up;
            this.counted = known;
        }

        public Level level() {
            return level;
        }

        /** Names the row within its market: a sector, a sector and an industry, or the ISIN of a share. */
        public String key() {
            return key;
        }

        public String name() {
            return name;
        }

        /** The sector it is or belongs to; empty for the market and for shares nobody has classified. */
        public Optional<Sector> sector() {
            return Optional.ofNullable(sector);
        }

        /** The industry it is or belongs to; empty for the market and a sector. */
        public String industry() {
            return industry;
        }

        /** The shares in it; for a share itself just that one. */
        public List<StockFacts> stocks() {
            return stocks;
        }

        /** What it consists of: industries or shares, the largest first. */
        public List<Row> rows() {
            return rows;
        }

        /** The share of a row that stands for one. */
        public Optional<StockFacts> stock() {
            return level == Level.STOCK ? Optional.of(stocks.getFirst()) : Optional.empty();
        }

        /** Own change in percent; NaN when unknown. */
        public double change(Period period) {
            return changes[period.ordinal()];
        }

        /** Own change minus the change of the whole market, in percentage points: positive means stronger. NaN when unknown. */
        public double lead(Period period) {
            return leads[period.ordinal()];
        }

        /** How many of its shares rose on the market's day. */
        public int rising() {
            return rising;
        }

        /** Of how many shares that is known. */
        public int counted() {
            return counted;
        }

        /** The last quarter as changes in percent since its start, oldest first; shorter when less is known. */
        public double[] line() {
            return line.clone();
        }

        @Override public String toString() {
            return name;
        }
    }

    private final MarketFacts facts;
    private final Row market;
    private final List<Row> sectors;
    private final Map<String, Row> rows = new HashMap<>();
    private final Map<String, Row> parents = new HashMap<>();

    private SectorTree(MarketFacts facts) {
        this.facts = facts;
        this.market = new Row(facts, null, Level.MARKET, "", facts.label(), null, "", List.copyOf(facts.stocks()), List.of());
        Map<Sector, List<StockFacts>> known = new EnumMap<>(Sector.class);
        List<StockFacts> unknown = new ArrayList<>();
        for (StockFacts stock : facts.stocks()) {
            stock.sector().ifPresentOrElse(sector -> known.computeIfAbsent(sector, key -> new ArrayList<>()).add(stock), () -> unknown.add(stock));
        }
        List<Row> found = new ArrayList<>();
        known.forEach((sector, stocks) -> found.add(sector(sector, stocks)));
        found.sort(bySize());
        // Whatever cannot be sorted in comes last, however large it is.
        if (!unknown.isEmpty()) found.add(new Row(facts, market, Level.SECTOR, UNKNOWN, UNKNOWN, null, "", unknown, stocks(unknown, null)));
        this.sectors = List.copyOf(found);
        for (Row sector : sectors) index(sector, null);
    }

    public static SectorTree of(MarketFacts facts) {
        return new SectorTree(facts);
    }

    private Row sector(Sector sector, List<StockFacts> stocks) {
        Map<String, List<StockFacts>> industries = new TreeMap<>();
        for (StockFacts stock : stocks) industries.computeIfAbsent(stock.industry().equals(sector.label()) ? "" : stock.industry(), key -> new ArrayList<>()).add(stock);
        List<Row> inside = new ArrayList<>();
        if (industries.size() == 1) {
            inside.addAll(stocks(stocks, sector));
        } else {
            industries.forEach((industry, members) -> {
                if (industry.isEmpty()) inside.addAll(stocks(members, sector));
                else inside.add(new Row(facts, market, Level.INDUSTRY, sector.name() + "/" + industry, industry, sector, industry, members, stocks(members, sector)));
            });
            inside.sort(bySize());
        }
        return new Row(facts, market, Level.SECTOR, sector.name(), sector.label(), sector, "", stocks, inside);
    }

    private List<Row> stocks(Collection<StockFacts> stocks, Sector sector) {
        return stocks.stream().map(stock -> new Row(facts, market, Level.STOCK, stock.isin(), stock.name(), sector, stock.industry(), List.of(stock), List.of()))
                .sorted(bySize()).toList();
    }

    /** The largest first; without known sizes the one with the most shares. */
    private Comparator<Row> bySize() {
        return Comparator.comparingDouble((Row row) -> row.stocks.stream().mapToDouble(facts::size).filter(size -> size > 0).sum()).reversed()
                .thenComparing(row -> -row.stocks.size()).thenComparing(row -> row.name, String.CASE_INSENSITIVE_ORDER);
    }

    private void index(Row row, Row parent) {
        rows.put(row.key, row);
        if (parent != null) parents.put(row.key, parent);
        for (Row inside : row.rows) index(inside, row);
    }

    /**
     * How an investment in these shares went on from day to day, in percent since its start.
     *
     * @param sessions how many trading days back it starts; fewer when not even half of the shares are known that long
     * @return one value for each day, the first is 0; empty when nothing is known
     */
    public static double[] path(MarketFacts facts, Collection<StockFacts> stocks, int sessions) {
        List<StockFacts> current = stocks.stream().filter(facts::current).toList();
        if (current.isEmpty()) return new double[0];
        int[] known = current.stream().mapToInt(stock -> stock.size() - 1).sorted().toArray();
        int start = Math.min(sessions, known[known.length / 2]);
        if (start < 1) return new double[0];
        double[] path = new double[start + 1];
        for (int back = start; back >= 0; back--) path[start - back] = facts.average(current, start - back, back);
        return Arrays.stream(path).anyMatch(Double::isNaN) ? new double[0] : path;
    }

    public MarketFacts facts() {
        return facts;
    }

    /** The whole market as one row, what everything else is compared with. */
    public Row market() {
        return market;
    }

    /** The largest first; shares nobody has classified come last. */
    public List<Row> sectors() {
        return sectors;
    }

    /** A sector, an industry or a share by its {@link Row#key}. */
    public Optional<Row> find(String key) {
        return Optional.ofNullable(key == null ? null : rows.get(key));
    }

    /** What the row is part of; empty for a sector. */
    public Optional<Row> parent(Row row) {
        return Optional.ofNullable(parents.get(row.key));
    }

    /** A group as somebody types it: a sector or an industry by its name, in any case. */
    public Optional<Row> named(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        Map<String, Row> groups = new LinkedHashMap<>();
        for (Row sector : sectors) groups.put(sector.name.toLowerCase(Locale.GERMAN), sector);
        for (Row sector : sectors) {
            for (Row inside : sector.rows) if (inside.level == Level.INDUSTRY) groups.putIfAbsent(inside.name.toLowerCase(Locale.GERMAN), inside);
        }
        return Optional.ofNullable(groups.get(name.strip().toLowerCase(Locale.GERMAN)));
    }
}
