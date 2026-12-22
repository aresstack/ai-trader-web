package com.aresstack.aitrader.analysis.contribution;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Contributions of all members for all columns of an index series, plus the observed index and
 * what the known contributions leave unexplained.
 *
 * <p>Column {@code i} holds the change from the previous close to the close of column {@code i};
 * column 0 has no previous close inside the series and therefore no values.
 */
public final class ContributionMatrix {
    /** What a number is measured in. */
    public enum Unit { POINTS, PERCENT }

    /** Why a cell has a value or not; a missing price never counts as "unchanged". */
    public enum Cell { VALUE, MISSING, NOT_MEMBER }

    /** How to order the members for a selection. */
    public enum Order { NET, IMPULSE, NAME, GROUP, WEIGHT }

    /** One member with its cells. */
    public static final class Row {
        private final MemberSeries member;
        private final double weight;
        private final double[] points;
        private final double[] percent;
        private final Cell[] cells;
        private final double perPrice;
        private final double[] closes;

        /**
         * @param perPrice index points per unit of price, {@code NaN} without a weight
         * @param closes   the closes the cells were calculated from (splits taken out)
         */
        Row(MemberSeries member, double weight, double[] points, double[] percent, Cell[] cells, double perPrice, double[] closes) {
            this.perPrice = perPrice;
            this.closes = closes;
            this.member = member;
            this.weight = weight;
            this.points = points;
            this.percent = percent;
            this.cells = cells;
        }

        public MemberSeries member() {
            return member;
        }

        /** Weight at the anchor as a decimal fraction; {@code NaN} when unknown. */
        public double weight() {
            return weight;
        }

        public Cell cell(int column) {
            return cells[column];
        }

        /** Change of the column in the given unit; {@code NaN} without a value. */
        public double value(int column, Unit unit) {
            return unit == Unit.POINTS ? points[column] : percent[column];
        }

        /** Weight at the start of a column, carried along with the prices; {@code NaN} when unknown. */
        public double startWeight(int column, ContributionMatrix matrix) {
            if (column < 1 || Double.isNaN(perPrice) || cells[column] != Cell.VALUE) return Double.NaN;
            // The close the column's change is measured from, and the index level at that same close.
            for (int before = column - 1; before >= 0; before--) {
                if (cells[before] == Cell.NOT_MEMBER) break;
                if (Double.isNaN(closes[before])) continue;
                double level = matrix.index.closes()[before];
                return Double.isNaN(level) || level == 0 ? Double.NaN : perPrice * closes[before] / level;
            }
            return Double.NaN;
        }
    }

    /**
     * A member over a selection of columns.
     *
     * @param net     sum of the contributions in points, or the chained return in percent
     * @param impulse the single cell with the largest magnitude, signed; shows moves that cancelled out later
     * @param valued  number of cells with a value
     */
    public record Line(Row row, double net, double impulse, int valued) {
        public boolean known() {
            return valued > 0;
        }
    }

    /**
     * A selection of columns summed up.
     *
     * @param indexChange observed change of the index in points
     * @param positive    sum of all positive net contributions (points; {@code NaN} without weights)
     * @param negative    sum of all negative net contributions
     * @param difference  observed change minus all known contributions; kept apart from "other members"
     * @param rising      members with a positive return, likewise falling, unchanged and unknown
     */
    public record Summary(int from, int to, Unit unit, double indexChange, double positive, double negative,
                          double difference, int rising, int falling, int unchanged, int unknown, List<Line> lines) {
        /** Sum of the known contributions in points. */
        public double known() {
            return positive + negative;
        }

        /**
         * The lines to show: the pinned ones and the first {@code limit} of the order; the rest is
         * one sum. A negative limit shows all.
         */
        public Shown shown(int limit, Set<String> pinned) {
            List<Line> visible = new ArrayList<>();
            double others = 0;
            int otherCount = 0;
            boolean otherKnown = false;
            for (Line line : lines) {
                boolean keep = limit < 0 || visible.size() < limit || pinned.contains(line.row().member().id());
                if (keep) {
                    visible.add(line);
                } else {
                    otherCount++;
                    if (line.known() && unit == Unit.POINTS) {
                        others += line.net();
                        otherKnown = true;
                    }
                }
            }
            return new Shown(visible, otherCount, otherKnown ? others : Double.NaN);
        }
    }

    /** @param others sum of the hidden members in points; {@code NaN} in percent or when none is known */
    public record Shown(List<Line> visible, int otherCount, double others) { }

    /**
     * How much of the index the data covers.
     *
     * @param weightSum sum of the known weights as a decimal fraction; {@code NaN} without weights
     */
    public record Coverage(int members, int priced, int weighted, double weightSum) { }

    private final IndexSeries index;
    private final List<Row> rows;
    private final double[] indexChange;
    private final double[] difference;
    private final boolean[] gap;
    private final IndexWeights weights;
    private final Coverage coverage;

    ContributionMatrix(IndexSeries index, List<Row> rows, double[] indexChange, double[] difference, boolean[] gap,
                       IndexWeights weights, Coverage coverage) {
        this.index = index;
        this.rows = List.copyOf(rows);
        this.indexChange = indexChange;
        this.difference = difference;
        this.gap = gap;
        this.weights = weights;
        this.coverage = coverage;
    }

    public int columns() {
        return index.size();
    }

    public Instant time(int column) {
        return index.times()[column];
    }

    public IndexSeries index() {
        return index;
    }

    public List<Row> rows() {
        return rows;
    }

    /** True when point contributions exist; otherwise only the percentage matrix is meaningful. */
    public boolean hasPoints() {
        return weights != null && coverage.weighted() > 0;
    }

    /** The weights used, or {@code null}. */
    public IndexWeights weights() {
        return weights;
    }

    public Coverage coverage() {
        return coverage;
    }

    /** Observed change of the index in a column, in points; {@code NaN} for column 0 or without a level. */
    public double indexChange(int column) {
        return indexChange[column];
    }

    /** Observed index change of a column in percent of the previous close. */
    public double indexPercent(int column) {
        if (column < 1 || Double.isNaN(indexChange[column])) return Double.NaN;
        double before = index.closes()[column] - indexChange[column];
        return before == 0 ? Double.NaN : indexChange[column] / before * 100;
    }

    /** Observed change minus the known contributions of a column; {@code NaN} without weights. */
    public double difference(int column) {
        return difference[column];
    }

    /** True when the column starts after a pause (night, weekend, holiday): its change contains the opening gap. */
    public boolean opensAfterGap(int column) {
        return gap[column];
    }

    /**
     * A member's value from the start of a selection up to the end of a column: contributions are
     * added, returns are chained.
     */
    public double cumulative(Row row, int from, int column, Unit unit) {
        double sum = 0;
        double chain = 1;
        boolean any = false;
        for (int i = Math.max(1, from); i <= column; i++) {
            double value = row.value(i, unit);
            if (Double.isNaN(value)) continue;
            any = true;
            sum += value;
            chain *= 1 + value / 100;
        }
        return !any ? Double.NaN : unit == Unit.POINTS ? sum : (chain - 1) * 100;
    }

    /** Observed index change from the start of a selection up to the end of a column, in points. */
    public double cumulativeIndex(int from, int column) {
        double sum = 0;
        boolean any = false;
        for (int i = Math.max(1, from); i <= column; i++) {
            if (Double.isNaN(indexChange[i])) continue;
            any = true;
            sum += indexChange[i];
        }
        return any ? sum : Double.NaN;
    }

    /** Sum up the columns {@code from..to} (both included) and order the members. */
    public Summary summarize(int from, int to, Unit unit, Order order) {
        int first = Math.max(1, Math.min(from, to));
        int last = Math.min(columns() - 1, Math.max(from, to));
        List<Line> lines = new ArrayList<>();
        double positive = 0;
        double negative = 0;
        int rising = 0;
        int falling = 0;
        int unchanged = 0;
        int unknown = 0;
        for (Row row : rows) {
            double impulse = Double.NaN;
            int valued = 0;
            for (int i = first; i <= last; i++) {
                double value = row.value(i, unit);
                if (Double.isNaN(value)) continue;
                valued++;
                if (Double.isNaN(impulse) || Math.abs(value) > Math.abs(impulse)) impulse = value;
            }
            double net = cumulative(row, first, last, unit);
            lines.add(new Line(row, net, impulse, valued));
            double move = cumulative(row, first, last, Unit.PERCENT);
            if (Double.isNaN(move)) unknown++;
            else if (move > 0) rising++;
            else if (move < 0) falling++;
            else unchanged++;
            double points = cumulative(row, first, last, Unit.POINTS);
            if (!Double.isNaN(points)) {
                if (points > 0) positive += points;
                else negative += points;
            }
        }
        lines.sort(comparator(order));
        double change = cumulativeIndex(first, last);
        double rest = hasPoints() && !Double.isNaN(change) ? change - positive - negative : Double.NaN;
        return new Summary(first, last, unit, change, hasPoints() ? positive : Double.NaN, hasPoints() ? negative : Double.NaN,
                rest, rising, falling, unchanged, unknown, List.copyOf(lines));
    }

    private static Comparator<Line> comparator(Order order) {
        Comparator<Line> byName = Comparator.comparing(line -> line.row().member().name(), String.CASE_INSENSITIVE_ORDER);
        Comparator<Line> known = Comparator.comparing(line -> !line.known());
        return switch (order) {
            case NET -> known.thenComparing(Comparator.comparingDouble((Line line) -> -magnitude(line.net()))).thenComparing(byName);
            case IMPULSE -> known.thenComparing(Comparator.comparingDouble((Line line) -> -magnitude(line.impulse()))).thenComparing(byName);
            case NAME -> byName;
            case GROUP -> Comparator.comparing((Line line) -> line.row().member().group().isEmpty())
                    .thenComparing(line -> line.row().member().group(), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(Comparator.comparingDouble((Line line) -> -magnitude(line.net()))).thenComparing(byName);
            case WEIGHT -> Comparator.comparingDouble((Line line) -> -magnitude(line.row().weight())).thenComparing(byName);
        };
    }

    private static double magnitude(double value) {
        return Double.isNaN(value) ? -1 : Math.abs(value);
    }
}
