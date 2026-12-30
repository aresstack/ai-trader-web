package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The market map as a hierarchy sector, industry, share: how large a tile is and what its colour stands for. Every share of
 * the market has its place. Where the value of a company is not known yet, its tile is as large as its turnover suggests
 * and says so. All classes of shares of one company share one tile, so the company counts once.
 */
public final class HeatMap {
    /** What the area of a tile stands for. */
    public enum Size {
        VALUE("Börsenwert", "Je größer das Unternehmen, desto größer die Kachel."),
        TURNOVER("Handelsumsatz", "Je mehr Geld in den letzten 21 Tagen täglich umgesetzt wurde, desto größer die Kachel."),
        EQUAL("Alle gleich", "Jede Aktie hat eine gleich große Kachel.");

        private final String label;
        private final String help;

        Size(String label, String help) {
            this.label = label;
            this.help = help;
        }

        public String label() {
            return label;
        }

        public String help() {
            return help;
        }
    }

    /** The company values are a measure for the areas once this part of the shares has one. */
    public static final double VALUES_NEEDED = 0.6;
    /** A company without any known size still has a tile, as large as a small one. */
    private static final double SMALL = 0.1;

    /**
     * One tile or a frame around tiles.
     *
     * @param row       the group or share in the {@link SectorTree}; for a company with several classes the most traded one
     * @param stocks    for a tile all classes of the company, the most traded first; for a frame all shares inside
     * @param weight    what the area is proportional to
     * @param estimated whether the weight had to be guessed from the turnover
     * @param change    change over the period in percent; NaN when unknown, which is not zero
     * @param children  what stands inside a frame, the largest first
     */
    public record Cell(SectorTree.Row row, List<StockFacts> stocks, double weight, boolean estimated, double change, List<Cell> children) {
        public boolean leaf() {
            return row.level() == Level.STOCK;
        }

        public Level level() {
            return row.level();
        }

        public String key() {
            return row.key();
        }

        public String name() {
            return row.name();
        }
    }

    private final SectorTree tree;
    private final Period period;
    private final Size size;
    private final List<Cell> sectors;

    private HeatMap(SectorTree tree, Period period, Size size, List<Cell> sectors) {
        this.tree = tree;
        this.period = period;
        this.size = size;
        this.sectors = List.copyOf(sectors);
    }

    /** @param size wanted measure; whether there is enough for it say {@link #valuesKnown} and {@link #turnoverKnown} */
    public static HeatMap of(SectorTree tree, Period period, Size size) {
        return new HeatMap(tree, period, size, new Builder(tree, period, size).sectors());
    }

    private static final class Builder {
        private static final Comparator<Cell> LARGEST = Comparator.comparingDouble(Cell::weight).reversed();

        private final SectorTree tree;
        private final MarketFacts facts;
        private final Period period;
        private final Size size;
        private final double perTurnover;
        private final double small;
        private final Set<String> placed = new HashSet<>();

        Builder(SectorTree tree, Period period, Size size) {
            this.tree = tree;
            this.facts = tree.facts();
            this.period = period;
            this.size = size;
            this.perTurnover = size == Size.VALUE ? valuePerTurnover(facts) : Double.NaN;
            this.small = facts.stocks().stream().mapToDouble(this::weight).filter(weight -> weight > 0).min().orElse(1) * SMALL;
        }

        List<Cell> sectors() {
            return inside(tree.sectors());
        }

        private List<Cell> inside(List<SectorTree.Row> rows) {
            List<Cell> cells = new ArrayList<>();
            for (SectorTree.Row row : rows) {
                if (row.level() == Level.STOCK) {
                    // The other classes of a company already shown have their place on its tile.
                    if (!placed.contains(row.key())) cells.add(tile(row.stock().orElseThrow()));
                    continue;
                }
                List<Cell> inside = inside(row.rows());
                if (inside.isEmpty()) continue;
                cells.add(new Cell(row, row.stocks(), inside.stream().mapToDouble(Cell::weight).sum(), false, row.change(period), inside));
            }
            cells.sort(LARGEST);
            return List.copyOf(cells);
        }

        private Cell tile(StockFacts stock) {
            List<StockFacts> classes = facts.classes(stock).stream().filter(share -> facts.find(share.isin()).isPresent()).toList();
            double weight = 0;
            boolean estimated = false;
            for (StockFacts share : classes) {
                placed.add(share.isin());
                double own = weight(share);
                weight += own > 0 ? own : small;
                estimated |= size == Size.VALUE && Double.isNaN(facts.size(share));
            }
            StockFacts first = classes.getFirst();
            return new Cell(tree.find(first.isin()).orElseThrow(), classes, size == Size.EQUAL ? 1 : weight, estimated,
                    facts.current(first) ? facts.change(first, period.sessions(), 0) : Double.NaN, List.of());
        }

        private double weight(StockFacts stock) {
            return switch (size) {
                case EQUAL -> 1;
                case TURNOVER -> turnover(facts, stock);
                case VALUE -> {
                    double value = facts.size(stock);
                    yield Double.isNaN(value) ? turnover(facts, stock) * perTurnover : value;
                }
            };
        }
    }

    /** Money that changes hands in the share on a usual day. */
    private static double turnover(MarketFacts facts, StockFacts stock) {
        return facts.inSizeCurrency(stock, facts.value(stock, Measure.TURNOVER, 0) * 1e6);
    }

    /** What companies of this market are worth for each unit their shares turn over in a day: the middle of those known. */
    private static double valuePerTurnover(MarketFacts facts) {
        double[] known = facts.stocks().stream().mapToDouble(stock -> facts.size(stock) / turnover(facts, stock))
                .filter(ratio -> ratio > 0 && !Double.isInfinite(ratio)).sorted().toArray();
        return known.length == 0 ? Double.NaN : known[known.length / 2];
    }

    /** Whether enough company values are known for {@link Size#VALUE}. */
    public static boolean valuesKnown(MarketFacts facts) {
        return !facts.stocks().isEmpty() && knownValues(facts) >= VALUES_NEEDED * facts.stocks().size();
    }

    /** Of how many shares the value of the company is known. */
    public static int knownValues(MarketFacts facts) {
        return (int) facts.stocks().stream().filter(stock -> !Double.isNaN(facts.size(stock))).count();
    }

    /** Whether the turnover of at least most shares is known, e.g. not on a venue that states none. */
    public static boolean turnoverKnown(MarketFacts facts) {
        return !facts.stocks().isEmpty() && facts.stocks().stream().filter(stock -> turnover(facts, stock) > 0).count() >= VALUES_NEEDED * facts.stocks().size();
    }

    public SectorTree tree() {
        return tree;
    }

    public Period period() {
        return period;
    }

    public Size size() {
        return size;
    }

    public List<Cell> sectors() {
        return sectors;
    }

    /** All tiles in the order of the map. */
    public List<Cell> tiles() {
        List<Cell> tiles = new ArrayList<>();
        collect(sectors, tiles);
        return tiles;
    }

    private static void collect(List<Cell> cells, List<Cell> tiles) {
        for (Cell cell : cells) {
            if (cell.leaf()) tiles.add(cell);
            else collect(cell.children(), tiles);
        }
    }

    /** The tile of a share, whichever class is asked for. */
    public Optional<Cell> tile(String isin) {
        return isin == null ? Optional.empty() : tiles().stream().filter(cell -> cell.stocks().stream().anyMatch(stock -> stock.isin().equals(isin))).findFirst();
    }

    /** A sector or an industry by its key in the {@link SectorTree}. */
    public Optional<Cell> frame(String key) {
        if (key == null) return Optional.empty();
        for (Cell sector : sectors) {
            if (sector.key().equals(key)) return Optional.of(sector);
            for (Cell inside : sector.children()) if (!inside.leaf() && inside.key().equals(key)) return Optional.of(inside);
        }
        return Optional.empty();
    }
}
