package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.Candle;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Compute {@link ReferenceLevels} from daily candles. Pure Java apart from Ta4j for RSI, ATR
 * and ADX; the moving averages, the range figures and the zones are computed here so the
 * rules stay readable and testable.
 */
public final class ReferenceAnalysis {
    /** The averages the market quotes; 50 and 200 are the pair for the cross. */
    public static final List<Integer> AVERAGE_PERIODS = List.of(20, 38, 50, 100, 200);
    /** A swing point is the extreme of this many candles on each side. */
    static final int SWING_WINDOW = 5;
    /** Levels within this share of the current price join one zone; a zone is at most twice as wide. */
    static final double ZONE_TOLERANCE = 0.0075;
    static final int ZONES_PER_SIDE = 3;

    private final IndicatorEngine engine;
    private final ZoneId zone;

    public ReferenceAnalysis() {
        this(new Ta4jIndicatorEngine(), ZoneId.systemDefault());
    }

    public ReferenceAnalysis(IndicatorEngine engine, ZoneId zone) {
        this.engine = engine;
        this.zone = zone;
    }

    /** @param daily daily candles oldest first; empty input yields empty */
    public Optional<ReferenceLevels> compute(List<Candle> daily) {
        if (daily == null || daily.isEmpty()) return Optional.empty();
        List<Candle> candles = daily.stream().sorted(Comparator.comparing(Candle::time)).toList();
        int count = candles.size();
        double[] closes = new double[count];
        for (int i = 0; i < count; i++) closes[i] = candles.get(i).close().doubleValue();
        double current = closes[count - 1];
        LocalDate from = date(candles.get(0));
        LocalDate to = date(candles.get(count - 1));

        Map<Integer, Double> averages = new LinkedHashMap<>();
        for (int period : AVERAGE_PERIODS) {
            if (count >= period) averages.put(period, average(closes, count - 1, period));
        }
        ReferenceLevels.TrendCross cross = cross(candles, closes);

        Double high52 = null;
        Double low52 = null;
        LocalDate yearAgo = to.minusDays(365);
        for (Candle candle : candles) {
            if (date(candle).isBefore(yearAgo)) continue;
            double high = candle.high().doubleValue();
            double low = candle.low().doubleValue();
            high52 = high52 == null ? high : Math.max(high52, high);
            low52 = low52 == null ? low : Math.min(low52, low);
        }
        Double historicHigh = null;
        LocalDate historicHighDate = null;
        for (Candle candle : candles) {
            double high = candle.high().doubleValue();
            if (historicHigh == null || high > historicHigh) {
                historicHigh = high;
                historicHighDate = date(candle);
            }
        }
        Double ytd = yearToDate(candles, closes, to);
        Double rsi = latest(IndicatorType.RSI, "value", candles, 14);
        Double atr = latest(IndicatorType.ATR, "value", candles, 14);
        Double adx = latest(IndicatorType.ADX, "adx", candles, 14);
        Double relativeVolume = relativeVolume(candles);
        List<PriceZone> zones = zones(candles, current);
        return Optional.of(new ReferenceLevels(Instant.now(), count, from, to, current, averages, cross, high52, low52,
                historicHigh, historicHighDate, ytd, rsi, atr, adx, relativeVolume, zones));
    }

    private LocalDate date(Candle candle) {
        return candle.time().atZone(zone).toLocalDate();
    }

    static double average(double[] closes, int end, int period) {
        double sum = 0;
        for (int i = end - period + 1; i <= end; i++) sum += closes[i];
        return sum / period;
    }

    /** The last day on which the 50-day line crossed the 200-day line, scanning back from today. */
    private ReferenceLevels.TrendCross cross(List<Candle> candles, double[] closes) {
        int count = closes.length;
        if (count < 201) return null;
        int previousSign = 0;
        for (int i = count - 1; i >= 199; i--) {
            double difference = average(closes, i, 50) - average(closes, i, 200);
            int sign = difference > 0 ? 1 : difference < 0 ? -1 : 0;
            if (sign == 0) continue;
            if (previousSign == 0) {
                previousSign = sign;
                continue;
            }
            if (sign != previousSign) {
                // The crossing happened on the day after this one, where the sign is the current one.
                ReferenceLevels.TrendCross.Kind kind = previousSign > 0 ? ReferenceLevels.TrendCross.Kind.GOLDEN
                        : ReferenceLevels.TrendCross.Kind.DEATH;
                return new ReferenceLevels.TrendCross(kind, date(candles.get(Math.min(i + 1, count - 1))));
            }
        }
        return null;
    }

    /** Against the last close of the previous year when the history has it, else against this year's first close. */
    private Double yearToDate(List<Candle> candles, double[] closes, LocalDate to) {
        int year = to.getYear();
        double base = Double.NaN;
        for (int i = candles.size() - 1; i >= 0; i--) {
            if (date(candles.get(i)).getYear() < year) {
                base = closes[i];
                break;
            }
        }
        if (Double.isNaN(base)) {
            // Without the previous year, this year's first close only counts when the history really starts at the year's start.
            LocalDate first = date(candles.get(0));
            if (first.getYear() != year || first.getDayOfYear() > 7 || candles.size() < 2) return null;
            base = closes[0];
        }
        if (Double.isNaN(base) || base == 0) return null;
        return (closes[closes.length - 1] / base - 1) * 100;
    }

    private Double latest(IndicatorType type, String key, List<Candle> candles, int period) {
        if (candles.size() <= period + 1) return null;
        try {
            return engine.compute(IndicatorSpec.of(type).with("period", period), candles).latest(key).orElse(null);
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static Double relativeVolume(List<Candle> candles) {
        int count = candles.size();
        if (count < 21) return null;
        double sum = 0;
        for (int i = count - 21; i < count - 1; i++) sum += volume(candles.get(i));
        double last = volume(candles.get(count - 1));
        if (sum <= 0 || last <= 0) return null;
        return last / (sum / 20);
    }

    private static double volume(Candle candle) {
        return candle.volume() == null ? 0 : candle.volume().doubleValue();
    }

    /** The support and resistance zones alone, around the last close; empty without candles. */
    public List<PriceZone> zones(List<Candle> daily) {
        if (daily == null || daily.isEmpty()) return List.of();
        List<Candle> candles = daily.stream().filter(candle -> candle.close() != null && candle.high() != null && candle.low() != null)
                .sorted(Comparator.comparing(Candle::time)).toList();
        return candles.isEmpty() ? List.of() : zones(candles, candles.getLast().close().doubleValue());
    }

    /** Swing highs and lows clustered into bands; the nearest bands on each side of the price. */
    List<PriceZone> zones(List<Candle> candles, double current) {
        int count = candles.size();
        record Swing(double price, LocalDate date) { }
        List<Swing> swings = new ArrayList<>();
        for (int i = SWING_WINDOW; i < count - SWING_WINDOW; i++) {
            double high = candles.get(i).high().doubleValue();
            double low = candles.get(i).low().doubleValue();
            boolean isHigh = true;
            boolean isLow = true;
            for (int j = i - SWING_WINDOW; j <= i + SWING_WINDOW && (isHigh || isLow); j++) {
                if (j == i) continue;
                if (candles.get(j).high().doubleValue() >= high) isHigh = false;
                if (candles.get(j).low().doubleValue() <= low) isLow = false;
            }
            if (isHigh) swings.add(new Swing(high, date(candles.get(i))));
            if (isLow) swings.add(new Swing(low, date(candles.get(i))));
        }
        swings.sort(Comparator.comparingDouble(Swing::price));
        double tolerance = Math.max(current * ZONE_TOLERANCE, 1e-9);
        List<PriceZone> clusters = new ArrayList<>();
        int start = 0;
        while (start < swings.size()) {
            int end = start;
            double sum = swings.get(start).price();
            while (end + 1 < swings.size() && Math.abs(swings.get(end + 1).price() - sum / (end - start + 1)) <= tolerance) {
                end++;
                sum += swings.get(end).price();
            }
            int touches = end - start + 1;
            if (touches >= 2) {
                double low = swings.get(start).price();
                double high = swings.get(end).price();
                if (high - low < tolerance / 3) {
                    low -= tolerance / 6;
                    high += tolerance / 6;
                }
                LocalDate last = swings.subList(start, end + 1).stream().map(Swing::date).max(Comparator.naturalOrder()).orElse(null);
                PriceZone.Kind kind = high < current ? PriceZone.Kind.SUPPORT : low > current ? PriceZone.Kind.RESISTANCE : null;
                if (kind != null) clusters.add(new PriceZone(kind, low, high, touches, last));
            }
            start = end + 1;
        }
        List<PriceZone> result = new ArrayList<>();
        clusters.stream().filter(zone -> zone.kind() == PriceZone.Kind.SUPPORT)
                .sorted(Comparator.comparingDouble(PriceZone::high).reversed()).limit(ZONES_PER_SIDE).forEach(result::add);
        clusters.stream().filter(zone -> zone.kind() == PriceZone.Kind.RESISTANCE)
                .sorted(Comparator.comparingDouble(PriceZone::low)).limit(ZONES_PER_SIDE).forEach(result::add);
        return result;
    }
}
