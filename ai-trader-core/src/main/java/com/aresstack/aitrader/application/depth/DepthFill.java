package com.aresstack.aitrader.application.depth;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.depth.BookSide;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;
import java.util.Optional;

/**
 * What an order would meet in the order book if it took what is there right now: how many pieces, and at which average price.
 * A purchase takes from the sellers, a sale from the buyers. Orders without a limit are passed over: they have no price.
 *
 * @param filled  pieces the shown book has for this order
 * @param best    best price of the side the order meets; empty when nobody is there
 * @param average average price of the filled pieces; empty when nobody is there
 * @param last    price of the last piece
 */
public record DepthFill(OrderDraft.Side side, BigDecimal quantity, BigDecimal filled, Optional<BigDecimal> best, Optional<BigDecimal> average,
                        Optional<BigDecimal> last) {
    public DepthFill {
        Objects.requireNonNull(side, "side");
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("The quantity must be positive.");
        Objects.requireNonNull(filled, "filled");
    }

    public static DepthFill of(DepthPicture picture, OrderDraft.Side side, BigDecimal quantity) {
        BigDecimal open = quantity, paid = BigDecimal.ZERO, best = null, last = null;
        for (DepthPicture.Step step : picture.side(side == OrderDraft.Side.BUY ? BookSide.ASK : BookSide.BID)) {
            if (step.price().isEmpty()) continue;
            if (best == null) best = step.price().get();
            if (open.signum() == 0) break;
            BigDecimal taken = open.min(step.size());
            last = step.price().get();
            paid = paid.add(taken.multiply(last));
            open = open.subtract(taken);
        }
        BigDecimal filled = quantity.subtract(open);
        return new DepthFill(side, quantity, filled, Optional.ofNullable(best),
                filled.signum() == 0 ? Optional.empty() : Optional.of(paid.divide(filled, MathContext.DECIMAL64)), Optional.ofNullable(last));
    }

    public boolean complete() {
        return filled.compareTo(quantity) >= 0;
    }

    /** How much worse the average is than the best price, per piece: 0 when the first step is enough. */
    public BigDecimal worse() {
        return best.isEmpty() || average.isEmpty() ? BigDecimal.ZERO : average.get().subtract(best.get()).abs();
    }
}
