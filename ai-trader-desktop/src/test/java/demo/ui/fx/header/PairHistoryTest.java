package demo.ui.fx.header;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The course of the exchange rate and its change come from delivered prices only. Prices are invented. */
class PairHistoryTest {
    /** A Tuesday in winter: 17:00 in New York is 22:00 UTC. */
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final java.time.Duration STEP = java.time.Duration.ofMinutes(15);

    @Test void theChangeIsMeasuredAgainstTheCandleThatEndsWithTheMarketDay() {
        List<Candle> candles = new ArrayList<>();
        candles.add(candle("2026-12-28T10:00:00Z", "1.0500"));
        candles.add(candle("2026-12-28T21:45:00Z", "1.0600"));
        // This candle begins when the day ends, so it is the first of the new day, not the close of the old one.
        candles.add(candle("2026-12-28T22:00:00Z", "1.0800"));
        candles.add(candle("2026-12-29T11:30:00Z", "1.0700"));

        PairHistory.Course course = PairHistory.of(candles, STEP, Optional.of(new BigDecimal("1.0706")), NOW, Optional.empty(), NOW);

        assertEquals(1.06, course.close().getAsDouble(), 1e-9);
        assertEquals(Instant.parse("2026-12-28T22:00:00Z"), course.closeAt());
        assertEquals(1.0, course.change().getAsDouble(), 1e-6);
        assertEquals(1, course.direction());
        assertEquals(4, course.points().size(), "the candle more than 24 hours back is not drawn, the running price is");
        assertEquals(Instant.parse("2026-12-28T22:00:00Z"), course.points().get(0).time(), "a close stands at the end of its interval");
        assertEquals(1.0706, course.points().get(3).price(), 1e-9);
        assertEquals((1.06 + 1.08 + 1.07 + 1.0706) / 4, course.average(), 1e-9);
        assertEquals(1.08, course.high(), 1e-9);
        assertEquals(1.06, course.low(), 1e-9);
    }

    @Test void aStandingPriceOnTheWeekendKeepsTheCourseOfTheLastTradingDay() {
        Instant sunday = Instant.parse("2027-01-03T12:00:00Z");
        List<Candle> candles = List.of(candle("2026-12-31T21:45:00Z", "1.0600"), candle("2027-01-01T10:00:00Z", "1.0610"),
                candle("2027-01-01T21:45:00Z", "1.0653"));

        // The quote still carries Friday's last price; once without a time, once with Friday's.
        PairHistory.Course untimed = PairHistory.of(candles, STEP, Optional.of(new BigDecimal("1.0653")), null, Optional.empty(), sunday);
        PairHistory.Course timed = PairHistory.of(candles, STEP, Optional.of(new BigDecimal("1.0653")), Instant.parse("2027-01-01T21:59:00Z"),
                Optional.empty(), sunday);

        for (PairHistory.Course course : List.of(untimed, timed)) {
            assertTrue(course.drawable(), "Friday's course stays in sight");
            assertEquals(3, course.points().size());
            assertEquals(Instant.parse("2026-12-31T22:00:00Z"), course.closeAt());
            assertEquals(0.5, course.change().getAsDouble(), 1e-6);
        }
    }

    @Test void theBrokersOwnCloseComesFirst() {
        PairHistory.Course course = PairHistory.of(List.of(candle("2026-12-28T21:45:00Z", "1.0600"), candle("2026-12-29T11:45:00Z", "1.0700")),
                STEP, Optional.empty(), null, Optional.of(new BigDecimal("1.0800")), NOW);

        assertEquals(1.08, course.close().getAsDouble(), 1e-9);
        assertNull(course.closeAt());
        assertEquals(-1, course.direction());
    }

    @Test void onAWeekendTheLastTradingDayCounts() {
        Instant sunday = Instant.parse("2027-01-03T12:00:00Z");
        List<Candle> candles = List.of(candle("2026-12-31T21:45:00Z", "1.0600"), candle("2027-01-01T10:00:00Z", "1.0610"),
                candle("2027-01-01T21:45:00Z", "1.0653"));

        PairHistory.Course course = PairHistory.of(candles, STEP, Optional.empty(), null, Optional.empty(), sunday);

        assertEquals(Instant.parse("2026-12-31T22:00:00Z"), course.closeAt(), "Thursday's end, the day before the last trading day");
        assertEquals(0.5, course.change().getAsDouble(), 1e-6);
        assertEquals(3, course.points().size(), "the 24 hours end at the last delivered price");
    }

    @Test void withoutPricesThereIsNoCourseAndWithoutACloseNoChange() {
        PairHistory.Course nothing = PairHistory.of(List.of(), STEP, Optional.empty(), null, Optional.empty(), NOW);
        PairHistory.Course young = PairHistory.of(List.of(candle("2026-12-29T11:00:00Z", "1.0700"), candle("2026-12-29T11:45:00Z", "1.0700")),
                STEP, Optional.empty(), null, Optional.empty(), NOW);

        assertFalse(nothing.drawable());
        assertEquals(2, nothing.direction());
        assertTrue(young.drawable());
        assertTrue(young.change().isEmpty(), "no price near the day's end, so no guessed close");
    }

    @Test void aChangeThatRoundsToNothingIsFlat() {
        PairHistory.Course course = PairHistory.of(List.of(candle("2026-12-29T11:45:00Z", "1.07004")), STEP, Optional.empty(), null,
                Optional.of(new BigDecimal("1.0700")), NOW);
        assertEquals(0, course.direction());
    }

    @Test void theDemoMarketGivesACourseForItsCurrencyPair() {
        // A Tuesday noon in the demo world: its history and quote must be enough for the picture.
        var clock = java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC);
        var market = new com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket(clock);
        var listing = com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket.EURUSD_LISTING;
        var history = market.load(listing, com.aresstack.aitrader.domain.HistoryRequest.from(NOW.minus(java.time.Duration.ofDays(4)),
                java.time.ZoneId.systemDefault(), com.aresstack.aitrader.domain.AggregationPeriod.FIFTEEN_MINUTES));
        var quote = market.load(listing);

        PairHistory.Course course = PairHistory.of(history.candles(), STEP, MarketFacts.value(quote), MarketFacts.valueAt(quote), quote.previousClose(), NOW);

        assertTrue(course.drawable(), history.candles().size() + " candles");
        assertTrue(course.change().isPresent(), "the demo states a close of the day before");
    }

    private static Candle candle(String time, String close) {
        BigDecimal price = new BigDecimal(close);
        return new Candle(Instant.parse(time), price, price, price, price, 0L);
    }
}
