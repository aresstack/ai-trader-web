package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * Whether a product costs more than usual, and what that takes from the idea. The price of a warrant contains the
 * fluctuation people expect. After a fall they expect much; once the share has calmed down that part of the price is
 * gone, even while the share climbs to the target.
 *
 * @param level    what a buyer pays. Most products get dearer with more fluctuation, a discount certificate gets cheaper
 * @param compared the fluctuation in the price beside that of the last twelve months
 * @param usual    the yearly fluctuation {@code calm} is worked out with, as a fraction
 * @param hoped    result at the target with the fluctuation expected now, in percent of the price
 * @param calm     the same once people expect the usual one again
 */
public record ProductPrice(Level level, VolatilityComparison compared, double usual, double hoped, double calm) {
    /** Issuers take a little more than the usual fluctuation on quiet days too: the middle of what counts as a usual price. */
    private static final double USUAL_PRICE = 1.1;
    /** Below this part of the price the fluctuation hardly makes a product dear or cheap. */
    private static final double HARDLY = 0.01;
    /** Fewer points are lost among everything else that moves a product. */
    private static final double LEAST_POINTS = 3;

    public ProductPrice {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(compared, "compared");
    }

    /**
     * Empty for a product nobody asks a price for, for one that does not depend on the fluctuation, and while too little is
     * known of the past of the share.
     */
    public static Optional<ProductPrice> of(IdeaProduct product, PriceLevels levels, VolatilityProfile past) {
        if (product.typical() || !(product.volatility() > 0) || product.terms().maturity() == null) return Optional.empty();
        int days = (int) ChronoUnit.DAYS.between(product.day(), product.terms().maturity());
        return past.compare(product.volatility(), days).map(compared -> {
            double usual = compared.span().usual() * USUAL_PRICE, hoped = product.chancePercent();
            double calm = hoped + product.shift(levels.target().doubleValue(), product.until(), usual) / product.price() * 100;
            return new ProductPrice(level(product, compared, usual), compared, usual, hoped, calm);
        });
    }

    private static Level level(IdeaProduct product, VolatilityComparison compared, double usual) {
        double extra = -product.shift(product.share(), product.day(), usual) / product.price();
        return compared.level() == Level.USUAL || Math.abs(extra) < HARDLY ? Level.USUAL : extra > 0 ? Level.DEAR : Level.CHEAP;
    }

    /** Whether it is dear and the usual fluctuation would take a part of the gain one would notice. */
    public boolean fades() {
        return level == Level.DEAR && hoped - calm >= LEAST_POINTS;
    }

    /** Whether the share itself moved more than usual during the last weeks. */
    public boolean excited() {
        return compared.recent() > compared.span().usual();
    }
}
