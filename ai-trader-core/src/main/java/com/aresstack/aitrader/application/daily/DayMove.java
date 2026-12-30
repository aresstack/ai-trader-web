package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.SessionMove;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What daily prices and, while a day is not settled, the running price say about a security now: the last session with its
 * move, the week, and what is usual for it.
 *
 * @param previous the trading day whose close the move is measured against; null when unknown
 * @param before   that close; null when unknown
 * @param running  whether the session is still going on
 * @param weekFrom the last close of the week before; null when unknown
 * @param weekDay  its day
 * @param usual    how much it moves on an ordinary day, in percent; null for a series too short to say
 * @param low      the lowest price of a year; null when less than a year is known
 */
record DayMove(LocalDate session, LocalDate previous, boolean running, BigDecimal price, BigDecimal before, BigDecimal weekFrom, LocalDate weekDay,
               Double usual, BigDecimal low, Instant at) {
    /** Prices older than this many days say nothing about now. */
    private static final int STALE_DAYS = 5;
    private static final int YEAR = 252;
    private static final int NEARLY_A_YEAR = 200;
    /** The closing auction and delayed prices reach the daily prices a little after the bell. */
    private static final Duration SETTLING = Duration.ofMinutes(30);

    /**
     * @param quote the running price of the same listing; null when the daily prices are enough
     * @return empty when there is no price that still says something
     */
    static Optional<DayMove> of(DailySeries series, MarketDataSnapshot quote, TradingCalendar calendar, Instant now) {
        LocalDate today = calendar.dayOf(now);
        List<DailyBar> bars = until(series.bars(), opensLater(calendar, now) ? today.minusDays(1) : today);
        MarketDataSnapshot.Quote trade = quote == null ? null : quote.last().filter(last -> last.time() != null && last.price().signum() > 0 && !calendar.dayOf(last.time()).isAfter(today)).orElse(null);
        if (bars.isEmpty() && trade == null) return Optional.empty();
        LocalDate session = bars.isEmpty() ? calendar.dayOf(trade.time()) : bars.getLast().session();
        BigDecimal price = bars.isEmpty() ? trade.price() : bars.getLast().close();
        Instant end = calendar.sessionEnd(session);
        Instant at = series.checkedAt().isBefore(end) ? series.checkedAt() : end;
        if (trade != null && !calendar.dayOf(trade.time()).isBefore(session)) {
            session = calendar.dayOf(trade.time());
            price = trade.price();
            at = trade.time();
        }
        if (session.isBefore(today.minusDays(STALE_DAYS))) return Optional.empty();
        DailyBar base = before(bars, session);
        BigDecimal before = base == null ? null : base.close();
        LocalDate previous = base == null ? null : base.session();
        // Days are missing between the two: the running price brings its own close of the day before.
        if (trade != null && quote.previousClose().isPresent() && (base == null || calendar.tradingDaysBetween(previous, session) > 1)) {
            before = quote.previousClose().get();
            previous = session.minusDays(1);
            while (!calendar.tradingDay(previous)) previous = previous.minusDays(1);
        }
        LocalDate monday = session.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        DailyBar week = before(bars, monday);
        if (week != null && week.session().isBefore(monday.minusDays(10))) week = null;
        OptionalDouble usual = SessionMove.usual(bars);
        BigDecimal low = null;
        if (bars.size() >= NEARLY_A_YEAR) {
            low = price;
            for (DailyBar bar : bars.subList(Math.max(0, bars.size() - YEAR), bars.size())) low = low.min(bar.low());
        }
        return Optional.of(new DayMove(session, previous, calendar.inSession(now) && session.equals(today), price, before, week == null ? null : week.close(),
                week == null ? null : week.session(), usual.isPresent() ? usual.getAsDouble() : null, low, at.isAfter(now) ? now : at));
    }

    /**
     * A report tells what was known at its moment, also when it is written later. A bar of a day whose market has not opened
     * yet comes from the thin trade before; until then the day before is the one to tell of.
     */
    private static List<DailyBar> until(List<DailyBar> bars, LocalDate last) {
        int end = bars.size();
        while (end > 0 && bars.get(end - 1).session().isAfter(last)) end--;
        return bars.subList(0, end);
    }

    private static DailyBar before(List<DailyBar> bars, LocalDate day) {
        for (int i = bars.size() - 1; i >= 0; i--) if (bars.get(i).session().isBefore(day)) return bars.get(i);
        return null;
    }

    /** The move of the session in percent; null when the close before is not known. */
    Double percent() {
        return percent(before, price);
    }

    /** The move since the last close of the week before; null when that is not known. */
    Double week() {
        return percent(weekFrom, price);
    }

    static Double percent(BigDecimal from, BigDecimal to) {
        OptionalDouble percent = SessionMove.percent(from, to);
        return percent.isPresent() ? percent.getAsDouble() : null;
    }

    /** Whether the daily prices read are the last word about the present day, so nobody has to ask for the running price. */
    static boolean settled(DailySeries series, TradingCalendar calendar, Instant now) {
        LocalDate today = calendar.dayOf(now);
        return !calendar.tradingDay(today) || now.isBefore(opening(calendar, today)) || !series.checkedAt().isBefore(calendar.sessionEnd(today).plus(SETTLING));
    }

    /** Whether the market still has to open today. */
    static boolean opensLater(TradingCalendar calendar, Instant now) {
        LocalDate today = calendar.dayOf(now);
        return calendar.tradingDay(today) && now.isBefore(opening(calendar, today));
    }

    private static Instant opening(TradingCalendar calendar, LocalDate day) {
        return day.atTime(calendar.sessionOpen(day)).atZone(calendar.zone()).toInstant();
    }

    /** The trading days of a security's home market; for an index those of its country. */
    static TradingCalendar calendar(HomeMarket home, String isin) {
        return HomeMarket.US.equals(home) || HomeMarket.GERMANY.equals(home) ? SessionTimes.calendar(home) : calendar(isin.length() < 2 ? "" : isin.substring(0, 2));
    }

    /** The trading days of a country's largest exchange; Frankfurt's where no other is known. */
    static TradingCalendar calendar(String country) {
        return MarketCentres.major().stream().filter(centre -> centre.countryCode().equalsIgnoreCase(country)).findFirst().map(MarketCentre::calendar)
                .orElseGet(() -> SessionTimes.calendar(HomeMarket.GERMANY));
    }
}
