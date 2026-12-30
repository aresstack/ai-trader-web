package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single trades of the invented exchanges, and with them the pieces their candles show. At a home exchange every
 * minute's pieces fall into a few trades of very different size; elsewhere, and for a product, somebody trades only now and
 * then. Each one happens at the bid or the ask of its moment, for a while more often at the one than at the other. A
 * finished minute never changes.
 */
final class DemoTape {
    private static final Duration MINUTE = Duration.ofMinutes(1);
    /** Trades of one minute at most, so that a whole day stays below what a window asks for. */
    private static final int MOST = 4;
    private static final int[] ROUND = {100, 200, 200, 250, 300, 500, 500, 750, 1000, 1000, 1500, 2000, 3000, 5000};
    private static final int DAYS_KEPT = 40;

    /** A venue at which every minute sees trades: its session, the pieces of the whole day and how they are spread. */
    record Busy(Instant opens, Instant closes, long pieces, DemoRhythm rhythm) {
        long between(Instant from, Instant until) {
            return Math.round(pieces * (rhythm.traded(part(until)) - rhythm.traded(part(from))));
        }

        private double part(Instant at) {
            return (double) Duration.between(opens, at).toMillis() / Duration.between(opens, closes).toMillis();
        }
    }

    /** A venue at which hardly anybody trades: how likely a minute sees a trade, and the pieces of a usual one; 0 for round numbers. */
    record Quiet(Instant opens, Instant closes, double chance, double usual) {
    }

    private static final class Day {
        private final List<TradeTick> ticks = new ArrayList<>();
        private Instant next;
    }

    private final DemoMarket market;
    private final Map<String, Day> days = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Day> eldest) {
            return size() > DAYS_KEPT;
        }
    };

    DemoTape(DemoMarket market) {
        this.market = market;
    }

    synchronized void forget() {
        days.clear();
    }

    /** The trades of one day from its first to {@code until}, oldest first; the day must have begun. */
    synchronized List<TradeTick> trades(Listing listing, LocalDate date, Instant until) {
        Busy busy = market.busy(listing, date);
        Quiet quiet = busy == null ? market.quiet(listing, date) : null;
        if (busy == null && quiet == null) return List.of();
        Instant opens = busy == null ? quiet.opens() : busy.opens(), closes = busy == null ? quiet.closes() : busy.closes();
        Day day = days.computeIfAbsent(listing.id().value() + " " + date, ignored -> new Day());
        if (day.next == null) day.next = opens;
        while (day.next.isBefore(closes) && !day.next.plus(MINUTE).isAfter(until)) {
            minute(listing, busy, quiet, day.next, day.ticks);
            day.next = day.next.plus(MINUTE);
        }
        int finished = day.ticks.size();
        while (finished > 0 && day.ticks.get(finished - 1).time().isAfter(until)) finished--;
        List<TradeTick> ticks = new ArrayList<>(day.ticks.subList(0, finished));
        if (finished == day.ticks.size() && day.next.isBefore(closes) && !day.next.isAfter(until)) {
            List<TradeTick> running = new ArrayList<>();
            minute(listing, busy, quiet, day.next, running);
            running.stream().filter(tick -> !tick.time().isAfter(until)).forEach(ticks::add);
        }
        return ticks;
    }

    /** The pieces a quiet venue turned over between two moments, e.g. within one candle. */
    static long pieces(Listing listing, Quiet quiet, Instant from, Instant until) {
        long sum = 0;
        for (Instant start = from; start.isBefore(until); start = start.plus(MINUTE)) sum += one(listing, quiet, start);
        return sum;
    }

    private void minute(Listing listing, Busy busy, Quiet quiet, Instant start, List<TradeTick> into) {
        long seed = seed(listing, start);
        long[] sizes = busy == null ? new long[] {one(listing, quiet, start)} : split(seed, busy.between(start, start.plus(MINUTE)), busy.pieces() / 1400.0);
        long[] moments = new long[sizes.length];
        for (int i = 0; i < moments.length; i++) moments[i] = (long) (DemoRhythm.unit(seed, 30 + i) * 59_000);
        Arrays.sort(moments);
        double buyers = 0.5 + 0.26 * Math.sin(start.getEpochSecond() / 60.0 / 19 + Math.floorMod(listing.id().value().hashCode(), 60));
        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i] <= 0) continue;
            Instant time = start.plusMillis(moments[i] + i);
            MarketDataSnapshot quote = market.at(listing, time);
            boolean bought = DemoRhythm.unit(seed, 60 + i) < buyers;
            BigDecimal price = (bought ? quote.ask() : quote.bid()).or(quote::last).map(MarketDataSnapshot.Quote::price).orElseThrow();
            into.add(new TradeTick(time, price, BigDecimal.valueOf(sizes[i])));
        }
    }

    private static long seed(Listing listing, Instant start) {
        return listing.id().value().hashCode() * 1_000_003L + start.getEpochSecond() / 60;
    }

    /** The one trade of a quiet venue in this minute, or 0. */
    private static long one(Listing listing, Quiet quiet, Instant start) {
        long seed = seed(listing, start);
        if (DemoRhythm.unit(seed, 0) >= quiet.chance()) return 0;
        if (quiet.usual() <= 0) return ROUND[(int) (DemoRhythm.unit(seed, 1) * ROUND.length)];
        double size = quiet.usual() * Math.exp(0.9 * bell(seed, 2)) * (DemoRhythm.unit(seed, 5) < 0.03 ? 14 : 1);
        return Math.max(1, Math.round(size));
    }

    /** A minute's pieces as single trades; when there are far more than usual, one investor stands behind most of them. */
    private static long[] split(long seed, long pieces, double usual) {
        if (pieces <= 0) return new long[0];
        boolean block = pieces > 11 * usual;
        int trades = (int) Math.max(1, Math.min(Math.min(MOST, pieces), Math.round(pieces / usual * (0.6 + 0.8 * DemoRhythm.unit(seed, 1)))));
        double[] weights = new double[trades];
        for (int i = 0; i < trades; i++) weights[i] = Math.exp(1.1 * bell(seed, 10 + 2 * i));
        int large = (int) (DemoRhythm.unit(seed, 7) * trades);
        if (block) weights[large] = 0;
        double sum = Arrays.stream(weights).sum();
        if (block) weights[large] = sum == 0 ? 1 : 6 * sum;
        sum = Arrays.stream(weights).sum();
        long[] sizes = new long[trades];
        long left = pieces;
        for (int i = 0; i < trades; i++) {
            sizes[i] = i == trades - 1 ? left : Math.min(left - (trades - 1 - i), Math.max(1, Math.round(pieces * weights[i] / sum)));
            left -= sizes[i];
        }
        return sizes;
    }

    /** An invented number around 0, seldom beyond 2 on either side. */
    private static double bell(long seed, long place) {
        double radius = Math.sqrt(-2 * Math.log(1 - DemoRhythm.unit(seed, place)));
        return radius * Math.cos(2 * Math.PI * DemoRhythm.unit(seed, place + 1));
    }
}
