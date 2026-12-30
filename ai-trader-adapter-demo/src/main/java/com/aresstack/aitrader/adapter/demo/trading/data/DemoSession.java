package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.trading.data.BarSeries;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One trading day of a {@link DemoMarket.Course} from bell to bell: the price wanders from the open over the day's low
 * and high to its close, and never leaves the day's range, so the candles of a minute, an hour and a day tell one story.
 */
final class DemoSession {
    /** Intraday candles reach back so many calendar days, as for every other demo instrument. */
    private static final int INTRADAY_DAYS = 14;

    private final DemoMarket.Course.Day day;
    private final Instant opens, closes;
    /** Before this moment no newer session can have begun. */
    private final Instant next;
    /** When, as a part of the session, the first and the second of the two extremes are reached. */
    private final double first, second;
    private final boolean lowFirst;
    private final long seed;
    private final DemoRhythm rhythm;

    private DemoSession(DemoMarket.Course course, DemoMarket.Course.Day day) {
        this.day = day;
        opens = day.day().atTime(course.open()).atZone(course.zone()).toInstant();
        closes = day.day().atTime(course.close()).atZone(course.zone()).toInstant();
        next = day.day().plusDays(1).atTime(course.open()).atZone(course.zone()).toInstant();
        seed = Double.doubleToLongBits(day.close()) * 31 + day.day().toEpochDay();
        first = 0.06 + 0.36 * unit(1);
        second = 0.55 + 0.38 * unit(2);
        // A rising day usually dips first, a falling one starts with an attempt upwards.
        lowFirst = unit(3) < (day.close() >= day.open() ? 0.75 : 0.25);
        rhythm = new DemoRhythm(seed);
    }

    /** The newest session that has begun; the one before while the bell of today has not rung. Null without any. */
    static DemoSession last(DemoMarket.Course course, DemoMarket.DayShape shape, Instant now) {
        LocalDate today = now.atZone(course.zone()).toLocalDate();
        List<DemoMarket.Course.Day> days = begun(course, today.minusDays(12), today, now);
        return days.isEmpty() ? null : new DemoSession(course, shaped(days.getLast(), shape, days.getLast().day()));
    }

    /** When a day trades and how its pieces are spread; null on a day without trading. */
    static DemoTape.Busy busy(DemoMarket.Course course, DemoMarket.DayShape shape, LocalDate day, Instant now) {
        List<DemoMarket.Course.Day> days = course.days(day, day);
        if (days.isEmpty() || !days.getLast().day().equals(day)) return null;
        List<DemoMarket.Course.Day> since = shape == null ? days : begun(course, day, now.atZone(course.zone()).toLocalDate(), now);
        DemoSession session = new DemoSession(course, shaped(days.getLast(), shape, since.isEmpty() ? day : since.getLast().day()));
        return new DemoTape.Busy(session.opens, session.closes, session.day.volume(), session.rhythm);
    }

    static List<Candle> candles(DemoMarket.Course course, DemoMarket.DayShape shape, HistoryRequest request, Instant now) {
        LocalDate today = now.atZone(course.zone()).toLocalDate();
        boolean daily = request.period() == AggregationPeriod.ONE_DAY;
        LocalDate first = daily || request.startDate().isAfter(today.minusDays(INTRADAY_DAYS)) ? request.startDate() : today.minusDays(INTRADAY_DAYS);
        List<DemoMarket.Course.Day> days = begun(course, first, today, now);
        List<Candle> candles = new ArrayList<>(daily ? days.size() : days.size() * 100);
        for (DemoMarket.Course.Day day : days) {
            DemoSession session = new DemoSession(course, shaped(day, shape, days.getLast().day()));
            if (daily) candles.add(session.whole(now));
            else session.parts(BarSeries.nominal(request.period()), now, candles);
        }
        return candles;
    }

    private static List<DemoMarket.Course.Day> begun(DemoMarket.Course course, LocalDate from, LocalDate today, Instant now) {
        List<DemoMarket.Course.Day> days = course.days(from, today);
        boolean waiting = !days.isEmpty() && days.getLast().day().atTime(course.open()).atZone(course.zone()).toInstant().isAfter(now);
        return waiting ? days.subList(0, days.size() - 1) : days;
    }

    private static DemoMarket.Course.Day shaped(DemoMarket.Course.Day day, DemoMarket.DayShape shape, LocalDate last) {
        if (shape == null) return day;
        double factor = shape.factor(day.day(), last);
        return new DemoMarket.Course.Day(day.day(), day.open() * factor, day.high() * factor, day.low() * factor, day.close() * factor,
                shape.volume(day.day(), last));
    }

    Instant closes() {
        return closes;
    }

    LocalDate day() {
        return day.day();
    }

    /** Whether this is surely the newest session at an instant: from its bell to the hour of the next one. */
    boolean current(Instant at) {
        return !at.isBefore(opens) && at.isBefore(next);
    }

    /** The price at an instant: the open before the session, the close after it. */
    double price(Instant at) {
        return at(part(at));
    }

    private double part(Instant at) {
        if (!at.isAfter(opens)) return 0;
        if (!at.isBefore(closes)) return 1;
        return (double) Duration.between(opens, at).toMillis() / Duration.between(opens, closes).toMillis();
    }

    private double at(double part) {
        if (part <= 0) return day.open();
        if (part >= 1) return day.close();
        double early = lowFirst ? day.low() : day.high(), late = lowFirst ? day.high() : day.low();
        double from, to, along;
        if (part < first) {
            from = day.open();
            to = early;
            along = part / first;
        } else if (part < second) {
            from = early;
            to = late;
            along = (part - first) / (second - first);
        } else {
            from = late;
            to = day.close();
            along = (part - second) / (1 - second);
        }
        double wave = 0;
        for (int i = 1; i <= 3; i++) wave += (unit(10 + i) - 0.5) * Math.sin(2 * Math.PI * (part * (3 + 5 * i) + unit(20 + i))) / i;
        double price = from + (to - from) * along + wave * Math.sin(Math.PI * along) * (day.high() - day.low()) * 0.45;
        return Math.max(day.low(), Math.min(day.high(), price));
    }

    /** The daily candle; of a running session only what has happened so far. */
    private Candle whole(Instant now) {
        double part = part(now);
        if (part >= 1) return candle(opens, day.open(), day.high(), day.low(), day.close(), day.volume());
        double high = day.open(), low = day.open(), last = at(part);
        for (double step = 0; step < part; step += 0.02) {
            high = Math.max(high, at(step));
            low = Math.min(low, at(step));
        }
        for (double extreme : new double[] {first, second}) {
            if (extreme > part) continue;
            high = Math.max(high, at(extreme));
            low = Math.min(low, at(extreme));
        }
        return candle(opens, day.open(), Math.max(high, last), Math.min(low, last), last, Math.round(day.volume() * rhythm.traded(part)));
    }

    private void parts(Duration step, Instant now, List<Candle> candles) {
        for (Instant start = opens; start.isBefore(closes) && !start.isAfter(now); start = start.plus(step)) {
            Instant end = start.plus(step).isAfter(now) ? now : start.plus(step);
            double from = part(start), to = part(end);
            double open = at(from), close = at(to);
            double high = Math.max(open, close), low = Math.min(open, close);
            for (double inside : new double[] {from + (to - from) / 3, from + (to - from) * 2 / 3, first, second}) {
                if (inside < from || inside > to) continue;
                high = Math.max(high, at(inside));
                low = Math.min(low, at(inside));
            }
            candles.add(candle(start, open, high, low, close, Math.round(day.volume() * (rhythm.traded(to) - rhythm.traded(from)))));
        }
    }

    private static Candle candle(Instant start, double open, double high, double low, double close, long volume) {
        return new Candle(start, price(open), price(high), price(low), price(close), volume);
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
    }

    private double unit(int salt) {
        return DemoRhythm.unit(seed, salt);
    }
}
