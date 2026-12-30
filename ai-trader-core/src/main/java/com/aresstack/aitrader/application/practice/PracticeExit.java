package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeOrder;

import java.math.BigDecimal;

/**
 * Where the pieces of a purchase are to be sold again: at the stop when it goes wrong, at the
 * target when it goes well. Either may be {@code null}. With both, the sale that comes first
 * ends the other one.
 */
public record PracticeExit(BigDecimal stop, BigDecimal target) {
    public boolean empty() {
        return stop == null && target == null;
    }

    /**
     * The sell order that waits for the purchase.
     *
     * @param market the present price, to compare with when the purchase names no price itself
     * @return {@code null} when neither stop nor target is given
     * @throws OrderRejectedException when stop and target lie on the wrong side
     */
    PracticeOrder.Terms selling(PracticeOrder.Terms purchase, BigDecimal market) {
        if (empty()) return null;
        if (purchase.side() != OrderDraft.Side.BUY) throw new OrderRejectedException("Stopp und Ziel gehören zu einem Kauf.");
        if (stop != null && stop.signum() <= 0 || target != null && target.signum() <= 0) {
            throw new OrderRejectedException("Stopp und Ziel müssen über null liegen.");
        }
        around(purchase, market);
        OrderDraft.Type type = stop == null ? OrderDraft.Type.LIMIT : target == null ? OrderDraft.Type.STOP : OrderDraft.Type.OCO;
        return new PracticeOrder.Terms(purchase.listing(), OrderDraft.Side.SELL, type, purchase.quantity(), target, stop, null,
                OrderDraft.Validity.GOOD_TILL_CANCELLED, null, null);
    }

    /** Stop and target a waiting sale stands for; the limit behind a stop is no target. */
    static PracticeExit of(PracticeOrder.Terms sale) {
        return switch (sale.type()) {
            case LIMIT -> new PracticeExit(null, sale.limit());
            case STOP, STOP_LIMIT -> new PracticeExit(sale.stop(), null);
            case OCO -> new PracticeExit(sale.stop(), sale.limit());
            case MARKET, TRAILING_STOP -> new PracticeExit(null, null);
        };
    }

    /**
     * Refuse a stop above the price the pieces are bought at, or a target below it: such a sale would go off
     * together with the purchase.
     *
     * @param market the present price; {@code null} when none is known
     */
    void around(PracticeOrder.Terms purchase, BigDecimal market) {
        BigDecimal entry = entry(purchase, market);
        if (stop != null && entry != null && stop.compareTo(entry) >= 0) throw new OrderRejectedException("Der Stopp muss unter dem Einstieg liegen.");
        if (target != null && entry != null && target.compareTo(entry) <= 0) throw new OrderRejectedException("Das Ziel muss über dem Einstieg liegen.");
        if (stop != null && target != null && stop.compareTo(target) >= 0) throw new OrderRejectedException("Der Stopp muss unter dem Ziel liegen.");
    }

    /** What the pieces will probably cost: a limit above the present price is not used up, a stop below it goes off at once. */
    private static BigDecimal entry(PracticeOrder.Terms purchase, BigDecimal market) {
        return switch (purchase.type()) {
            case LIMIT, OCO -> market == null ? purchase.limit() : purchase.limit().min(market);
            case STOP -> market == null ? purchase.stop() : purchase.stop().max(market);
            case STOP_LIMIT -> purchase.limit();
            case MARKET, TRAILING_STOP -> market;
        };
    }
}
