package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The invented single trades: they add up to the candles, come at the bid or the ask, and are few where hardly anybody trades. */
class DemoTapeTest {
    /** A Monday morning, an hour later, and the start of that day in Germany. */
    private static final Instant MORNING = Instant.parse("2026-03-02T10:00:00Z"), LATER = Instant.parse("2026-03-02T11:00:30Z"),
            MIDNIGHT = Instant.parse("2026-03-01T23:00:00Z");
    private static final String HOME = "XETRA";

    private static DemoBroker at(Instant now) {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(now, ZoneOffset.UTC)));
        broker.connect();
        return broker;
    }

    private static TickHistorySnapshot ticks(Instant now, Listing listing, Instant start) {
        AtomicReference<TickHistorySnapshot> delivered = new AtomicReference<>();
        at(now).tickHistoryPort().subscribe(listing, new TickHistoryRequest(start, TickHistoryRequest.DEFAULT_LIMIT), delivered::set, failure -> fail(failure)).close();
        return delivered.get();
    }

    private static List<TradeTick> trades(Instant now, Instrument instrument, String venue) {
        return ticks(now, DemoMarket.listing(instrument, venue), MIDNIGHT).ticks();
    }

    private static long pieces(List<TradeTick> trades) {
        return trades.stream().mapToLong(trade -> trade.size().longValueExact()).sum();
    }

    @Test void theTradesOfAMinuteAddUpToItsCandle() {
        Listing home = DemoMarket.listing(DemoMarket.UNDERLYING, HOME);
        List<TradeTick> trades = ticks(LATER, home, MIDNIGHT).ticks();
        List<Candle> minutes = at(LATER).historicalDataPort().load(home, new HistoryRequest(LocalDate.of(2026, 3, 2), AggregationPeriod.ONE_MINUTE)).candles()
                .stream().filter(minute -> !minute.time().isBefore(MIDNIGHT)).toList();
        assertTrue(minutes.size() > 100, () -> "candles of the day: " + minutes.size());
        List<Long> volumes = new ArrayList<>();
        for (Candle minute : minutes) {
            Instant until = minute.time().plus(Duration.ofMinutes(1));
            if (until.isAfter(LATER)) continue;
            long traded = pieces(trades.stream().filter(trade -> !trade.time().isBefore(minute.time()) && trade.time().isBefore(until)).toList());
            assertEquals(minute.volume().longValueExact(), traded, () -> "minute " + minute.time());
            volumes.add(traded);
        }
        assertTrue(volumes.stream().distinct().count() > 30, "no minute is like the other");
    }

    @Test void everyTradeHappensAtTheBidOrTheAskAndBothSidesAreThere() {
        Listing home = DemoMarket.listing(DemoMarket.UNDERLYING, HOME);
        List<TradeTick> trades = ticks(MORNING, home, MIDNIGHT).ticks();
        int atAsk = 0, atBid = 0;
        for (TradeTick trade : trades.subList(trades.size() - 60, trades.size())) {
            var quote = at(trade.time()).marketDataPort().load(home);
            if (trade.price().equals(quote.ask().orElseThrow().price())) atAsk++;
            else if (trade.price().equals(quote.bid().orElseThrow().price())) atBid++;
        }
        assertEquals(60, atAsk + atBid);
        assertTrue(atAsk > 5 && atBid > 5, "bought " + atAsk + ", sold " + atBid);
    }

    @Test void aDayHasLargeOnesAndNeverMoreThanAWindowAsksFor() {
        TickHistorySnapshot day = ticks(Instant.parse("2026-03-02T16:35:00Z"), DemoMarket.listing(DemoMarket.UNDERLYING, HOME), MIDNIGHT);
        assertFalse(day.limitReached());
        List<Long> sizes = day.ticks().stream().map(trade -> trade.size().longValueExact()).sorted().toList();
        assertTrue(sizes.size() > 600, () -> "trades: " + sizes.size());
        long usual = sizes.get(sizes.size() / 2), large = sizes.stream().filter(size -> size > 8 * usual).count();
        assertTrue(large >= 3 && large < sizes.size() / 20, () -> "large ones: " + large);
        for (int i = 1; i < day.ticks().size(); i++) assertTrue(day.ticks().get(i).time().isAfter(day.ticks().get(i - 1).time()), "one after the other");
    }

    @Test void whatHasHappenedStaysAsItWas() {
        List<TradeTick> before = trades(MORNING, DemoMarket.UNDERLYING, HOME), after = trades(LATER, DemoMarket.UNDERLYING, HOME);
        assertTrue(after.size() > before.size());
        assertEquals(before, after.subList(0, before.size()));
        assertTrue(after.stream().allMatch(trade -> !trade.time().isAfter(LATER)), "nothing from the future");
    }

    @Test void awayFromTheHomeExchangeTradesAreRareAndABankReportsNone() {
        int home = trades(LATER, DemoMarket.UNDERLYING, HOME).size(), evening = trades(LATER, DemoMarket.UNDERLYING, DemoMarket.EVENING_VENUE).size();
        assertTrue(evening > 10 && evening < home / 3, evening + " beside " + home);
        assertEquals(List.of(), trades(LATER, DemoMarket.UNDERLYING, DemoMarket.DIRECT_VENUE));
        Instrument warrant = at(LATER).derivatives().example(DemoMarket.UNDERLYING.id(), ProductType.CLASSIC_CALL).orElseThrow();
        List<Listing> venues = at(LATER).listingPort().findListings(warrant);
        Instant evenings = Instant.parse("2026-03-02T19:00:00Z");
        List<TradeTick> listed = ticks(evenings, venues.getFirst(), MIDNIGHT).ticks();
        assertTrue(!listed.isEmpty() && listed.size() < 25, () -> "a handful at " + venues.getFirst().venue() + ": " + listed.size());
        assertEquals(List.of(), ticks(evenings, venues.getLast(), MIDNIGHT).ticks(), "the issuer sells without reporting");
    }

    @Test void theFiguresOfTheRunningDayCountWhatHasBeenTradedSoFar() {
        Listing home = DemoMarket.listing(DemoMarket.UNDERLYING, HOME);
        Candle morning = at(MORNING).historicalDataPort().load(home, new HistoryRequest(LocalDate.of(2026, 2, 2), AggregationPeriod.ONE_DAY)).candles().getLast();
        Candle evening = at(Instant.parse("2026-03-02T19:00:00Z")).historicalDataPort().load(home, new HistoryRequest(LocalDate.of(2026, 2, 2), AggregationPeriod.ONE_DAY)).candles().getLast();
        assertEquals(morning.time(), evening.time());
        assertTrue(morning.volume().longValue() > 0 && morning.volume().longValue() < evening.volume().longValue() / 2, morning.volume() + " and " + evening.volume());
        long traded = pieces(ticks(MORNING, home, MIDNIGHT).ticks());
        assertEquals(morning.volume().longValue(), traded, morning.volume().longValue() * 0.02);
    }
}
