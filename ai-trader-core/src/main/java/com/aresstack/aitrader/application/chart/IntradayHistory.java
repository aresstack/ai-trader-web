package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Supplement intraday charts with complete trade buckets from the same listing. */
public final class IntradayHistory implements HistoricalDataPort {
    private final HistoricalDataPort history;
    private final TickHistoryPort trades;
    private final Executor elsewhere;
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.chart.data");

    public IntradayHistory(HistoricalDataPort history, TickHistoryPort trades) {
        this(history, trades, task -> Thread.ofVirtual().name("intraday-trades").start(task));
    }

    /** @param elsewhere runs the change to another trade window, away from the stream that asked for it */
    IntradayHistory(HistoricalDataPort history, TickHistoryPort trades, Executor elsewhere) {
        this.history = history;
        this.trades = trades;
        this.elsewhere = elsewhere;
    }

    @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
        return history.load(listing, request);
    }

    @Override public Subscription subscribe(Listing listing, HistoryRequest request,
            Consumer<HistoricalDataSnapshot> receive, Consumer<Throwable> error) {
        if (request.period() != AggregationPeriod.ONE_SECOND && request.period() != AggregationPeriod.ONE_MINUTE) {
            return history.subscribe(listing, request, receive, error);
        }
        Instant start = request.startInstant(ZoneId.systemDefault());
        var chart = new Window(listing, request.period(), receive, trades, start, elsewhere);
        Subscription primary = history.subscribe(listing, request, chart::bars, error);
        chart.follow(TickHistoryRequest.DEFAULT_LIMIT);
        chart.followNewest();
        return () -> {
            try { chart.close(); } finally { primary.close(); }
        };
    }

    /** A trade window is widened at most this far to reach back to the provider's last candle. */
    static final int WIDEST_LIMIT = 32_000;
    private static final int WIDER = 4;
    /**
     * The newest trades alone, a question small enough to be asked every few seconds: they keep
     * the running candle moving where the provider pushes nothing by itself.
     */
    public static final int NEWEST_LIMIT = 100;

    private static final class Window {
        private final Listing listing;
        private final ChronoUnit interval;
        private final Consumer<HistoricalDataSnapshot> receive;
        private final TickHistoryPort trades;
        private final Instant start;
        private final Executor elsewhere;
        private HistoricalDataSnapshot bars;
        /** Buckets of the trade window as its last answer showed them. */
        private TreeMap<Instant, Candle> window = new TreeMap<>();
        /** Buckets an earlier answer showed completely; they outlive the rolling window of the trades. */
        private TreeMap<Instant, Candle> finished = new TreeMap<>();
        /** Trades after the window's newest one, from the small question in between two answers of the window. */
        private final List<TradeTick> newer = new ArrayList<>();
        private List<Candle> supplement = List.of();
        private Instant latestTrade;
        /** The newest trade the supplement shows, from the window or from the trades after it. */
        private Instant newest;
        private Subscription following;
        private Subscription followingNewest;
        /** The limit of the trade window that counts; answers to another one are stale. */
        private int limit;
        /** Trades of the largest answer so far; a wider question that brings no more has hit the provider's own limit. */
        private int most;
        /** How far back the window reaches, whether it is cut off there by its limit, and which limit answered so. */
        private Instant reach;
        private boolean full;
        private int answered;
        private boolean widened;
        private boolean closed;

        Window(Listing listing, AggregationPeriod period, Consumer<HistoricalDataSnapshot> receive,
                TickHistoryPort trades, Instant start, Executor elsewhere) {
            this.listing = listing;
            interval = period == AggregationPeriod.ONE_SECOND ? ChronoUnit.SECONDS : ChronoUnit.MINUTES;
            this.receive = receive;
            this.trades = trades;
            this.start = start;
            this.elsewhere = elsewhere;
        }

        /** Follows the trades with this limit and lets go of the window before. */
        void follow(int wanted) {
            Subscription before;
            synchronized (this) {
                if (closed) return;
                limit = wanted;
                before = following;
                following = null;
            }
            close(before);
            Subscription created;
            try {
                created = trades.subscribe(listing, new TickHistoryRequest(start, wanted), snapshot -> ticks(wanted, snapshot), failure -> failed(wanted));
            } catch (RuntimeException unavailable) {
                failed(wanted);
                return;
            }
            boolean late;
            synchronized (this) {
                late = closed || limit != wanted;
                if (!late) following = created;
            }
            if (late) close(created);
        }

        /** Without the small question the candle still moves with every answer of the window. */
        void followNewest() {
            Subscription created;
            try {
                created = trades.subscribe(listing, new TickHistoryRequest(start, NEWEST_LIMIT), this::newestTicks, failure -> { });
            } catch (RuntimeException unavailable) {
                return;
            }
            boolean late;
            synchronized (this) {
                late = closed;
                if (!late) followingNewest = created;
            }
            if (late) close(created);
        }

        void close() {
            Subscription window;
            Subscription small;
            synchronized (this) {
                closed = true;
                window = following;
                small = followingNewest;
                following = null;
                followingNewest = null;
            }
            close(window);
            close(small);
        }

        private static void close(Subscription subscription) {
            if (subscription == null) return;
            try {
                subscription.close();
            } catch (RuntimeException ignored) {
                // A stream that cannot be let go of delivers into a closed window, which ignores it.
            }
        }

        /** A wider window the provider refuses falls back to the usual one; without that one there is no supplement. */
        private void failed(int wanted) {
            boolean fallBack;
            synchronized (this) {
                if (closed || limit != wanted) return;
                fallBack = wanted > TickHistoryRequest.DEFAULT_LIMIT;
                if (fallBack) {
                    widened = true;
                    LOG.log(System.Logger.Level.INFO, "Trades {0} {1}: a window of {2} is not served, back to {3}", listing.venue(),
                            listing.id().value(), Integer.toString(wanted), Integer.toString(TickHistoryRequest.DEFAULT_LIMIT));
                }
                else resetTrades();
            }
            if (fallBack) again(TickHistoryRequest.DEFAULT_LIMIT);
        }

        /** Another limit is asked for on a thread of its own, never inside a callback of the stream it replaces. */
        private synchronized void again(int wanted) {
            if (closed || limit == wanted) return;
            limit = wanted;
            elsewhere.execute(() -> follow(wanted));
        }

        /**
         * The provider's candles can end long before now (a session it pushes nothing to answers
         * with what it has stored), while the trades reach now but only as far back as their
         * limit. Between the two lies a hole the chart could only draw flat. So a full trade
         * window that does not reach back to the last candle is asked for wider until it connects
         * or the provider gives no more. That happens once per chart: the buckets the wide window
         * showed stay, and the usual window follows again.
         */
        private void connect() {
            // While another window has been asked for, what the one before showed decides nothing.
            if (answered != limit || bars == null || bars.candles().isEmpty() || reach == null) return;
            if (bars.period().length().compareTo(interval.getDuration()) != 0) return;
            Instant afterLastCandle = bars.candles().getLast().time().plus(interval.getDuration());
            boolean hole = full && reach.isAfter(afterLastCandle);
            if (hole && !widened && limit < WIDEST_LIMIT) {
                int wider = Math.min(WIDEST_LIMIT, limit * WIDER);
                LOG.log(System.Logger.Level.INFO, "Trades {0} {1}: window of {2} starts {3}, the provider''s candles end {4}; asking for {5}",
                        listing.venue(), listing.id().value(), Integer.toString(limit), reach, afterLastCandle, Integer.toString(wider));
                again(wider);
            } else if (limit > TickHistoryRequest.DEFAULT_LIMIT) {
                LOG.log(System.Logger.Level.INFO, "Trades {0} {1}: window of {2} brought {3} trades and starts {4}, the provider''s candles end {5}: {6}",
                        listing.venue(), listing.id().value(), Integer.toString(limit), Integer.toString(most), reach, afterLastCandle,
                        hole ? "a hole remains" : "connected");
                widened = true;
                again(TickHistoryRequest.DEFAULT_LIMIT);
            }
        }

        synchronized void bars(HistoricalDataSnapshot snapshot) {
            if (closed || !listing.id().equals(snapshot.listing().id())) return;
            bars = snapshot;
            publish();
            connect();
        }

        synchronized void resetTrades() {
            finished = new TreeMap<>();
            window = new TreeMap<>();
            newer.clear();
            latestTrade = null;
            newest = null;
            reach = null;
            if (supplement.isEmpty()) return;
            supplement = List.of();
            publish();
        }

        synchronized void ticks(int asked, TickHistorySnapshot snapshot) {
            if (closed || asked != limit || !listing.id().equals(snapshot.listing().id())) return;
            if (snapshot.incomplete() > 0 || snapshot.ticks().isEmpty()) {
                resetTrades();
                return;
            }
            List<TradeTick> sorted = snapshot.ticks().stream()
                    .filter(t -> !t.time().isBefore(snapshot.request().start()))
                    .sorted(Comparator.comparing(TradeTick::time)).toList();
            if (sorted.isEmpty()) {
                resetTrades();
                return;
            }
            latestTrade = sorted.getLast().time();
            var buckets = new TreeMap<Instant, Candle>();
            var unknown = new java.util.HashSet<Instant>();
            for (TradeTick tick : sorted) {
                Instant key = tick.time().truncatedTo(interval);
                if (tick.size() == null || tick.size().signum() < 0) {
                    unknown.add(key);
                    continue;
                }
                buckets.compute(key, (time, prior) -> extend(time, prior, tick));
            }
            // Exclude the oldest, potentially truncated bucket of a full response. What the window has
            // left behind stays as an earlier answer showed it; a window that still reaches back to
            // the start carries everything itself. Where the provider cuts a widened window off is
            // not known, so its oldest bucket never counts.
            full = snapshot.ticks().size() >= snapshot.request().limit() || limit > TickHistoryRequest.DEFAULT_LIMIT;
            if (full) {
                Instant oldest = sorted.getFirst().time().truncatedTo(interval);
                buckets.remove(oldest);
                finished.headMap(oldest, true).forEach(buckets::putIfAbsent);
            }
            unknown.forEach(buckets::remove);
            window = buckets;
            answered = asked;
            reach = buckets.isEmpty() ? null : buckets.firstKey();
            // The newest bucket is still running; it counts as finished once a later trade follows it.
            finished = new TreeMap<>(buckets.headMap(latestTrade.truncatedTo(interval), false));
            newer.removeIf(tick -> !tick.time().isAfter(latestTrade));
            // A wider question that brings no more trades than a narrower one has hit the provider's own limit.
            if (limit > TickHistoryRequest.DEFAULT_LIMIT && snapshot.ticks().size() <= most) widened = true;
            most = Math.max(most, snapshot.ticks().size());
            compose();
            publish();
            connect();
        }

        /**
         * The newest trades in between: only what lies after everything known moves the running
         * candle, and only where nothing can be missing before it. An answer that is cut off by
         * its limit and does not reach back to the last known trade has left trades out; it is
         * passed over, and the next answer of the window brings them.
         */
        synchronized void newestTicks(TickHistorySnapshot snapshot) {
            if (closed || latestTrade == null || !listing.id().equals(snapshot.listing().id())) return;
            if (snapshot.incomplete() > 0 || snapshot.ticks().isEmpty()) return;
            Instant known = newer.isEmpty() ? latestTrade : newer.getLast().time();
            List<TradeTick> sorted = snapshot.ticks().stream().sorted(Comparator.comparing(TradeTick::time)).toList();
            if (snapshot.limitReached() && sorted.getFirst().time().isAfter(known)) return;
            List<TradeTick> fresh = sorted.stream().filter(tick -> tick.time().isAfter(known)).toList();
            if (fresh.isEmpty()) return;
            newer.addAll(fresh);
            compose();
            publish();
        }

        private void compose() {
            var buckets = new TreeMap<>(window);
            var unknown = new java.util.HashSet<Instant>();
            Instant running = latestTrade.truncatedTo(interval);
            newest = latestTrade;
            for (TradeTick tick : newer) {
                Instant key = tick.time().truncatedTo(interval);
                newest = tick.time();
                // A running bucket the window does not show (cut off, or a trade of unknown size) cannot be continued.
                if (key.equals(running) && !window.containsKey(key)) continue;
                if (tick.size() == null || tick.size().signum() < 0) {
                    unknown.add(key);
                    continue;
                }
                buckets.compute(key, (time, prior) -> extend(time, prior, tick));
            }
            // As in the window: a bucket with a trade of unknown size is not shown as if it were complete.
            unknown.forEach(buckets::remove);
            supplement = List.copyOf(buckets.values());
        }

        private Candle extend(Instant time, Candle prior, TradeTick tick) {
            var price = tick.price();
            if (prior == null) return new Candle(time, price, price, price, price, tick.size());
            return new Candle(time, prior.open(), prior.high().max(price), prior.low().min(price),
                    price, prior.volume().add(tick.size()));
        }

        private void publish() {
            if (bars == null) return;
            // Coarser candles than asked for (the provider's answer to a long range) take no trade buckets.
            if (supplement.isEmpty() || bars.period().length().compareTo(interval.getDuration()) != 0) {
                receive.accept(bars);
                return;
            }
            var merged = new TreeMap<Instant, Candle>();
            for (Candle bar : bars.candles()) {
                if (!bar.time().equals(bar.time().truncatedTo(interval))) {
                    receive.accept(bars);
                    return;
                }
                merged.put(bar.time(), bar);
            }
            for (Candle trade : supplement) {
                merged.merge(trade.time(), trade, this::updateLatest);
            }
            receive.accept(new HistoricalDataSnapshot(listing, bars.period(), List.copyOf(merged.values()),
                    bars.expectedClosingTime(), bars.lastAggregateEndTime()));
        }

        private Candle updateLatest(Candle broker, Candle derived) {
            // Update only the last bucket when the trades preserve the provider's OHLC history.
            if (!broker.time().equals(newest.truncatedTo(interval))
                    || broker.open().compareTo(derived.open()) != 0
                    || broker.high().compareTo(derived.high()) > 0
                    || broker.low().compareTo(derived.low()) < 0
                    || broker.volume().compareTo(derived.volume()) >= 0) return broker;
            return derived;
        }
    }
}
