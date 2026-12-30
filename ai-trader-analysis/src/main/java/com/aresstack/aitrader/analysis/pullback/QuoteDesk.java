package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackQuotes;
import com.aresstack.aitrader.application.pullback.PullbackQuotes.Quote;
import com.aresstack.aitrader.domain.Listing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Holds the subscriptions to running prices: as many as are on screen, not more. Prices arrive on any
 * thread and often; they are collected and taken over together. Everything else happens on the radar's thread.
 */
final class QuoteDesk {
    private static final System.Logger LOG = System.getLogger(QuoteDesk.class.getName());

    record Wanted(MarketBoard board, MarketBoard.Stock stock) { }

    private static final class Open {
        private final Wanted wanted;
        private Subscription subscription = () -> { };

        private Open(Wanted wanted) {
            this.wanted = wanted;
        }
    }

    /** Stocks asked for their price at the same time during a round through a whole market. */
    private static final int LANES = 6;
    private static final Duration ROUND_AGAIN = Duration.ofMinutes(10);
    static final Duration NO_ANSWER = Duration.ofSeconds(6);

    private final PullbackQuotes source;
    private final Clock clock;
    private final Executor own;
    private final Runnable changed;
    private final Map<String, Open> open = new HashMap<>();
    private final Map<String, Listing> indexListings = new HashMap<>();
    private final Map<String, Subscription> indexes = new HashMap<>();
    private final Map<Wanted, Quote> latest = new ConcurrentHashMap<>();
    private final Map<MarketBoard, Quote> latestIndex = new ConcurrentHashMap<>();
    private final AtomicBoolean announced = new AtomicBoolean();
    private final Map<MarketBoard, Round> rounds = new HashMap<>();

    /** One pass through the stocks of a market that have no price of today yet. */
    private static final class Round {
        private final Deque<MarketBoard.Stock> left = new ArrayDeque<>();
        private final Map<MarketBoard.Stock, Subscription> asked = new HashMap<>();
        private final Map<MarketBoard.Stock, Instant> since = new HashMap<>();
        private Instant begun;
    }

    /** @param changed told on the radar's thread when there are new prices to take over */
    QuoteDesk(PullbackQuotes source, Clock clock, Executor own, Runnable changed) {
        this.source = source;
        this.clock = clock;
        this.own = own;
        this.changed = changed;
    }

    /** Follows exactly these stocks from now on. */
    void keep(Map<String, Wanted> wanted) {
        for (String key : List.copyOf(open.keySet())) {
            Wanted now = wanted.get(key);
            // The board may have been thrown away and read anew in between.
            if (now != null && now.stock() == open.get(key).wanted.stock()) continue;
            close(open.remove(key).subscription);
        }
        wanted.forEach((key, each) -> {
            if (open.containsKey(key)) return;
            Open follower = new Open(each);
            open.put(key, follower);
            follower.subscription = follow(each.stock().stock.listing(), quote -> {
                latest.put(each, quote);
                announce();
            });
        });
        if (wanted.isEmpty()) indexes(Set.of());
    }

    void index(String market, Listing listing) {
        indexListings.put(market, listing);
    }

    /** Follows the indexes of these markets; without them a running price would be compared with yesterday's market. */
    void indexes(Collection<MarketBoard> shown) {
        Set<String> wanted = new HashSet<>();
        for (MarketBoard board : shown) if (indexListings.containsKey(board.home.id())) wanted.add(board.home.id());
        for (String market : List.copyOf(indexes.keySet())) if (!wanted.contains(market)) close(indexes.remove(market));
        for (MarketBoard board : shown) {
            String market = board.home.id();
            if (!wanted.contains(market) || indexes.containsKey(market)) continue;
            indexes.put(market, follow(indexListings.get(market), quote -> {
                latestIndex.put(board, quote);
                announce();
            }));
        }
    }

    private Subscription follow(Listing listing, java.util.function.Consumer<Quote> listener) {
        try {
            return source.follow(listing, listener);
        } catch (RuntimeException refused) {
            LOG.log(System.Logger.Level.DEBUG, "No running price for " + listing, refused);
            return () -> { };
        }
    }

    private void announce() {
        if (announced.compareAndSet(false, true)) own.execute(changed);
    }

    /** Takes over what has arrived since the last time. */
    void take() {
        announced.set(false);
        for (Map.Entry<MarketBoard, Quote> each : Map.copyOf(latestIndex).entrySet()) {
            latestIndex.remove(each.getKey(), each.getValue());
            Instant at = each.getValue().at();
            if (at != null) each.getKey().quoteIndex(running(each.getKey(), each.getValue()), at);
        }
        for (Map.Entry<Wanted, Quote> each : Map.copyOf(latest).entrySet()) {
            latest.remove(each.getKey(), each.getValue());
            Instant at = each.getValue().at();
            MarketBoard board = each.getKey().board();
            if (at != null) board.quote(each.getKey().stock(), running(board, each.getValue()), at);
        }
    }

    private static PriceBars.Running running(MarketBoard board, Quote quote) {
        double price = quote.price();
        return new PriceBars.Running(board.calendar().dayOf(quote.at()), number(quote.open(), price), number(quote.high(), price), number(quote.low(), price), price,
                number(quote.volume(), 0), number(quote.previousClose(), 0));
    }

    private static double number(Double value, double otherwise) {
        return value == null || value.isNaN() || value <= 0 ? otherwise : value;
    }

    // ---- a round through a market

    /**
     * Asks these stocks once for their price, unless that happened a short time ago.
     *
     * @return whether it still goes on; then it has to be called again
     */
    boolean sweep(MarketBoard board, List<MarketBoard.Stock> stocks) {
        Instant now = clock.instant();
        Round round = rounds.get(board);
        if (round == null || round.left.isEmpty() && round.asked.isEmpty() && Duration.between(round.begun, now).compareTo(ROUND_AGAIN) > 0) {
            round = new Round();
            round.begun = now;
            for (MarketBoard.Stock stock : stocks) if (stock.bars == stock.stored) round.left.add(stock);
            rounds.put(board, round);
        }
        for (Map.Entry<MarketBoard.Stock, Instant> each : Map.copyOf(round.since).entrySet()) {
            if (Duration.between(each.getValue(), now).compareTo(NO_ANSWER) >= 0) answered(round, each.getKey());
        }
        proceed(board, round);
        return !round.left.isEmpty() || !round.asked.isEmpty();
    }

    private void proceed(MarketBoard board, Round round) {
        while (round.asked.size() < LANES && !round.left.isEmpty()) {
            MarketBoard.Stock stock = round.left.poll();
            Wanted wanted = new Wanted(board, stock);
            AtomicBoolean first = new AtomicBoolean(true);
            round.since.put(stock, clock.instant());
            round.asked.put(stock, () -> { });
            Subscription subscription = follow(stock.stock.listing(), quote -> {
                if (!first.compareAndSet(true, false)) return;
                latest.put(wanted, quote);
                own.execute(() -> {
                    answered(round, stock);
                    proceed(board, round);
                });
                announce();
            });
            // A source may answer before the call returns; then there is nothing left to wait for.
            if (round.since.containsKey(stock)) round.asked.put(stock, subscription);
            else close(subscription);
        }
    }

    private static void answered(Round round, MarketBoard.Stock stock) {
        round.since.remove(stock);
        Subscription subscription = round.asked.remove(stock);
        if (subscription != null) close(subscription);
    }

    private static void close(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException failed) {
            LOG.log(System.Logger.Level.DEBUG, "A subscription could not be closed", failed);
        }
    }

    void close() {
        keep(Map.of());
        rounds.values().forEach(round -> round.asked.values().forEach(QuoteDesk::close));
        rounds.clear();
    }
}
