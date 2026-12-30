package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How much an order is about while nobody has said it, with invented amounts. */
class UsualOrderTest {
    private static final Money STAKE = Money.eur("1500");
    private static final Optional<BigDecimal> HELD = Optional.of(new BigDecimal(200));
    private static final Optional<OrderAmount> TYPED = Optional.of(OrderAmount.money(new BigDecimal(800)));

    @Test void aSaleIsAboutWhatLiesInTheDepot() {
        UsualOrder sale = UsualOrder.of(Side.SELL, HELD, TYPED, STAKE);
        assertEquals(OrderAmount.pieces(new BigDecimal(200)), sale.amount());
        assertEquals("so viel hat der Nutzer im Depot", sale.why());
    }

    @Test void aPurchaseIsAboutWhatWasTypedLastAndElseAboutTheUsualStake() {
        assertEquals(TYPED.get(), UsualOrder.of(Side.BUY, HELD, TYPED, STAKE).amount());
        UsualOrder first = UsualOrder.of(Side.BUY, HELD, Optional.empty(), STAKE);
        assertEquals(OrderAmount.money(new BigDecimal(1500)), first.amount());
        assertEquals("so viel setzt der Nutzer üblicherweise ein", first.why());
    }

    @Test void whoHoldsNothingSellsAsMuchAsHeWouldBuy() {
        assertEquals(TYPED.get(), UsualOrder.of(Side.SELL, Optional.empty(), TYPED, STAKE).amount());
        assertEquals(OrderAmount.money(new BigDecimal(1500)), UsualOrder.of(Side.SELL, Optional.empty(), Optional.empty(), STAKE).amount());
    }
}
