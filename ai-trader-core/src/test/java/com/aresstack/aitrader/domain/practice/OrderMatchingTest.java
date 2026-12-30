package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static com.aresstack.aitrader.domain.OrderDraft.Side.BUY;
import static com.aresstack.aitrader.domain.OrderDraft.Side.SELL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderMatchingTest {
    private static BigDecimal d(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static OrderConditions order(OrderDraft.Side side, OrderDraft.Type type, String limit, String stop) {
        return new OrderConditions(side, type, d(limit), d(stop), null, null, false);
    }

    private static OrderConditions trailing(OrderDraft.Side side, String amount, TrailingOffset.Unit unit) {
        return new OrderConditions(side, OrderDraft.Type.TRAILING_STOP, null, null, new TrailingOffset(d(amount), unit), null, false);
    }

    private static Candle candle(String open, String high, String low, String close) {
        return new Candle(Instant.parse("2026-03-02T10:00:00Z"), d(open), d(high), d(low), d(close), 100);
    }

    private static void fills(String price, OrderMatching.Result result) {
        assertTrue(result.filled(), "should be executed");
        assertEquals(0, d(price).compareTo(result.price().orElseThrow()), "price " + result.price().orElseThrow());
    }

    private static void waits(OrderMatching.Result result) {
        assertFalse(result.filled(), () -> "should wait, but was executed at " + result.price().orElseThrow());
    }

    // ── Running quotes ──────────────────────────────────────────

    @Test void aMarketOrderPaysTheAskAndReceivesTheBid() {
        fills("101", OrderMatching.onQuote(order(BUY, OrderDraft.Type.MARKET, null, null), d("99"), d("101")));
        fills("99", OrderMatching.onQuote(order(SELL, OrderDraft.Type.MARKET, null, null), d("99"), d("101")));
    }

    @Test void withoutTheNeededSideTheOrderWaits() {
        waits(OrderMatching.onQuote(order(BUY, OrderDraft.Type.MARKET, null, null), d("99"), null));
        waits(OrderMatching.onQuote(order(SELL, OrderDraft.Type.MARKET, null, null), BigDecimal.ZERO, d("101")));
    }

    @Test void aLimitWaitsForItsPriceAndGetsTheBetterOne() {
        OrderConditions buy = order(BUY, OrderDraft.Type.LIMIT, "100", null);
        waits(OrderMatching.onQuote(buy, d("99"), d("100.01")));
        fills("100", OrderMatching.onQuote(buy, d("99"), d("100")));
        fills("98", OrderMatching.onQuote(buy, d("97"), d("98")));
        OrderConditions sell = order(SELL, OrderDraft.Type.LIMIT, "100", null);
        waits(OrderMatching.onQuote(sell, d("99.99"), d("101")));
        fills("102", OrderMatching.onQuote(sell, d("102"), d("103")));
    }

    @Test void aStopIsExecutedAtTheMarketOnceReached() {
        OrderConditions sell = order(SELL, OrderDraft.Type.STOP, null, "95");
        waits(OrderMatching.onQuote(sell, d("95.01"), d("96")));
        fills("93", OrderMatching.onQuote(sell, d("93"), d("94")));
        OrderConditions buy = order(BUY, OrderDraft.Type.STOP, null, "105");
        waits(OrderMatching.onQuote(buy, d("103"), d("104.99")));
        fills("106", OrderMatching.onQuote(buy, d("105"), d("106")));
    }

    @Test void aStopLimitRemembersItsTriggerAndThenActsAsALimit() {
        OrderConditions sell = order(SELL, OrderDraft.Type.STOP_LIMIT, "94", "95");
        OrderMatching.Result gapped = OrderMatching.onQuote(sell, d("92"), d("93"));
        waits(gapped);
        assertTrue(gapped.conditions().triggered());
        // Back above the stop: the order stays triggered and sells within its limit.
        fills("94.5", OrderMatching.onQuote(gapped.conditions(), d("94.5"), d("95")));
        fills("94.8", OrderMatching.onQuote(sell, d("94.8"), d("95")));
    }

    @Test void aTrailingStopFollowsTheBestPriceAndNeverMovesBack() {
        OrderConditions sell = trailing(SELL, "5", TrailingOffset.Unit.ABSOLUTE);
        OrderMatching.Result first = OrderMatching.onQuote(sell, d("100"), d("101"));
        waits(first);
        assertEquals(0, d("95").compareTo(first.conditions().trailingStop()));
        OrderMatching.Result higher = OrderMatching.onQuote(first.conditions(), d("110"), d("111"));
        assertEquals(0, d("105").compareTo(higher.conditions().trailingStop()));
        OrderMatching.Result back = OrderMatching.onQuote(higher.conditions(), d("106"), d("107"));
        waits(back);
        assertEquals(0, d("105").compareTo(back.conditions().trailingStop()));
        fills("104.5", OrderMatching.onQuote(back.conditions(), d("104.5"), d("105")));
        OrderMatching.Result buy = OrderMatching.onQuote(trailing(BUY, "10", TrailingOffset.Unit.PERCENT), d("99"), d("100"));
        assertEquals(0, d("110").compareTo(buy.conditions().trailingStop()));
        fills("112", OrderMatching.onQuote(buy.conditions(), d("111"), d("112")));
    }

    @Test void oneCancelsOtherTakesWhicheverComesFirst() {
        OrderConditions sell = order(SELL, OrderDraft.Type.OCO, "110", "90");
        waits(OrderMatching.onQuote(sell, d("100"), d("101")));
        OrderMatching.Result profit = OrderMatching.onQuote(sell, d("111"), d("112"));
        fills("111", profit);
        assertEquals(OrderMatching.Cause.LIMIT, profit.cause().orElseThrow());
        OrderMatching.Result loss = OrderMatching.onQuote(sell, d("89"), d("90"));
        fills("89", loss);
        assertEquals(OrderMatching.Cause.STOP, loss.cause().orElseThrow());
    }

    // ── Candles ─────────────────────────────────────────────────

    @Test void aGapFillsAtTheOpeningPrice() {
        fills("96", OrderMatching.onCandle(order(BUY, OrderDraft.Type.LIMIT, "100", null), candle("96", "99", "95", "98")));
        fills("88", OrderMatching.onCandle(order(SELL, OrderDraft.Type.STOP, null, "95"), candle("88", "90", "85", "89")));
        fills("108", OrderMatching.onCandle(order(BUY, OrderDraft.Type.STOP, null, "105"), candle("108", "109", "104", "106")));
        fills("101", OrderMatching.onCandle(order(BUY, OrderDraft.Type.MARKET, null, null), candle("101", "103", "99", "102")));
    }

    @Test void insideACandleTheOrdersOwnPriceCounts() {
        fills("100", OrderMatching.onCandle(order(BUY, OrderDraft.Type.LIMIT, "100", null), candle("104", "105", "99", "103")));
        waits(OrderMatching.onCandle(order(BUY, OrderDraft.Type.LIMIT, "100", null), candle("104", "105", "100.5", "103")));
        fills("95", OrderMatching.onCandle(order(SELL, OrderDraft.Type.STOP, null, "95"), candle("99", "100", "94", "98")));
    }

    @Test void whenOneCandleReachesBothSidesTheLossCounts() {
        OrderConditions sell = order(SELL, OrderDraft.Type.OCO, "110", "90");
        fills("90", OrderMatching.onCandle(sell, candle("100", "111", "89", "105")));
        fills("110", OrderMatching.onCandle(sell, candle("100", "111", "91", "105")));
        // Opening beyond the limit: the profit came first for certain.
        fills("112", OrderMatching.onCandle(sell, candle("112", "113", "89", "95")));
    }

    @Test void aStopLimitTriggeredInsideACandleSellsAtItsStopOrWaitsForTheNextCandle() {
        fills("95", OrderMatching.onCandle(order(SELL, OrderDraft.Type.STOP_LIMIT, "94", "95"), candle("99", "100", "93", "96")));
        OrderMatching.Result unknown = OrderMatching.onCandle(order(SELL, OrderDraft.Type.STOP_LIMIT, "97", "95"), candle("99", "100", "93", "96"));
        waits(unknown);
        assertTrue(unknown.conditions().triggered());
        fills("97", OrderMatching.onCandle(unknown.conditions(), candle("96", "98", "95", "97")));
    }

    @Test void aTrailingStopInACandleIsOnlyExecutedWhereTheOrderOfPricesIsCertain() {
        OrderConditions sell = trailing(SELL, "5", TrailingOffset.Unit.ABSOLUTE).trailedTo(d("95"));
        // High 110 moves the stop to 105; the low of 100 may have come before the high, but the close is above.
        OrderMatching.Result open = OrderMatching.onCandle(sell, candle("100", "110", "100", "108"));
        waits(open);
        assertEquals(0, d("105").compareTo(open.conditions().trailingStop()));
        // Here the close lies below the moved stop, so it was crossed after the high.
        fills("105", OrderMatching.onCandle(sell, candle("100", "110", "100", "103")));
        fills("95", OrderMatching.onCandle(sell, candle("100", "110", "94", "108")));
    }
}
