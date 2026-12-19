package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class OrderDraftExtendedTest {
    private final Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", BigDecimal.ONE);
    private final Listing otherInstrument = new Listing(new ListingId("OTH.TST"), "OTH", "TST", "Test", "EUR", BigDecimal.ONE);

    @Test void trailingStopNeedsAPositiveOffsetAndNoPrices() {
        OrderDraft draft = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.TRAILING_STOP, BigDecimal.TEN)
                .trailingOffset(new TrailingOffset(new BigDecimal("5"), TrailingOffset.Unit.PERCENT)).build();
        assertEquals(TrailingOffset.Unit.PERCENT, draft.trailingOffset().unit());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.SELL,
                OrderDraft.Type.TRAILING_STOP, BigDecimal.TEN).build());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.SELL,
                OrderDraft.Type.TRAILING_STOP, BigDecimal.TEN).limit(BigDecimal.ONE)
                .trailingOffset(new TrailingOffset(BigDecimal.ONE, TrailingOffset.Unit.ABSOLUTE)).build());
        assertThrows(IllegalArgumentException.class, () -> new TrailingOffset(BigDecimal.ZERO, TrailingOffset.Unit.ABSOLUTE));
        assertThrows(IllegalArgumentException.class, () -> new TrailingOffset(new BigDecimal("100"), TrailingOffset.Unit.PERCENT));
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, BigDecimal.ONE).limit(BigDecimal.ONE)
                .trailingOffset(new TrailingOffset(BigDecimal.ONE, TrailingOffset.Unit.ABSOLUTE)).build());
    }

    @Test void initialTrailingStopTrailsBelowForSellAndAboveForBuy() {
        TrailingOffset percent = new TrailingOffset(new BigDecimal("10"), TrailingOffset.Unit.PERCENT);
        assertEquals(0, new BigDecimal("90").compareTo(percent.initialStop(OrderDraft.Side.SELL, new BigDecimal("100"))));
        TrailingOffset absolute = new TrailingOffset(new BigDecimal("2.5"), TrailingOffset.Unit.ABSOLUTE);
        assertEquals(0, new BigDecimal("102.5").compareTo(absolute.initialStop(OrderDraft.Side.BUY, new BigDecimal("100"))));
    }

    @Test void ocoLimitTakesProfitAndStopLimitsLoss() {
        OrderDraft sell = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.OCO, BigDecimal.ONE)
                .limit(new BigDecimal("120")).stop(new BigDecimal("90")).build();
        assertEquals(new BigDecimal("90"), sell.stop());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.SELL,
                OrderDraft.Type.OCO, BigDecimal.ONE).limit(new BigDecimal("90")).stop(new BigDecimal("120")).build());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.OCO, BigDecimal.ONE).limit(new BigDecimal("120")).stop(new BigDecimal("90")).build());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.SELL,
                OrderDraft.Type.OCO, BigDecimal.ONE).limit(new BigDecimal("120")).build());
    }

    @Test void validityAndDateMustMatch() {
        OrderDraft legacy = new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, BigDecimal.ONE,
                null, null, LocalDate.of(2027, 1, 8));
        assertEquals(OrderDraft.Validity.GOOD_TILL_DATE, legacy.validity());
        assertNull(new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, BigDecimal.ONE,
                null, null, null).validity());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ONE).validity(OrderDraft.Validity.GOOD_TILL_DATE).build());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ONE).validity(OrderDraft.Validity.GOOD_FOR_DAY)
                .validUntil(LocalDate.of(2027, 1, 8)).build());
    }

    @Test void restrictionsOnlyForImmediatelyMatchedOrders() {
        assertEquals(OrderDraft.Restriction.FILL_OR_KILL, OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, BigDecimal.ONE).limit(BigDecimal.TEN)
                .restriction(OrderDraft.Restriction.FILL_OR_KILL).build().restriction());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.STOP, BigDecimal.ONE).stop(BigDecimal.TEN)
                .restriction(OrderDraft.Restriction.IMMEDIATE_OR_CANCEL).build());
    }

    @Test void followUpIsASingleBasicOrderOnTheSameInstrument() {
        OrderDraft stopLoss = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.STOP, BigDecimal.TEN)
                .stop(new BigDecimal("9")).build();
        OrderDraft buy = OrderDraft.builder(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.TEN)
                .limit(BigDecimal.TEN).followUp(stopLoss).build();
        assertSame(stopLoss, buy.followUp());
        assertSame(stopLoss, buy.toBuilder().build().followUp());
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ONE).followUp(buy).build());
        OrderDraft oco = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.OCO, BigDecimal.ONE)
                .limit(new BigDecimal("12")).stop(new BigDecimal("9")).build();
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ONE).followUp(oco).build());
        OrderDraft foreign = OrderDraft.builder(otherInstrument, OrderDraft.Side.SELL, OrderDraft.Type.MARKET,
                BigDecimal.ONE).build();
        assertThrows(IllegalArgumentException.class, () -> OrderDraft.builder(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ONE).followUp(foreign).build());
    }
}
