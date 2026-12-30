package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderWaitingTest {
    @Test void theDistanceIsTheWayThePriceStillHasToGo() {
        assertEquals("wartet, noch 1,4 % bis zum Limit", told(Side.BUY, "98.6", null, "100"));
        assertEquals("wartet, noch 5,0 % bis zum Limit", told(Side.SELL, "105", null, "100"));
        assertEquals("wartet, noch 2,0 % bis zum Stopp", told(Side.SELL, null, "98", "100"));
        assertEquals("wartet, noch 2,0 % bis zum Stopp", told(Side.BUY, null, "102", "100"));
        assertEquals("wartet, noch 3,0 % bis zum Stopp", told(Side.SELL, "110", "97", "100"));
    }

    @Test void whatIsReachedOrUnknownHasNoDistance() {
        assertEquals("wartet, Limit erreicht", told(Side.BUY, "101", null, "100"));
        assertEquals("wartet", told(Side.BUY, "101", null, null));
        assertEquals("wartet", told(Side.BUY, null, null, "100"));
    }

    @Test void whatIsOverSaysSo() {
        assertEquals("gestrichen", OrderWaiting.sentence(order(Side.BUY, "98", null, OrderLifecycleStatus.CANCELED, "0"), BigDecimal.TEN));
        assertEquals("zum Teil ausgeführt, Rest wartet", OrderWaiting.sentence(order(Side.BUY, "98", null, OrderLifecycleStatus.ACTIVE, "4"), null));
    }

    private static String told(Side side, String limit, String stop, String price) {
        return OrderWaiting.sentence(order(side, limit, stop, OrderLifecycleStatus.ACTIVE, "0"), number(price));
    }

    private static BrokerOrder order(Side side, String limit, String stop, OrderLifecycleStatus status, String executed) {
        return new BrokerOrder("DEMO-1", "DEMO", "X", side, "limit", BigDecimal.TEN, number(limit), number(stop), "", status, OrderActionState.NONE, number(executed), List.of(), null, null);
    }

    private static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }
}
