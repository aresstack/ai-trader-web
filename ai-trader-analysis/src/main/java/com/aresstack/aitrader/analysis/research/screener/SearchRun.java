package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs a search over a market. A number nobody knows never fails a share and never lets it pass: the share is counted as
 * not judged, so the user sees how much of the market an answer rests on.
 */
public final class SearchRun {
    public enum Verdict { PASS, FAIL, UNKNOWN }

    /**
     * One condition judged for one share.
     *
     * @param value   the left side of a comparison; NaN where there is none
     * @param target  the right side; for BETWEEN its lower end
     * @param day     the day a crossing or a pattern happened; null otherwise
     * @param pattern the pattern that was found; null otherwise
     */
    public record Check(Condition condition, Verdict verdict, double value, double target, LocalDate day, PatternMatch pattern) {
        static Check of(Condition condition, Verdict verdict, double value, double target) {
            return new Check(condition, verdict, value, target, null, null);
        }
    }

    private static final int NEAREST = 5;

    private SearchRun() {
    }

    public static SearchResult run(StockSearch search, MarketFacts market) {
        record Found(StockFacts stock, List<Check> checks, double order, double size) {
        }
        List<Found> hits = new ArrayList<>(), missed = new ArrayList<>();
        int assessed = 0;
        for (StockFacts stock : market.stocks()) {
            if (!market.current(stock)) continue;
            List<Check> checks = check(search, market, stock, 0);
            Verdict verdict = verdict(checks);
            if (verdict == Verdict.UNKNOWN) continue;
            assessed++;
            Found found = new Found(stock, checks, order(search, market, stock, checks), market.value(stock, Measure.TURNOVER, 0));
            (verdict == Verdict.PASS ? hits : missed).add(found);
        }
        boolean descending = search.descending() || search.order() == null;
        hits.sort(Comparator.<Found>comparingDouble(found -> Double.isNaN(found.order()) ? Double.POSITIVE_INFINITY : descending ? -found.order() : found.order())
                .thenComparingDouble(found -> Double.isNaN(found.size()) ? 0 : -found.size()));
        List<Hit> found = hits.stream().map(one -> new Hit(one.stock(), HitReason.of(search, market, one.stock(), one.checks()),
                verdict(check(search, market, one.stock(), 1)) == Verdict.FAIL)).toList();
        List<Hit> nearest = new ArrayList<>();
        if (found.isEmpty()) {
            Map<Condition, Double> spreads = new HashMap<>();
            Map<Found, Double> distances = new HashMap<>();
            for (Found one : missed) distances.put(one, distance(one.checks(), spreads, market));
            missed.stream().filter(one -> distances.get(one) < Double.POSITIVE_INFINITY).sorted(Comparator.comparingDouble(distances::get)).limit(NEAREST)
                    .forEach(one -> nearest.add(new Hit(one.stock(), HitReason.missing(one.stock(), one.checks()), false)));
        }
        return new SearchResult(search, market.code(), market.label(), market.session(), market.members(), assessed, found, nearest);
    }

    private static double order(StockSearch search, MarketFacts market, StockFacts stock, List<Check> checks) {
        if (search.order() != null) return value(search.order(), market, stock, 0);
        return checks.stream().filter(check -> check.day() != null).mapToDouble(check -> check.day().toEpochDay()).max().orElse(Double.NaN);
    }

    /** Every condition of the search for one share, {@code back} trading days before the market's day. */
    public static List<Check> check(StockSearch search, MarketFacts market, StockFacts stock, int back) {
        return search.conditions().stream().map(condition -> check(condition, market, stock, back)).toList();
    }

    public static Verdict verdict(List<Check> checks) {
        if (checks.stream().anyMatch(check -> check.verdict() == Verdict.FAIL)) return Verdict.FAIL;
        return checks.stream().anyMatch(check -> check.verdict() == Verdict.UNKNOWN) ? Verdict.UNKNOWN : Verdict.PASS;
    }

    static double value(Operand operand, MarketFacts market, StockFacts stock, int back) {
        return switch (operand) {
            case Operand.OfMeasure one -> market.value(stock, one.measure(), back);
            case Operand.OfIndicator indicator -> stock.indicator(indicator.spec(), indicator.line(), back + market.ahead(stock));
            case Operand.Fixed fixed -> fixed.value();
        };
    }

    static Check check(Condition condition, MarketFacts market, StockFacts stock, int back) {
        return switch (condition) {
            case Comparison one -> compare(one, market, stock, back);
            case PatternSeen seen -> pattern(seen, stock, back + market.ahead(stock));
            case InSector wanted -> Check.of(wanted, stock.sector().isEmpty() ? Verdict.UNKNOWN : in(wanted, stock) ? Verdict.PASS : Verdict.FAIL,
                    Double.NaN, Double.NaN);
        };
    }

    private static boolean in(InSector wanted, StockFacts stock) {
        return stock.sector().filter(wanted.sectors()::contains).isPresent()
                || wanted.industries().stream().anyMatch(industry -> industry.equalsIgnoreCase(stock.industry()));
    }

    private static Check compare(Comparison one, MarketFacts market, StockFacts stock, int back) {
        double left = value(one.left(), market, stock, back);
        if (!one.relation().compares()) {
            double before = value(one.left(), market, stock, back + one.days());
            return Check.of(one, judged(left, before, one.relation() == Condition.Relation.RISING ? left > before : left < before), left, before);
        }
        double right = value(one.right(), market, stock, back);
        return switch (one.relation()) {
            case ABOVE -> Check.of(one, judged(left, right, left >= right), left, right);
            case BELOW -> Check.of(one, judged(left, right, left <= right), left, right);
            case BETWEEN -> {
                double upper = value(one.upper(), market, stock, back);
                yield Check.of(one, judged(left, right + upper, left >= Math.min(right, upper) && left <= Math.max(right, upper)), left,
                        left > Math.max(right, upper) ? Math.max(right, upper) : Math.min(right, upper));
            }
            default -> crossed(one, market, stock, back, left, right);
        };
    }

    private static Check crossed(Comparison one, MarketFacts market, StockFacts stock, int back, double left, double right) {
        int up = one.relation() == Condition.Relation.CROSSED_ABOVE ? 1 : -1;
        for (int i = back; i < back + one.days(); i++) {
            double now = value(one.left(), market, stock, i) - value(one.right(), market, stock, i);
            double before = value(one.left(), market, stock, i + 1) - value(one.right(), market, stock, i + 1);
            if (Double.isNaN(now) || Double.isNaN(before)) return Check.of(one, Verdict.UNKNOWN, left, right);
            if (now * up > 0 && before * up <= 0) {
                return new Check(one, Verdict.PASS, left, right, stock.day(i + market.ahead(stock)), null);
            }
        }
        return Check.of(one, Verdict.FAIL, left, right);
    }

    private static Verdict judged(double left, double right, boolean met) {
        return Double.isNaN(left) || Double.isNaN(right) ? Verdict.UNKNOWN : met ? Verdict.PASS : Verdict.FAIL;
    }

    /** A candle pattern counts on its last candle, a formation on the day it was confirmed. */
    private static Check pattern(PatternSeen seen, StockFacts stock, int back) {
        int last = stock.size() - 1 - back;
        if (last < StockFacts.MONTH) return Check.of(seen, Verdict.UNKNOWN, Double.NaN, Double.NaN);
        PatternMatch best = null;
        int bestAt = -1;
        for (PatternMatch match : stock.patterns()) {
            if (!seen.kinds().isEmpty() && !seen.kinds().contains(match.kind())) continue;
            if (seen.direction() != null && seen.direction() != match.direction()) continue;
            if (seen.kinds().isEmpty() && match.kind().category() == PatternCategory.TREND) continue;
            int at = match.kind().category() == PatternCategory.CHART ? match.resolvedIndex() : match.knownIndex();
            if (at < 0 || at > last || match.kind().category() == PatternCategory.CHART && !match.confirmed()) continue;
            if (at > bestAt || at == bestAt && match.kind().category() == PatternCategory.CHART && best.kind().category() != PatternCategory.CHART) {
                best = match;
                bestAt = at;
            }
        }
        if (best == null) return Check.of(seen, Verdict.FAIL, Double.NaN, Double.NaN);
        int age = last - bestAt;
        return new Check(seen, age < seen.days() ? Verdict.PASS : Verdict.FAIL, age, seen.days() - 1, stock.day(stock.size() - 1 - bestAt), best);
    }

    /** How far a share is from meeting all conditions, each measured by how much the shares of the market usually differ. */
    private static double distance(List<Check> checks, Map<Condition, Double> spreads, MarketFacts market) {
        double sum = 0;
        for (Check check : checks) {
            if (check.verdict() == Verdict.PASS) continue;
            if (check.condition() instanceof InSector || Double.isNaN(check.value()) || Double.isNaN(check.target())) return Double.POSITIVE_INFINITY;
            double spread = spreads.computeIfAbsent(check.condition(), condition -> spread(condition, market));
            sum += Math.abs(check.value() - check.target()) / spread;
        }
        return sum;
    }

    private static double spread(Condition condition, MarketFacts market) {
        double sum = 0, squares = 0;
        int count = 0;
        for (StockFacts stock : market.stocks()) {
            Check check = check(condition, market, stock, 0);
            double off = check.value() - check.target();
            if (Double.isNaN(off)) continue;
            sum += off;
            squares += off * off;
            count++;
        }
        double variance = count < 2 ? 0 : squares / count - sum / count * (sum / count);
        return variance > 1e-12 ? Math.sqrt(variance) : 1;
    }
}
