package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * When a trading day of a home market is over and its daily bars no longer change. New York and
 * Xetra come with their holidays, so nobody asks for bars of a day without trading; elsewhere
 * only weekends are known.
 */
public final class SessionTimes {
    /** Delayed prices and the closing auction reach the daily bars a little after the bell. */
    static final Duration SETTLING = Duration.ofMinutes(30);

    private static final TradingCalendar NEW_YORK = MarketCentres.major().stream()
            .filter(centre -> centre.id().equals("newyork")).findFirst().orElseThrow().calendar();
    private static final TradingCalendar XETRA = VenueCalendars.of("ETR");

    private SessionTimes() {
    }

    public static TradingCalendar calendar(HomeMarket market) {
        if (HomeMarket.US.zone().equals(market.zone())) return NEW_YORK;
        if (HomeMarket.GERMANY.exchangeIds().equals(market.exchangeIds())) return XETRA;
        return TradingCalendar.weekdays(market.zone(), LocalTime.of(8, 0), LocalTime.of(22, 0), null);
    }

    /** Whether the home market trades at the moment, so its daily bars of today still move. */
    public static boolean open(HomeMarket market, Instant now) {
        return calendar(market).inSession(now);
    }

    /** The newest trading day whose bars are final. */
    public static LocalDate lastFinalDay(HomeMarket market, Instant now) {
        TradingCalendar calendar = calendar(market);
        LocalDate day = calendar.dayOf(now);
        while (!calendar.tradingDay(day) || finalAt(calendar, day).isAfter(now)) day = day.minusDays(1);
        return day;
    }

    /** Since when the bars of {@link #lastFinalDay} are final: whatever was read before may miss that day. */
    public static Instant finalSince(HomeMarket market, Instant now) {
        return finalAt(calendar(market), lastFinalDay(market, now));
    }

    private static Instant finalAt(TradingCalendar calendar, LocalDate day) {
        return calendar.sessionEnd(day).plus(SETTLING);
    }
}
