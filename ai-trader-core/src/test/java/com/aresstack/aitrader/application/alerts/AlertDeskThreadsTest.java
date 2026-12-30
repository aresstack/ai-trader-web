package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.alerts.Bench.DEMO;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER_VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Prices, clicks and rounds come from different threads. */
class AlertDeskThreadsTest {
    @Test
    @Timeout(20)
    void nothingIsLostOrToldTwiceWhenEverythingHappensAtOnce() throws Exception {
        ExecutorService worker = Executors.newFixedThreadPool(4);
        ExecutorService outside = Executors.newFixedThreadPool(4);
        Bench.Market market = new Bench.Market();
        AlertDesk desk = new AlertDesk(new AlertKinds().register(new PriceCondition.Kind()), AlertStore.none(), new Locked(market), Clock.systemUTC(), worker);
        Queue<String> told = new ConcurrentLinkedQueue<>();
        desk.onHit(hits -> hits.forEach(alert -> told.add(alert.id())));
        // A listener that asks back must not stand still.
        desk.onChange(desk::views);
        desk.start();
        desk.addAll(List.of(AlertRequest.below(DEMO, VENUE, of(100)), AlertRequest.above(OTHER, OTHER_VENUE, of(200))));
        CountDownLatch done = new CountDownLatch(4);
        int rounds = 400;
        outside.execute(() -> run(done, rounds, i -> quote(market, i % 2 == 0 ? 101 : 99)));
        outside.execute(() -> run(done, rounds, i -> desk.tick()));
        outside.execute(() -> run(done, rounds, i -> {
            Alert alert = desk.add(AlertRequest.above(DEMO, VENUE, of(1000 + i)));
            desk.move(alert.id(), of(2000 + i));
            desk.remove(alert.id());
        }));
        outside.execute(() -> run(done, rounds, i -> {
            desk.connected(i % 20 != 0);
            desk.views();
            desk.allSeen();
        }));
        assertTrue(done.await(15, TimeUnit.SECONDS), "somebody waits for somebody else");
        desk.connected(true);
        for (int i = 0; i < 200 && told.isEmpty(); i++) {
            quote(market, i % 2 == 0 ? 101 : 99);
            Thread.sleep(5);
        }
        assertEquals(1, told.size(), "an alarm for once goes off once");
        assertEquals(2, desk.all().size());
        desk.close();
        worker.shutdown();
        outside.shutdown();
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
    }

    private interface Work {
        void round(int number);
    }

    private static void run(CountDownLatch done, int rounds, Work work) {
        try {
            for (int i = 0; i < rounds; i++) work.round(i);
        } finally {
            done.countDown();
        }
    }

    private static void quote(Bench.Market market, double price) {
        Consumer<MarketDataSnapshot> receiver;
        synchronized (market) {
            receiver = market.open.get(VENUE.id().value());
        }
        if (receiver == null) return;
        Instant now = Instant.now();
        receiver.accept(new MarketDataSnapshot(VENUE, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(of(price), BigDecimal.ONE, now)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), now));
    }

    /** The bench's market is written for one thread. */
    private record Locked(Bench.Market market) implements AlertMarket {
        @Override public Subscription quotes(Listing listing,
                Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
            synchronized (market) {
                var opened = market.quotes(listing, onQuote, onError);
                return () -> {
                    synchronized (market) {
                        opened.close();
                    }
                };
            }
        }

        @Override public HistoricalDataSnapshot candles(Listing listing,
                HistoryRequest request) {
            synchronized (market) {
                return market.candles(listing, request);
            }
        }

        @Override public Optional<Listing> venue(Instrument instrument) {
            return market.venue(instrument);
        }

        @Override public TradingCalendar calendar(Listing listing) {
            return market.calendar(listing);
        }
    }
}
