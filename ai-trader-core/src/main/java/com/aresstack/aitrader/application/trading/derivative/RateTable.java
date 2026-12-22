package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Published reference rates per currency, day and term. Answer with the curve of the latest day on
 * or before the asked day, so a replay never sees a later publication. Interpolate linearly between
 * terms and keep the nearest term beyond both ends.
 */
public class RateTable implements InterestRateSource {
    /** A curve older than this many days is reported as stale. */
    public static final int FRESH_DAYS = 10;

    /** How a provider quotes its rates; decides the conversion to continuous compounding. */
    public enum Convention {
        /** Already continuously compounded. */
        CONTINUOUS,
        /** Bond-equivalent yield with two coupon periods a year. */
        SEMI_ANNUAL
    }

    /**
     * @param source     name shown with every rate
     * @param convention how the percentages are quoted
     * @param curves     per day the rates in percent by term in calendar days
     */
    public record Series(String source, Convention convention, NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> curves) {
        public Series {
            NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> copy = new TreeMap<>();
            if (curves != null) curves.forEach((day, curve) -> { if (curve != null && !curve.isEmpty()) copy.put(day, new TreeMap<>(curve)); });
            curves = copy;
        }
    }

    private final Map<String, Series> byCurrency;

    public RateTable(Map<String, Series> byCurrency) {
        Map<String, Series> copy = new TreeMap<>();
        if (byCurrency != null) byCurrency.forEach((currency, series) -> copy.put(currency.toUpperCase(Locale.ROOT), series));
        this.byCurrency = copy;
    }

    public boolean isEmpty() {
        return byCurrency.values().stream().allMatch(series -> series.curves().isEmpty());
    }

    /** The latest day any currency has a curve for; {@code null} when the table is empty. */
    public LocalDate latestDay() {
        return byCurrency.values().stream().filter(series -> !series.curves().isEmpty()).map(series -> series.curves().lastKey())
                .max(LocalDate::compareTo).orElse(null);
    }

    @Override public Sourced<BigDecimal> rate(String currency, LocalDate on, long tenorDays) {
        Series series = currency == null ? null : byCurrency.get(currency.toUpperCase(Locale.ROOT));
        if (series == null || series.curves().isEmpty()) {
            return Sourced.unavailable("", "Kein Referenzzins für " + (currency == null || currency.isBlank() ? "die Währung" : currency) + ".");
        }
        Map.Entry<LocalDate, NavigableMap<Integer, BigDecimal>> curve = series.curves().floorEntry(on);
        if (curve == null) return Sourced.unavailable(series.source(), "Kein Referenzzins bis zum " + on + ".");
        double percent = interpolate(curve.getValue(), tenorDays);
        double fraction = percent / 100;
        if (series.convention() == Convention.SEMI_ANNUAL) fraction = 2 * Math.log1p(fraction / 2);
        long age = ChronoUnit.DAYS.between(curve.getKey(), on);
        DataQuality quality = age > FRESH_DAYS ? DataQuality.STALE : DataQuality.DELAYED;
        return new Sourced<>(BigDecimal.valueOf(fraction).setScale(6, RoundingMode.HALF_UP), curve.getKey().atStartOfDay().toInstant(ZoneOffset.UTC),
                series.source(), quality, Duration.ofDays(Math.max(age, 0)), "Stand " + curve.getKey());
    }

    private static double interpolate(NavigableMap<Integer, BigDecimal> curve, long tenorDays) {
        int tenor = (int) Math.max(0, Math.min(tenorDays, Integer.MAX_VALUE));
        Map.Entry<Integer, BigDecimal> below = curve.floorEntry(tenor);
        Map.Entry<Integer, BigDecimal> above = curve.ceilingEntry(tenor);
        if (below == null) return above.getValue().doubleValue();
        if (above == null || above.getKey().equals(below.getKey())) return below.getValue().doubleValue();
        double share = (tenor - below.getKey()) / (double) (above.getKey() - below.getKey());
        return below.getValue().doubleValue() + share * (above.getValue().doubleValue() - below.getValue().doubleValue());
    }
}
