package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.research.history.DailyBar;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * The lowest and the highest price of the last 52 weeks with their days.
 *
 * @param since first day the range covers; later than a year ago for a security that is not listed that long
 */
public record PriceRange(BigDecimal low, LocalDate lowOn, BigDecimal high, LocalDate highOn, LocalDate since) {

    /** From daily bars; empty without any bar in the last 52 weeks. */
    public static Optional<PriceRange> of(List<DailyBar> bars, LocalDate today) {
        LocalDate from = today.minusWeeks(52);
        PriceRange range = null;
        for (DailyBar bar : bars) {
            if (bar.session().isBefore(from) || bar.session().isAfter(today)) continue;
            if (range == null) range = new PriceRange(bar.low(), bar.session(), bar.high(), bar.session(), bar.session());
            else range = range.including(bar.low(), bar.high(), bar.session());
        }
        return Optional.ofNullable(range);
    }

    /** The range widened by a price of the running session, which the daily bars may not hold yet. */
    public PriceRange including(BigDecimal price, LocalDate day) {
        return price == null ? this : including(price, price, day);
    }

    private PriceRange including(BigDecimal lowest, BigDecimal highest, LocalDate day) {
        boolean lower = lowest.compareTo(low) < 0;
        boolean higher = highest.compareTo(high) > 0;
        return new PriceRange(lower ? lowest : low, lower ? day : lowOn, higher ? highest : high, higher ? day : highOn, since);
    }

    /** Where a price stands between the low (0) and the high (1). */
    public double position(BigDecimal price) {
        BigDecimal width = high.subtract(low);
        if (price == null || width.signum() <= 0) return 0.5;
        return Math.max(0, Math.min(1, price.subtract(low).doubleValue() / width.doubleValue()));
    }

    /** How far a price is below the high, in percent of the high; 0 at or above it. */
    public double belowHigh(BigDecimal price) {
        if (price == null || high.signum() <= 0) return 0;
        return Math.max(0, (1 - price.doubleValue() / high.doubleValue()) * 100);
    }

    /** How far a price is above the low, in percent of the low; 0 at or below it. */
    public double aboveLow(BigDecimal price) {
        if (price == null || low.signum() <= 0) return 0;
        return Math.max(0, (price.doubleValue() / low.doubleValue() - 1) * 100);
    }

    /** False when the security has not been listed for a whole year. */
    public boolean wholeYear(LocalDate today) {
        return ChronoUnit.DAYS.between(since, today) >= 350;
    }
}
