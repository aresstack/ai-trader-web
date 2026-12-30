package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The daily prices of an invented fund: it does what its index does, less what it charges, and a fund that pays out its earnings
 * loses them from its price four times a year. Two funds on one index therefore run side by side and drift apart by their charges,
 * as real ones do. The price of a day depends on the fund and the date alone, never on "today".
 */
final class DemoFundPrices implements DemoMarket.Course {
    /** An index by day, dividends included, on any scale. */
    interface Level {
        double at(LocalDate day);

        /** This much of one index and the rest of another, as they stood on the reference day. */
        default Level with(double part, Level other) {
            Level first = this;
            return kept(day -> part * first.at(day) / first.at(REFERENCE) + (1 - part) * other.at(day) / other.at(REFERENCE));
        }

        /** Works out a day once, however many funds follow the index. */
        static Level kept(Level level) {
            Map<LocalDate, Double> days = new ConcurrentHashMap<>();
            return day -> {
                Double known = days.get(day);
                if (known == null) days.put(day, known = level.at(day));
                return known;
            };
        }
    }

    /** On this day every fund stands at the price it was given. */
    static final LocalDate REFERENCE = LocalDate.of(2026, 12, 30);
    private static final TradingCalendar XETRA = VenueCalendars.of("ETR");

    private final DemoEtfs.Fund fund;
    private final double open;

    DemoFundPrices(DemoEtfs.Fund fund) {
        this.fund = fund;
        this.open = Double.parseDouble(fund.open());
    }

    /** Companies of the American market, each with its size. */
    static Level companies(List<DemoUsCompanies.Share> shares) {
        return Level.kept(day -> DemoUsPrices.worth(shares, day));
    }

    /** One of the markets of the start page, e.g. gold. */
    static Level market(String key) {
        return Level.kept(day -> DemoTodayMarkets.close(key, day));
    }

    /** A market of its own: a slow rise with waves of weeks and months. */
    static Level own(long seed, double growth, double unrest) {
        return day -> {
            double years = ChronoUnit.DAYS.between(REFERENCE, day) / 365.25, days = day.toEpochDay();
            return StrictMath.exp(growth * years + 6 * unrest * StrictMath.sin(days / 61 + seed) + 3 * unrest * StrictMath.sin(days / 11 + 2 * seed) + unrest * gauss(seed, day, 0));
        };
    }

    /** Interest from day to day. */
    static Level interest(double percentAYear) {
        return day -> StrictMath.exp(percentAYear / 100 * ChronoUnit.DAYS.between(REFERENCE, day) / 365.25);
    }

    private double price(LocalDate day) {
        double years = ChronoUnit.DAYS.between(REFERENCE, day) / 365.25;
        double kept = StrictMath.exp(-(Double.parseDouble(fund.ongoingCharges()) - fund.edge()) / 100 * years);
        double paid = StrictMath.pow(1 - fund.payout() / 400, payouts(day) - payouts(REFERENCE));
        return open * fund.level().at(day) / fund.level().at(REFERENCE) * kept * paid * (1 + 0.0002 * gauss(fund.instrument().id().hashCode(), day, 1));
    }

    /** How often a fund has paid out up to a day; it does in the middle of March, June, September and December. */
    private static int payouts(LocalDate day) {
        int quarter = (day.getMonthValue() - 1) / 3;
        boolean over = day.getMonthValue() % 3 == 0 && day.getDayOfMonth() >= 15;
        return day.getYear() * 4 + quarter + (over ? 1 : 0);
    }

    @Override public List<Day> days(LocalDate from, LocalDate to) {
        List<Day> days = new ArrayList<>();
        LocalDate first = from.isBefore(DemoUsPrices.START) ? DemoUsPrices.START : from;
        if (fund.since() != null && first.isBefore(fund.since())) first = fund.since();
        double last = 0;
        for (LocalDate day = first; !day.isAfter(to); day = day.plusDays(1)) {
            if (!XETRA.tradingDay(day)) continue;
            if (last == 0) last = price(before(day));
            double close = price(day), unrest = Math.max(0.0001, 0.35 * Math.abs(close / last - 1));
            int id = fund.instrument().id().hashCode();
            double begin = last + 0.45 * (close - last) + last * unrest * 0.4 * gauss(id, day, 2);
            double high = Math.max(begin, close) * (1 + unrest * Math.abs(gauss(id, day, 3)));
            double low = Math.min(begin, close) * (1 - unrest * Math.abs(gauss(id, day, 4)));
            // A large fund changes hands for some tenths of a thousandth of its size every day.
            long volume = Math.round(Double.parseDouble(fund.volumeMillions()) * 400 / close * StrictMath.exp(0.4 * gauss(id, day, 5))) + 50;
            days.add(new Day(day, begin, high, low, close, volume));
            last = close;
        }
        return days;
    }

    private static LocalDate before(LocalDate day) {
        LocalDate before = day.minusDays(1);
        while (!XETRA.tradingDay(before)) before = before.minusDays(1);
        return before;
    }

    @Override public ZoneId zone() {
        return VenueCalendars.BERLIN;
    }

    @Override public LocalTime open() {
        return LocalTime.of(9, 0);
    }

    @Override public LocalTime close() {
        return LocalTime.of(17, 30);
    }

    private static double gauss(long seed, LocalDate day, int salt) {
        return new SplittableRandom(seed * 1_000_003L + day.toEpochDay() * 31 + salt).nextGaussian();
    }
}
