package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.chart.HistoryReach;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The closes of one listing over some days, and what they say about a report of these days. */
final class PriceCourse {
    /** The broker dates its daily candles here, whatever the venue. */
    private static final ZoneId DAYS = HomeMarket.GERMANY.zone();
    /** The shortest candles that reach back far enough tell the most about the first hour. */
    static final List<AggregationPeriod> PERIODS = List.of(AggregationPeriod.FIVE_MINUTES, AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.ONE_HOUR,
            AggregationPeriod.ONE_DAY);
    /** How far back daily prices are asked for: as long as reports are kept, and some days more. */
    private static final int DAILY = 100;
    private static final Duration HOUR = Duration.ofHours(1);
    /** When a day ends sooner than this after a report, nobody could answer it any more; the hour begins with the next day. */
    private static final Duration TOO_SHORT = Duration.ofMinutes(15);
    /** Daily prices belong to old reports; a day more or less of them is read again less often. */
    private static final int SLOWER = 4;
    /** So many prices before a report show what it met. */
    private static final int LEAST_BEFORE = 24;

    private final Listing listing;
    private final VenueHours hours;
    private final AggregationPeriod period;
    private final Instant readAt;
    /** When each price was made, when its candle began, and the trading day it belongs to. */
    private final long[] ends, starts, days;
    private final double[] prices;

    PriceCourse(HistoricalDataSnapshot read, VenueHours hours, Instant readAt) {
        this.listing = read.listing();
        this.hours = hours;
        this.period = read.period();
        this.readAt = readAt;
        List<Candle> candles = read.candles().stream().filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0
                && !candle.time().isAfter(readAt)).toList();
        starts = new long[candles.size()];
        ends = new long[candles.size()];
        days = new long[candles.size()];
        prices = new double[candles.size()];
        for (int k = 0; k < candles.size(); k++) {
            Candle candle = candles.get(k);
            LocalDate day = daily() ? candle.time().atZone(DAYS).toLocalDate() : hours.dateOf(candle.time());
            Instant end = daily() ? hours.endOf(day) : candle.time().plus(period.length());
            starts[k] = candle.time().toEpochMilli();
            ends[k] = Math.min(end.toEpochMilli(), readAt.toEpochMilli());
            days[k] = day.toEpochDay();
            prices[k] = candle.close().doubleValue();
        }
    }

    Listing listing() {
        return listing;
    }

    Instant readAt() {
        return readAt;
    }

    boolean empty() {
        return prices.length == 0;
    }

    /** Whether there may be newer prices than these, and they are older than what is asked for. */
    boolean outdated(Instant now, Duration every) {
        return Duration.between(readAt, now).compareTo(daily() ? every.multipliedBy(SLOWER) : every) >= 0 && PriceTimes.between(hours, readAt, now);
    }

    private boolean daily() {
        return period == AggregationPeriod.ONE_DAY;
    }

    /**
     * The candles worth asking for to measure a report of this moment: the shortest that still reach the prices before it,
     * then coarser ones in case nobody has traded there for a while.
     */
    static List<AggregationPeriod> periods(Instant moment, VenueHours hours, Instant now) {
        Instant earlier = moment.minus(HOUR);
        if (!hours.running(earlier)) {
            // Before the opening the last price is from the end of the day before.
            LocalDate day = hours.dayAt(moment);
            if (hours.endOf(day).isAfter(moment)) day = hours.before(day);
            earlier = hours.endOf(day).minus(HOUR);
        }
        Instant needed = earlier;
        return PERIODS.stream().filter(period -> period == AggregationPeriod.ONE_DAY || !needed.isBefore(from(period, now))).toList();
    }

    /** One question brings everything the broker serves in candles of this length, so all reports of these days share it. */
    static HistoryRequest request(AggregationPeriod period, Instant now) {
        return new HistoryRequest(now.atZone(DAYS).toLocalDate().minusDays(back(period)), period);
    }

    private static Instant from(AggregationPeriod period, Instant now) {
        return now.atZone(DAYS).toLocalDate().minusDays(back(period)).atStartOfDay(DAYS).toInstant();
    }

    private static int back(AggregationPeriod period) {
        return period == AggregationPeriod.ONE_DAY ? DAILY : HistoryReach.days(period);
    }

    /**
     * What the price made of a report.
     *
     * @param moment when the report became known
     * @param exact  false when only its day is known and {@code moment} is the beginning of that day
     * @return empty when there is no price from before the report
     */
    Optional<PriceReaction> after(Instant moment, boolean exact) {
        long known = moment.toEpochMilli();
        int before = -1;
        while (before + 1 < prices.length && ends[before + 1] <= known) before++;
        if (before < 0) return Optional.empty();
        int first = before + 1, last = prices.length - 1;
        if (first > last) {
            return Optional.of(new PriceReaction(listing, prices[before], prices[before], Instant.ofEpochMilli(ends[before]), null, null, null,
                    hours.nextOpening(readAt).orElse(null), line(before)));
        }
        int day = lastOfFirstDay(known, first);
        return Optional.of(new PriceReaction(listing, prices[before], prices[last], Instant.ofEpochMilli(ends[last]),
                exact && !daily() ? hour(known, before, first) : null, over(day) ? percent(before, day) : null, percent(before, last), null, line(before)));
    }

    /** What nobody could trade on that day belongs to the next one; prices after the close count as its beginning. */
    private int lastOfFirstDay(long known, int first) {
        for (int k = first; k < prices.length; k++) {
            if (hours.endOf(LocalDate.ofEpochDay(days[k])).toEpochMilli() > known) return lastOfDay(k);
        }
        return prices.length - 1;
    }

    private int lastOfDay(int from) {
        int last = from;
        while (last + 1 < prices.length && days[last + 1] == days[from]) last++;
        return last;
    }

    private Double hour(long known, int before, int first) {
        int last = lastOfDay(first);
        boolean over = over(last);
        if (over && ends[last] - Math.max(known, starts[first]) < TOO_SHORT.toMillis()) {
            if (last + 1 == prices.length) return null;
            first = last + 1;
            last = lastOfDay(first);
            over = over(last);
        }
        long until = Math.max(known, starts[first]) + HOUR.toMillis();
        if (!over && readAt.toEpochMilli() < until) return null;
        // The price closest to that moment; on a day that ended sooner its last one.
        int at = first;
        while (at < last && ends[at + 1] <= until + period.length().toMillis() / 2) at++;
        return percent(before, at);
    }

    /** Whether the trading day of this price, its last one so far, is finished. */
    private boolean over(int last) {
        return last + 1 < prices.length || PriceTimes.over(hours, LocalDate.ofEpochDay(days[last]), readAt);
    }

    private double percent(int from, int to) {
        return (prices[to] / prices[from] - 1) * 100;
    }

    /** Twice as much after the report as before it, but always enough to see what it met. */
    private PriceReaction.Line line(int before) {
        int start = Math.max(0, before - Math.max(LEAST_BEFORE, (prices.length - 1 - before) / 2));
        List<Double> shown = new ArrayList<>(prices.length - start);
        for (int k = start; k < prices.length; k++) shown.add(prices[k]);
        return new PriceReaction.Line(shown, before - start);
    }
}
