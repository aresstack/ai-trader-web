package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.Condition.Relation;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a condition starts with when somebody picks a number, an indicator, a pattern or a sector: a usual relation and a
 * usual value, so that every pick finds something at once and only has to be adjusted.
 */
public final class UsualConditions {
    /** A line of an indicator a condition can use. */
    public record Line(String key, String label) {
    }

    private static final Map<IndicatorType, List<Line>> LINES = new ConcurrentHashMap<>();

    private UsualConditions() {
    }

    public static Condition of(Measure measure) {
        Operand left = Operand.of(measure);
        return switch (measure) {
            case PRICE -> Comparison.above(left, Operand.of(ReadySearches.LONG_TREND));
            case CHANGE -> below(left, -3);
            case CHANGE_WEEK -> below(left, -5);
            case CHANGE_MONTH, REVENUE_GROWTH, PROFIT_GROWTH, MARGIN, MARKET_CAP -> above(left, 10);
            case CHANGE_QUARTER -> above(left, 15);
            case CHANGE_YEAR -> above(left, 25);
            case GAP, DAY_RANGE, VOLUME_RATIO, AGAINST_MARKET -> above(left, 2);
            case FROM_HIGH -> Comparison.between(left, -12, -5);
            case FROM_YEAR_HIGH -> above(left, -5);
            case FROM_YEAR_LOW -> below(left, 10);
            case DAYS_SINCE_YEAR_HIGH, DAYS_SINCE_YEAR_LOW, PS -> below(left, 5);
            case FALLING_DAYS, RISING_DAYS, AGAINST_SECTOR_MONTH, AGAINST_MARKET_MONTH, DIVIDEND_YIELD -> above(left, 3);
            case TURNOVER -> above(left, 100);
            case VOLUME -> above(left, 1_000_000);
            case AGAINST_SECTOR -> below(left, -2);
            case AGAINST_SECTOR_WEEK, PB -> below(left, measure == Measure.PB ? 3 : -3);
            case PE -> below(left, 20);
            case EARNINGS_IN -> below(left, 7);
        };
    }

    /** A line over the price is compared with the price; an indicator with a scale of its own with where it says "too low" or "strong". */
    public static Condition of(IndicatorType type) {
        IndicatorSpec spec = IndicatorSpec.of(type);
        Operand indicator = Operand.of(spec);
        // The price never leaves the range of its own days; a new high or low moves the range.
        if (type == IndicatorType.HIGHEST) return Comparison.rising(indicator, 1);
        if (type == IndicatorType.LOWEST) return new Comparison(indicator, Relation.FALLING, null, null, 1);
        if (type.placement() == IndicatorPlacement.OVERLAY) {
            Operand line = switch (type) {
                case SMA, EMA, WMA -> Operand.of(spec.with("period", 50));
                case BOLLINGER, ENVELOPES -> new Operand.OfIndicator(spec, "lower");
                default -> indicator;
            };
            return type == IndicatorType.BOLLINGER || type == IndicatorType.ENVELOPES ? Comparison.below(Operand.of(Measure.PRICE), line)
                    : Comparison.above(Operand.of(Measure.PRICE), line);
        }
        return switch (type) {
            case RSI, STOCHASTIC_FAST, STOCHASTIC_SLOW, CCI, WILLIAMS_R -> below(indicator, spec.value("lower"));
            case MACD, TRADERS_DYNAMIC -> new Comparison(indicator, Relation.CROSSED_ABOVE, new Operand.OfIndicator(spec, "signal"), null, 3);
            case ADX, DMI -> above(indicator, 25);
            case AROON -> above(indicator, 70);
            case MOMENTUM, ROC, TREND_DETECTION -> above(indicator, 0);
            case HISTORICAL_VOLATILITY -> above(indicator, 30);
            case AD_OSCILLATOR -> above(indicator, 0.5);
            // Amounts without a scale: only their direction says something.
            default -> Comparison.rising(indicator, 10);
        };
    }

    /** A chart pattern that is read as a sign of rising prices. */
    public static Condition pattern() {
        return new PatternSeen(EnumSet.copyOf(PatternKind.of(PatternCategory.CHART)), PatternDirection.BULLISH, 5);
    }

    public static Condition of(Sector sector) {
        return new InSector(Set.of(sector), Set.of());
    }

    private static Comparison above(Operand left, double value) {
        return Comparison.above(left, Operand.of(value));
    }

    private static Comparison below(Operand left, double value) {
        return Comparison.below(left, Operand.of(value));
    }

    // ── What can be picked ──────────────────────────────────────

    /** The chart's indicators a condition can use; company figures are measures here. */
    public static List<IndicatorType> indicators(IndicatorPlacement placement) {
        return Arrays.stream(IndicatorType.values()).filter(type -> !type.fundamental() && type.placement() == placement).toList();
    }

    /** The lines of an indicator, the main one first. */
    public static List<Line> lines(IndicatorType type) {
        return LINES.computeIfAbsent(type, wanted -> {
            List<IndicatorLine> lines = new Ta4jIndicatorEngine().compute(IndicatorSpec.of(wanted), someCandles()).lines();
            return lines.stream().map(line -> new Line(line.key(), line.label())).toList();
        });
    }

    /** The names of the lines do not depend on the prices; any will do. */
    private static List<Candle> someCandles() {
        List<Candle> candles = new ArrayList<>();
        Instant day = Instant.parse("2020-01-01T12:00:00Z");
        for (int i = 0; i < 120; i++) {
            double close = 100 + 10 * Math.sin(i / 7d);
            candles.add(new Candle(day.plus(i, ChronoUnit.DAYS), BigDecimal.valueOf(close - 0.5), BigDecimal.valueOf(close + 1),
                    BigDecimal.valueOf(close - 1), BigDecimal.valueOf(close), BigDecimal.valueOf(1_000 + i)));
        }
        return candles;
    }

    // ── The order of the hits ───────────────────────────────────

    /** The search sorted by what it asks for first: the lowest values of "at most 30" lead, the highest of "at least 5 %". */
    public static StockSearch ordered(StockSearch search) {
        for (Condition condition : search.conditions()) {
            if (!(condition instanceof Comparison one)) continue;
            // "Price above its average" says nothing about which share comes first.
            if (one.right() instanceof Operand.OfIndicator && one.relation() != Relation.CROSSED_ABOVE && one.relation() != Relation.CROSSED_BELOW) continue;
            if (one.left() instanceof Operand.OfIndicator indicator && indicator.spec().type().placement() == IndicatorPlacement.OVERLAY) continue;
            if (one.left().equals(Operand.of(Measure.PRICE))) continue;
            boolean descending = one.relation() == Relation.ABOVE || one.relation() == Relation.CROSSED_ABOVE || one.relation() == Relation.RISING;
            return new StockSearch(search.id(), search.name(), search.purpose(), search.conditions(), one.left(), descending);
        }
        boolean pattern = search.conditions().stream().anyMatch(PatternSeen.class::isInstance);
        return new StockSearch(search.id(), search.name(), search.purpose(), search.conditions(), pattern ? null : Operand.of(Measure.CHANGE), true);
    }
}
