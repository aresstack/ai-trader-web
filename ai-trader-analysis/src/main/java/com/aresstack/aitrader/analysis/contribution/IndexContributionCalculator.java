package com.aresstack.aitrader.analysis.contribution;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds the {@link ContributionMatrix} from the observed index, the aligned member prices and,
 * when known, the weights.
 *
 * <p>Rules: only synchronised closes are compared, each with the previous close of the same
 * member (never highs or lows of different moments). A missing price leaves the cell empty; the
 * next price is compared with the last known one, so nothing is lost and nothing is invented.
 * A member counts only while it belongs to the index. Splits are taken out of the prices; a
 * distribution is added back for a performance index and left in for a price index, unless the
 * prices are already adjusted.
 */
public final class IndexContributionCalculator {
    private IndexContributionCalculator() {
    }

    public static ContributionMatrix compute(IndexSeries index, List<MemberSeries> members, IndexWeights weights) {
        return compute(index, members, weights, List.of(), IndexVariant.PRICE, false);
    }

    /**
     * @param weights        may be null: then only percentages are calculated
     * @param actions        splits and distributions inside the series
     * @param pricesAdjusted true when the price source already took the actions out; they are then ignored
     */
    public static ContributionMatrix compute(IndexSeries index, List<MemberSeries> members, IndexWeights weights,
                                             List<CorporateAction> actions, IndexVariant variant, boolean pricesAdjusted) {
        int columns = index.size();
        double[] indexChange = new double[columns];
        boolean[] gap = new boolean[columns];
        Arrays.fill(indexChange, Double.NaN);
        int previousLevel = -1;
        for (int i = 0; i < columns; i++) {
            double level = index.closes()[i];
            if (i > 0) gap[i] = index.times()[i].toEpochMilli() - index.times()[i - 1].toEpochMilli() > index.period().toMillis() * 3 / 2;
            if (Double.isNaN(level)) continue;
            if (previousLevel >= 0) indexChange[i] = level - index.closes()[previousLevel];
            previousLevel = i;
        }
        int anchor = weights == null ? -1 : weights.anchorColumn() < 0 ? columns - 1 : Math.min(weights.anchorColumn(), columns - 1);
        List<ContributionMatrix.Row> rows = new ArrayList<>();
        double[] known = new double[columns];
        int priced = 0;
        int weighted = 0;
        double weightSum = 0;
        for (MemberSeries member : members) {
            if (member.closes().length != columns) throw new IllegalArgumentException("Member " + member.id() + " is not aligned to the index.");
            double[] closes = member.closes().clone();
            double[] addBack = new double[columns];
            if (!pricesAdjusted) apply(actions, member, index, closes, addBack, variant);
            // A performance index reinvests a distribution in the same share: from the ex date on
            // the index holds more of it. Putting the prices on that growing holding keeps one
            // constant k over the whole series.
            double holding = 1;
            for (int i = 0; i < columns; i++) {
                if (addBack[i] != 0 && usable(closes[i])) holding *= (closes[i] + addBack[i]) / closes[i];
                closes[i] *= holding;
            }
            Double weight = weights == null ? null : weights.weights().get(member.id());
            // k = index points per unit of price: constant between two adjustments of the index.
            // Without a price at the anchor the weight is applied at the nearest priced column: that
            // assumes the member moved with the index in between, the best guess without the price.
            double perPrice = Double.NaN;
            if (weight != null && anchor >= 0) {
                int at = nearest(closes, index.closes(), anchor);
                if (at >= 0) perPrice = index.closes()[at] * weight / closes[at];
            }
            double[] points = new double[columns];
            double[] percent = new double[columns];
            ContributionMatrix.Cell[] cells = new ContributionMatrix.Cell[columns];
            Arrays.fill(points, Double.NaN);
            Arrays.fill(percent, Double.NaN);
            int previous = -1;
            boolean anyPrice = false;
            for (int i = 0; i < columns; i++) {
                if (!member.memberAt(index.times()[i])) {
                    cells[i] = ContributionMatrix.Cell.NOT_MEMBER;
                    previous = -1;
                    continue;
                }
                if (Double.isNaN(closes[i])) {
                    cells[i] = ContributionMatrix.Cell.MISSING;
                    continue;
                }
                anyPrice = true;
                if (previous < 0 || closes[previous] == 0) {
                    cells[i] = ContributionMatrix.Cell.MISSING;
                    previous = i;
                    continue;
                }
                double change = closes[i] - closes[previous];
                percent[i] = change / closes[previous] * 100;
                if (!Double.isNaN(perPrice)) {
                    points[i] = perPrice * change;
                    known[i] += points[i];
                }
                cells[i] = ContributionMatrix.Cell.VALUE;
                previous = i;
            }
            if (anyPrice) priced++;
            if (weight != null) {
                weighted++;
                weightSum += weight;
            }
            rows.add(new ContributionMatrix.Row(member, weight == null ? Double.NaN : weight, points, percent, cells, perPrice, closes));
        }
        double[] difference = new double[columns];
        Arrays.fill(difference, Double.NaN);
        if (weighted > 0) {
            for (int i = 1; i < columns; i++) {
                if (!Double.isNaN(indexChange[i])) difference[i] = indexChange[i] - known[i];
            }
        }
        return new ContributionMatrix(index, rows, indexChange, difference, gap, weights,
                new ContributionMatrix.Coverage(members.size(), priced, weighted, weighted > 0 ? weightSum : Double.NaN));
    }

    /** The column nearest to the anchor (looking back first) where both the member and the index have a value. */
    private static int nearest(double[] closes, double[] levels, int anchor) {
        for (int i = anchor; i >= 0; i--) if (usable(closes[i]) && usable(levels[i])) return i;
        for (int i = anchor + 1; i < closes.length; i++) if (usable(closes[i]) && usable(levels[i])) return i;
        return -1;
    }

    private static boolean usable(double value) {
        return !Double.isNaN(value) && value != 0;
    }

    /**
     * Put all prices on the share count of the end of the series (a split changes no value), and
     * note per column what a performance index adds back on an ex date.
     */
    private static void apply(List<CorporateAction> actions, MemberSeries member, IndexSeries index, double[] closes,
                              double[] addBack, IndexVariant variant) {
        for (CorporateAction action : actions) {
            if (!action.memberId().equals(member.id())) continue;
            int first = -1;
            for (int i = 0; i < index.size(); i++) {
                // A column reflects the action when it ends after the action's instant.
                if (index.times()[i].plus(index.period()).isAfter(action.at())) {
                    first = i;
                    break;
                }
            }
            if (first < 0) continue;
            if (action.kind() == CorporateAction.Kind.SPLIT) {
                for (int i = 0; i < first; i++) closes[i] /= action.amount();
            } else if (variant == IndexVariant.PERFORMANCE) {
                // The first column with a price on or after the ex date carries the distribution.
                // The amount is put on the same share count as the prices: a later split divides it too.
                double amount = action.amount();
                for (CorporateAction later : actions) {
                    if (later.memberId().equals(member.id()) && later.kind() == CorporateAction.Kind.SPLIT && later.at().isAfter(action.at())) {
                        amount /= later.amount();
                    }
                }
                for (int i = first; i < index.size(); i++) {
                    if (!Double.isNaN(closes[i])) {
                        addBack[i] += amount;
                        break;
                    }
                }
            }
        }
    }
}
