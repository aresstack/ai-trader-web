package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.application.today.cards.MarketEntry;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invented markets of the start page: every one that is offered can be found and has a course. */
class DemoTodayMarketsTest {
    private static Clock clock(String at) {
        return Clock.fixed(Instant.parse(at), ZoneId.of("UTC"));
    }

    private static DemoBroker at(String instant) {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock(instant)));
        broker.connect();
        return broker;
    }

    private static List<Candle> days(DemoBroker broker, Instrument instrument, LocalDate from) {
        return broker.market().load(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst()), new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles();
    }

    @Test void whatThePageShowsAtFirstIsOfferedUnderTheSameKeysInTheDemo() {
        List<String> real = MarketEntry.all().stream().map(MarketEntry::key).toList();
        List<String> demo = DemoTodayMarkets.entries().stream().map(MarketEntry::key).toList();
        for (String key : List.of("dax", "mdax", "stoxx50", "sp500", "nasdaq100", "dow", "eurusd", "oil", "gold", "ust10y")) {
            assertTrue(real.contains(key), key);
            assertTrue(demo.contains(key), key);
        }
        assertEquals(demo.size(), demo.stream().distinct().count());
    }

    @Test void everyMarketIsFoundAndMovesLikeAMarket() {
        DemoBroker broker = at("2026-12-29T16:00:00Z");
        for (MarketEntry entry : DemoTodayMarkets.entries()) {
            if (entry.ids().isEmpty() || entry.key().equals("eurusd")) continue;
            // The market finds it by the first one, the daily prices kept on this computer by its ISIN.
            String id = entry.ids().getFirst();
            Instrument instrument = broker.market().resolve(id).orElseThrow(() -> new AssertionError(entry.key() + ": " + id));
            assertEquals(entry.name(), instrument.name());
            assertEquals(List.of(instrument.id(), instrument.isin()), entry.ids(), entry.key());
            List<Candle> days = days(broker, instrument, LocalDate.of(2026, 1, 5));
            assertTrue(days.size() > 200, entry.key() + " has " + days.size() + " days");
            for (int i = 1; i < days.size(); i++) {
                double move = days.get(i).close().doubleValue() / days.get(i - 1).close().doubleValue() - 1;
                assertTrue(Math.abs(move) < 0.12, entry.key() + " moves " + move + " on " + days.get(i).time());
            }
        }
        broker.shutdown();
    }

    @Test void theSameDayHasTheSamePriceWheneverItIsLookedAt() {
        DemoBroker early = at("2026-12-18T16:00:00Z");
        DemoBroker late = at("2026-12-29T16:00:00Z");
        Instrument oil = early.market().resolve("DEMO-M-DOL").orElseThrow();
        LocalDate from = LocalDate.of(2026, 11, 2);
        Map<Instant, String> before = days(early, oil, from).stream().filter(day -> day.time().isAfter(Instant.parse("2026-11-03T00:00:00Z")) && day.time().isBefore(Instant.parse("2026-12-17T00:00:00Z")))
                .collect(Collectors.toMap(Candle::time, day -> day.close().toPlainString()));
        Map<Instant, String> after = days(late, oil, from).stream().collect(Collectors.toMap(Candle::time, day -> day.close().toPlainString()));
        assertFalse(before.isEmpty());
        before.forEach((day, close) -> assertEquals(close, after.get(day), day.toString()));
        early.shutdown();
        late.shutdown();
    }

    @Test void theYieldIsPublishedForTradingDaysThatAreOver() {
        InterestRatesPort yields = DemoTodayMarkets.yields(clock("2026-12-29T16:00:00Z"));
        List<RateQuote> quotes;
        try {
            quotes = yields.recent(10);
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }
        assertEquals(10, quotes.size());
        assertEquals(LocalDate.of(2026, 12, 28), quotes.get(0).day());
        assertTrue(quotes.stream().noneMatch(quote -> quote.day().equals(LocalDate.of(2026, 12, 25))), "Christmas has no yield");
        assertTrue(quotes.stream().allMatch(quote -> VenueCalendars.newYork().tradingDay(quote.day()) && quote.percent() > 3 && quote.percent() < 6));
    }
}
