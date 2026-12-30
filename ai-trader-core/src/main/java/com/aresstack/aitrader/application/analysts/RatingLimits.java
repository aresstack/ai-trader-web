package com.aresstack.aitrader.application.analysts;

import java.time.LocalDate;

/**
 * From when on a rating says little: because it is old, or because hardly any forecast of its house has been counted
 * so far. Which age is too old depends on the share, so the user sets both; 0 switches a limit off.
 *
 * @param months    a rating older than this many months counts as old
 * @param forecasts the hit rate of a house with fewer forecasts than this may be mere luck
 */
public record RatingLimits(int months, int forecasts) {
    public static final int MOST_MONTHS = 60, MOST_FORECASTS = 500;
    public static final RatingLimits USUAL = new RatingLimits(6, 10);

    public RatingLimits {
        months = Math.clamp(months, 0, MOST_MONTHS);
        forecasts = Math.clamp(forecasts, 0, MOST_FORECASTS);
    }

    public boolean old(LocalDate date, LocalDate today) {
        return months > 0 && date != null && date.isBefore(today.minusMonths(months));
    }

    /** @param counted forecasts of the house the provider has counted; null when it does not say */
    public boolean few(Integer counted) {
        return forecasts > 0 && counted != null && counted < forecasts;
    }
}
