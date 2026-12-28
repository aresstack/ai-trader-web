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
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Supplement intraday charts with complete trade buckets from the same listing. */
public final class IntradayHistory implements HistoricalDataPort {
    private final HistoricalDataPort history;
    private final TickHistoryPort trades;

    public IntradayHistory(HistoricalDataPort history, TickHistoryPort trades) {
        this.history = history;
        this.trades = trades;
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
        var window = new TickHistoryRequest(start, TickHistoryRequest.DEFAULT_LIMIT);
        var chart = new Window(listing, request.period(), receive);
        Subscription primary = history.subscribe(listing, request, chart::bars, error);
        try {
            Subscription supplement = trades.subscribe(listing, window, chart::ticks, failure -> chart.resetTrades());
            return () -> {
                try { supplement.close(); } finally { primary.close(); }
            };
        } catch (RuntimeException unavailable) {
            chart.resetTrades();
            return primary;
        }
    }

    private static final class Window {
        private final Listing listing;
        private final ChronoUnit interval;
        private final Consumer<HistoricalDataSnapshot> receive;
        private HistoricalDataSnapshot bars;
        private List<Candle> supplement = List.of();
        /** Buckets an earlier answer showed completely; they outlive the rolling window of the trades. */
        private TreeMap<Instant, Candle> finished = new TreeMap<>();
        private Instant latestTrade;

        Window(Listing listing, AggregationPeriod period, Consumer<HistoricalDataSnapshot> receive) {
            this.listing = listing;
            interval = period == AggregationPeriod.ONE_SECOND ? ChronoUnit.SECONDS : ChronoUnit.MINUTES;
            this.receive = receive;
        }

        synchronized void bars(HistoricalDataSnapshot snapshot) {
            if (!listing.id().equals(snapshot.listing().id())) return;
            bars = snapshot;
            publish();
        }

        synchronized void resetTrades() {
            finished = new TreeMap<>();
            if (supplement.isEmpty()) return;
            supplement = List.of();
            publish();
        }

        synchronized void ticks(TickHistorySnapshot snapshot) {
            if (!listing.id().equals(snapshot.listing().id())) return;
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
            // the start carries everything itself.
            if (snapshot.ticks().size() >= snapshot.request().limit()) {
                Instant oldest = sorted.getFirst().time().truncatedTo(interval);
                buckets.remove(oldest);
                finished.headMap(oldest, true).forEach(buckets::putIfAbsent);
            }
            unknown.forEach(buckets::remove);
            supplement = List.copyOf(buckets.values());
            // The newest bucket is still running; it counts as finished once a later trade follows it.
            finished = new TreeMap<>(buckets.headMap(latestTrade.truncatedTo(interval), false));
            publish();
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
            if (!broker.time().equals(latestTrade.truncatedTo(interval))
                    || broker.open().compareTo(derived.open()) != 0
                    || broker.high().compareTo(derived.high()) > 0
                    || broker.low().compareTo(derived.low()) < 0
                    || broker.volume().compareTo(derived.volume()) >= 0) return broker;
            return derived;
        }
    }
}
