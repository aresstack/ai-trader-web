package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the user entered for an exit preview: the position, sales already executed, sales planned
 * at a limit, and the personal planning rules. Everything is optional except the position; a
 * part that is {@code null} is simply not planned.
 *
 * @param quantity          pieces bought
 * @param entryPrice        purchase price per piece
 * @param purchaseCosts     purchase costs counted once; {@code null} for none
 * @param manualPosition    whether the user typed the position instead of taking it from the account
 * @param stressPrice       price to value the remainder at
 * @param manualBid         bid typed by the user; {@code null} to use the quote
 * @param personalThreshold the user's own volume rule, e.g. 1,000
 * @param netTarget         wanted net result in the position's currency
 */
public record ExitPlanInput(BigDecimal quantity, BigDecimal entryPrice, BigDecimal purchaseCosts, boolean manualPosition,
                            List<Sale> executed, List<Sale> planned, BigDecimal stressPrice, BigDecimal manualBid,
                            BigDecimal personalThreshold, VolumeOperator personalOperator, BigDecimal safetyBuffer,
                            BigDecimal netTarget) {
    /** One sale by quantity and price. */
    public record Sale(BigDecimal quantity, BigDecimal price, OrderIntent intent) {
        public Sale {
            intent = intent == null ? OrderIntent.PARTIAL_PROFIT : intent;
        }

        boolean complete() {
            return quantity != null && quantity.signum() > 0 && price != null && price.signum() > 0;
        }
    }

    public ExitPlanInput {
        executed = executed == null ? List.of() : List.copyOf(executed);
        planned = planned == null ? List.of() : List.copyOf(planned);
        personalOperator = personalOperator == null ? VolumeOperator.GT : personalOperator;
    }

    public static ExitPlanInput empty() {
        return new ExitPlanInput(null, null, null, true, List.of(), List.of(), null, null, null, VolumeOperator.GT, null, null);
    }

    /** Whether a position is stated at all; without one nothing can be priced. */
    public boolean hasPosition() {
        return quantity != null && quantity.signum() > 0 && entryPrice != null && entryPrice.signum() > 0;
    }
}
