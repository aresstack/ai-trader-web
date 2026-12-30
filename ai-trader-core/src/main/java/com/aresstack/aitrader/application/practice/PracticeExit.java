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
        BigDecimal entry = purchase.limit() != null ? purchase.limit() : purchase.stop() != null ? purchase.stop() : market;
        BigDecimal top = target != null ? target : entry;
        BigDecimal bottom = stop != null ? stop : entry;
        if (stop != null && stop.signum() <= 0 || target != null && target.signum() <= 0) {
            throw new OrderRejectedException("Stopp und Ziel müssen über null liegen.");
        }
        if (entry != null && (stop != null && stop.compareTo(entry) >= 0 || target != null && target.compareTo(entry) <= 0)
                || top != null && bottom != null && bottom.compareTo(top) >= 0) {
            throw new OrderRejectedException("Der Stopp muss unter dem Einstieg liegen und das Ziel darüber.");
        }
        OrderDraft.Type type = stop == null ? OrderDraft.Type.LIMIT : target == null ? OrderDraft.Type.STOP : OrderDraft.Type.OCO;
        return new PracticeOrder.Terms(purchase.listing(), OrderDraft.Side.SELL, type, purchase.quantity(), target, stop, null,
                OrderDraft.Validity.GOOD_TILL_CANCELLED, null, null);
    }
}
