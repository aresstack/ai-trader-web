package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class OrderDraftTest {
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "", "EUR", null);

    @Test void validatesRequiredValuesWithoutAssumingPricesMustBePositive() {
        OrderDraft draft = new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT,
                new BigDecimal("0.5"), new BigDecimal("-1"), null, null);
        assertEquals(new BigDecimal("-1"), draft.limit());
        assertThrows(IllegalArgumentException.class, () -> new OrderDraft(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, BigDecimal.ONE, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new OrderDraft(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.STOP, BigDecimal.ONE, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new OrderDraft(listing, OrderDraft.Side.BUY,
                OrderDraft.Type.MARKET, BigDecimal.ZERO, null, null, null));
    }
}
