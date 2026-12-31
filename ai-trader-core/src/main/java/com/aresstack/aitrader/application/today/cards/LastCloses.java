package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.TodayText;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** The last daily prices kept on this computer. The cards show them as long as the broker cannot be asked. */
public final class LastCloses {
    /** This week and the one before, with room for holidays. */
    private static final int BARS = 15;

    /**
     * The last trading day of a security as it is kept.
     *
     * @param at     when its price was made: at the close, or earlier when nobody asked for it after that
     * @param closed whether it is the closing price of that day
     * @param before the close of the trading day before; null when it is not known
     * @param week   the last close of the week before; null when it is not known
     */
    record Close(String isin, Listing listing, LocalDate day, Instant at, boolean closed, BigDecimal price, BigDecimal before, BigDecimal week) {
        /** Against the close before, or against that of the week before, in percent; null when that is not known. */
        Double change(boolean weekly) {
            BigDecimal from = weekly ? week : before;
            return from == null || from.signum() <= 0 ? null : (price.doubleValue() / from.doubleValue() - 1) * 100;
        }

        /** Which day the price is from, shortly: "gestern", "am Freitag", "Fr 15:02" for one from the middle of a day; empty for today's close. */
        String when(LocalDate today) {
            if (closed) return day.equals(today) ? "" : TodayText.ago(day, today);
            LocalDate made = at.atZone(TodayMoment.ZONE).toLocalDate();
            return (made.equals(today) ? "" : TodayText.shortWeekday(made) + " ") + TodayText.time(at);
        }
    }

    private final Supplier<Optional<DailyHistory>> history;

    /** @param history the daily prices the whole program shares; empty while there are none */
    public LastCloses(Supplier<Optional<DailyHistory>> history) {
        this.history = Objects.requireNonNull(history, "history");
    }

    /** Nothing is kept. */
    public static LastCloses none() {
        return new LastCloses(Optional::empty);
    }

    /** Of an index, by its ISIN. Reads from the disk. */
    Optional<Close> index(String isin, TradingCalendar calendar, Instant now) {
        return of(isin, Subject.INDEXES, calendar == null ? home(isin) : calendar, now);
    }

    /** Of a share, by its ISIN, at the exchange that is its home. Reads from the disk. */
    Optional<Close> share(String isin, Instant now) {
        if (isin == null || isin.isBlank()) return Optional.empty();
        boolean american = isin.startsWith("US");
        return share(isin, american, now).or(() -> share(isin, !american, now));
    }

    private Optional<Close> share(String isin, boolean american, Instant now) {
        return of(isin, american ? HomeMarket.US : HomeMarket.GERMANY, american ? TodayMoment.newYork() : TodayMoment.xetra(), now);
    }

    private Optional<Close> of(String isin, HomeMarket market, TradingCalendar calendar, Instant now) {
        DailySeries series = history.get().flatMap(kept -> kept.stored(isin, market, BARS)).orElse(null);
        if (series == null) return Optional.empty();
        LocalDate today = calendar.dayOf(now);
        // Before the opening there is only the thin trade of the early hours: the day before is the one to tell of.
        boolean opensLater = calendar.tradingDay(today) && now.isBefore(today.atTime(calendar.sessionOpen(today)).atZone(calendar.zone()).toInstant());
        List<DailyBar> bars = series.bars().stream().filter(bar -> bar.close().signum() > 0)
                .filter(bar -> opensLater ? bar.session().isBefore(today) : !bar.session().isAfter(today)).toList();
        if (bars.isEmpty()) return Optional.empty();
        DailyBar last = bars.getLast();
        DailyBar before = bars.size() < 2 ? null : bars.get(bars.size() - 2);
        // Days are missing between the two: what they brought is no move of one day.
        if (before != null && calendar.tradingDaysBetween(before.session(), last.session()) > 1) before = null;
        LocalDate monday = last.session().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        DailyBar week = bars.stream().filter(bar -> bar.session().isBefore(monday) && !bar.session().isBefore(monday.minusDays(7))).reduce((a, b) -> b).orElse(null);
        Instant end = calendar.sessionEnd(last.session());
        boolean closed = !series.checkedAt().isBefore(end);
        return Optional.of(new Close(series.isin(), series.listing(), last.session(), closed ? end : series.checkedAt(), closed, last.close(),
                before == null ? null : before.close(), week == null ? null : week.close()));
    }

    /** The trading days of an index' country; Frankfurt's where no exchange of it is known. */
    private static TradingCalendar home(String isin) {
        String country = isin.length() < 2 ? "" : isin.substring(0, 2);
        return MarketCentres.major().stream().filter(centre -> centre.countryCode().equalsIgnoreCase(country)).findFirst().map(MarketCentre::calendar)
                .orElseGet(TodayMoment::xetra);
    }
}
