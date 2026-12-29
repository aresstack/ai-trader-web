package demo.ui.fx.header;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The course of an exchange rate over its last 24 hours of trading and its change against the last close.
 * The day of the currency market ends at 17:00 in New York, which is 23:00 in Germany; on a weekend the
 * last trading day counts. Everything here is computed from what the broker delivered: without candles
 * there is no course, without a close no change.
 */
final class PairHistory {
    /** Where the currency market's day ends. */
    static final ZoneId MARKET_DAY = ZoneId.of("America/New_York");
    static final LocalTime DAY_END = LocalTime.of(17, 0);
    static final Duration SPAN = Duration.ofHours(24);

    /** One price at one moment. */
    record Point(Instant time, double price) {
    }

    /**
     * @param points  the last 24 hours up to the newest price, oldest first; empty without history
     * @param average the mean of the shown prices
     * @param close   the close the change is measured against; empty when none is known
     * @param closeAt when that close was, or null when the broker states it without a time
     * @param change  the change of the newest price against the close in percent
     */
    record Course(List<Point> points, double average, double high, double low, OptionalDouble close, Instant closeAt,
                  OptionalDouble change) {
        boolean drawable() {
            return points.size() >= 2;
        }

        /** 1 up, -1 down, 0 for a change that rounds to 0,00 %, 2 when unknown. */
        int direction() {
            if (change.isEmpty()) return 2;
            double rounded = Math.round(change.getAsDouble() * 100) / 100.0;
            return rounded > 0 ? 1 : rounded < 0 ? -1 : 0;
        }
    }

    private PairHistory() {
    }

    /** A price that stands this long after the last candle is no running one: the market was closed in between. */
    static final Duration STANDING = Duration.ofHours(2);

    /**
     * @param candles       what the broker's history holds, any order; a candle's time is the start of its interval
     * @param step          the length of one candle, so its closing price is placed at the end of its interval
     * @param live          the newest price of the quote, when there is one
     * @param liveAt        when that price was made; null when the broker does not say
     * @param previousClose the close the broker itself states for the day before, when it states one
     */
    static Course of(List<Candle> candles, Duration step, Optional<BigDecimal> live, Instant liveAt, Optional<BigDecimal> previousClose,
                     Instant now) {
        List<Point> all = new ArrayList<>();
        for (Candle candle : candles) {
            if (candle.time() == null || candle.close() == null || candle.close().signum() <= 0 || candle.time().isAfter(now)) continue;
            // The close belongs to the end of the interval; the candle still running ends now.
            Instant end = candle.time().plus(step);
            all.add(new Point(end.isAfter(now) ? now : end, candle.close().doubleValue()));
        }
        all.sort(Comparator.comparing(Point::time));
        if (live.isPresent() && live.get().signum() > 0) {
            Instant last = all.isEmpty() ? null : all.get(all.size() - 1).time();
            Instant at = liveAt == null || liveAt.isAfter(now) ? now : liveAt;
            // Without a time of its own, a price long after the last candle is the one the market closed with,
            // e.g. Friday's on a Sunday: it stands at the end of the course and does not push the course out of sight.
            if (liveAt == null && last != null && Duration.between(last, at).compareTo(STANDING) > 0) at = last;
            if (last == null || at.isAfter(last)) all.add(new Point(at, live.get().doubleValue()));
            else if (at.equals(last)) all.set(all.size() - 1, new Point(at, live.get().doubleValue()));
        }
        if (all.isEmpty()) return new Course(List.of(), 0, 0, 0, OptionalDouble.empty(), null, OptionalDouble.empty());

        Point newest = all.get(all.size() - 1);
        Instant from = newest.time().minus(SPAN);
        List<Point> shown = all.stream().filter(point -> !point.time().isBefore(from)).toList();
        double sum = 0, high = Double.NEGATIVE_INFINITY, low = Double.POSITIVE_INFINITY;
        for (Point point : shown) {
            sum += point.price();
            high = Math.max(high, point.price());
            low = Math.min(low, point.price());
        }

        // The broker's own close comes first; otherwise the last price before the market's day ended.
        OptionalDouble close = OptionalDouble.empty();
        Instant closeAt = null;
        if (previousClose.isPresent() && previousClose.get().signum() > 0) {
            close = OptionalDouble.of(previousClose.get().doubleValue());
        } else {
            Instant end = lastDayEnd(newest.time());
            Point last = null;
            for (Point point : all) if (!point.time().isAfter(end)) last = point;
            // A price much older than the day's end is no close of that day.
            if (last != null && Duration.between(last.time(), end).compareTo(Duration.ofHours(6)) <= 0) {
                close = OptionalDouble.of(last.price());
                closeAt = end;
            }
        }
        OptionalDouble change = close.isPresent() && close.getAsDouble() > 0
                ? OptionalDouble.of((newest.price() - close.getAsDouble()) / close.getAsDouble() * 100) : OptionalDouble.empty();
        return new Course(shown, sum / shown.size(), high, low, close, closeAt, change);
    }

    /** The last end of a market day before {@code at}: 17:00 New York, Monday to Friday. */
    static Instant lastDayEnd(Instant at) {
        ZonedDateTime end = at.atZone(MARKET_DAY).with(DAY_END);
        if (!end.toInstant().isBefore(at)) end = end.minusDays(1);
        while (end.getDayOfWeek() == DayOfWeek.SATURDAY || end.getDayOfWeek() == DayOfWeek.SUNDAY) end = end.minusDays(1);
        return end.toInstant();
    }
}
