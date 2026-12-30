package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.chart.VenueHours;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

/** When a venue may have prices: during its session and a little before and after it, in New York for hours. */
final class PriceTimes {
    private static final Duration LATE = Duration.ofMinutes(20), LATE_NEW_YORK = Duration.ofHours(4);

    private PriceTimes() {
    }

    static boolean possible(VenueHours hours, Instant time) {
        if (!hours.known() || hours.aroundTheClock()) return true;
        LocalDate day = hours.dateOf(time);
        boolean trades = hours.before(day.plusDays(1)).equals(day);
        return trades && !time.isBefore(hours.firstPricesOf(day)) && time.isBefore(last(hours, day));
    }

    /** Whether the venue may have had a price between two moments. */
    static boolean between(VenueHours hours, Instant from, Instant to) {
        return possible(hours, from) || possible(hours, to) || !hours.dayAt(from).equals(hours.dayAt(to));
    }

    /** Whether no price of this trading day can come any more. */
    static boolean over(VenueHours hours, LocalDate day, Instant now) {
        return day.isBefore(hours.dateOf(now)) || hours.known() && !now.isBefore(last(hours, day));
    }

    private static Instant last(VenueHours hours, LocalDate day) {
        return hours.endOf(day).plus(hours.zone().equals(VenueHours.CURRENCY_ZONE) ? LATE_NEW_YORK : LATE);
    }
}
