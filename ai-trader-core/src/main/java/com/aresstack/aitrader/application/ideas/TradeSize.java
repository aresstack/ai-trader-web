package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Optional;

/** How many pieces an idea allows, so that no more is lost at the stop than the user is ready to lose. */
public final class TradeSize {
    private TradeSize() {
    }

    /**
     * Pieces of the share itself.
     *
     * @param euros euros for one unit of the share's currency; {@code null} when unknown
     * @param costs fees of purchase and sale; {@code null} when unknown
     */
    public static Optional<PositionSize> share(TraderProfile profile, PriceLevels levels, Double euros, Money costs) {
        if (euros == null || euros <= 0) return Optional.empty();
        return Optional.of(PositionSize.of(profile, levels.entry(), levels.stop(), BigDecimal.valueOf(euros), costs));
    }

    /** Pieces of a warrant, knock-out or certificate; empty when its price in euros is not known. */
    public static Optional<PositionSize> product(TraderProfile profile, IdeaProduct product, Money costs) {
        if (!TraderProfile.CURRENCY.equals(product.currency()) || product.atStop() >= product.price()) return Optional.empty();
        return Optional.of(PositionSize.of(profile, BigDecimal.valueOf(product.price()), BigDecimal.valueOf(product.atStop()), BigDecimal.ONE, costs));
    }
}
