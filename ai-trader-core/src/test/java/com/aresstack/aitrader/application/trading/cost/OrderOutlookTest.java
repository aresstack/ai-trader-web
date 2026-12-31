package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static com.aresstack.aitrader.domain.OrderDraft.Type.*;
import static org.junit.jupiter.api.Assertions.*;

/** What comes of an order after both fees. Invented prices. */
class OrderOutlookTest {
    private static final OrderOutlook.Charges TEN_EUROS = charges(value -> d("10"));
    private static final OrderOutlook.Charges FREE_FROM_1000 = charges(value -> value.compareTo(d("1000")) >= 0 ? BigDecimal.ZERO : d("3.90"));
    /** 4.90 and a quarter of a percent, at least 9.90. */
    private static final OrderOutlook.Charges USUAL = charges(value -> d("4.90").add(value.multiply(d("0.0025"))).max(d("9.90")).setScale(2, RoundingMode.HALF_UP));
    private static final Listing VENUE = new Listing(new ListingId("DEMO@STU"), "DEMO", "STU", "Demo-Börse", "EUR", BigDecimal.ONE);

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static OrderOutlook.Charges charges(UnaryOperator<BigDecimal> fee) {
        return (side, type, quantity, price) -> {
            BigDecimal value = quantity.multiply(price).setScale(2, RoundingMode.HALF_UP);
            return Optional.of(new OrderOutlook.Charge(value, fee.apply(value)));
        };
    }

    private static void same(String expected, BigDecimal actual) {
        assertNotNull(actual, "nothing instead of " + expected);
        assertEquals(0, d(expected).compareTo(actual), expected + " but " + actual);
    }

    private static OrderDraft.Builder sale(OrderDraft.Type type) {
        return OrderDraft.builder(VENUE, OrderDraft.Side.SELL, type, d("100"));
    }

    @Test void aPurchasePaysBothFeesAtItsTargetAndAtItsStop() {
        OrderOutlook both = OrderOutlook.purchase(MARKET, d("100"), d("10"), d("12"), d("9"), TEN_EUROS);
        same("180", both.atTarget());
        same("-120", both.atStop());
        assertNull(both.sold());
        OrderOutlook target = OrderOutlook.purchase(MARKET, d("100"), d("10"), d("12"), null, TEN_EUROS);
        same("180", target.atTarget());
        assertNull(target.atStop());
        assertEquals(OrderOutlook.UNKNOWN, OrderOutlook.purchase(MARKET, d("100"), null, d("12"), d("9"), TEN_EUROS));
        assertEquals(OrderOutlook.UNKNOWN, OrderOutlook.purchase(MARKET, d("100"), d("10"), d("12"), d("9"), (side, type, quantity, price) -> Optional.empty()));
    }

    @Test void thePriceThatBringsBackEverythingCountsTheFeeOfTheSale() {
        OrderOutlook fixed = OrderOutlook.purchase(MARKET, d("100"), d("10"), null, null, TEN_EUROS);
        same("10.20", fixed.even());
        same("2.0", fixed.evenPercent());
        // 5,000 + 17.40, and the sale at 50.35 costs 17.49.
        OrderOutlook usual = OrderOutlook.purchase(MARKET, d("100"), d("50"), null, null, USUAL);
        same("50.35", usual.even());
        same("0.7", usual.evenPercent());
        // Without a fee the purchase price is enough, and a penny price moves in tenths of a cent.
        same("20", OrderOutlook.purchase(MARKET, d("100"), d("20"), null, null, FREE_FROM_1000).even());
        same("0.022", OrderOutlook.purchase(MARKET, d("10000"), d("0.02"), null, null, TEN_EUROS).even());
    }

    @Test void aSaleThatBecomesFreeOnTheWayPaysFromThereOn() {
        OrderOutlook outlook = OrderOutlook.purchase(MARKET, d("100"), d("9.95"), null, null, FREE_FROM_1000);
        same("10", outlook.even());
    }

    @Test void aSaleIsComparedWithWhatItsPiecesHaveCost() {
        same("-20", OrderOutlook.sale(sale(MARKET).build(), d("1010"), d("10"), TEN_EUROS).sold());
        same("180", OrderOutlook.sale(sale(LIMIT).limit(d("12")).build(), d("1010"), d("10"), TEN_EUROS).sold());
        // Whoever would sell for less gets the present price all the same.
        same("-20", OrderOutlook.sale(sale(LIMIT).limit(d("9")).build(), d("1010"), d("10"), TEN_EUROS).sold());
        same("-120", OrderOutlook.sale(sale(STOP).stop(d("9")).build(), d("1010"), d("10"), TEN_EUROS).atStop());
        OrderOutlook either = OrderOutlook.sale(sale(OCO).limit(d("12")).stop(d("9")).build(), d("1010"), d("10"), TEN_EUROS);
        same("180", either.atTarget());
        same("-120", either.atStop());
        assertNull(either.sold());
        assertEquals(OrderOutlook.UNKNOWN, OrderOutlook.sale(sale(TRAILING_STOP).trailingOffset(new TrailingOffset(d("5"), TrailingOffset.Unit.PERCENT)).build(),
                d("1010"), d("10"), TEN_EUROS));
        assertEquals(OrderOutlook.UNKNOWN, OrderOutlook.sale(sale(MARKET).build(), null, d("10"), TEN_EUROS));
    }

    @Test void thePiecesForAnAllowedLossPayTheirFeesOutOfIt() {
        // Each piece loses 2 euros, and both orders cost 3.90.
        same("46", OrderOutlook.losing(d("100"), MARKET, d("20"), d("18"), FREE_FROM_1000).orElseThrow());
        // Large enough to be free, all of it goes into the pieces.
        same("100", OrderOutlook.losing(d("200"), MARKET, d("20"), d("18"), FREE_FROM_1000).orElseThrow());
        same("0", OrderOutlook.losing(d("5"), MARKET, d("20"), d("18"), FREE_FROM_1000).orElseThrow());
        // A tenth of a cent per piece is not lost to the rounding of cents: 90 euros are left for it, and what does not make a cent.
        same("90004", OrderOutlook.losing(d("110"), MARKET, d("0.021"), d("0.020"), TEN_EUROS).orElseThrow());
        assertTrue(OrderOutlook.losing(d("100"), MARKET, d("20"), d("20"), TEN_EUROS).isEmpty());
        assertTrue(OrderOutlook.losing(d("100"), MARKET, null, d("18"), TEN_EUROS).isEmpty());
        same("49", OrderOutlook.worth(d("999"), MARKET, d("20"), TEN_EUROS).orElseThrow());
    }
}
