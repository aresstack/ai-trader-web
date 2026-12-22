package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Everything an exit preview needs. The caller states the legs it wants priced; the planner adds
 * nothing on its own.
 *
 * @param lots              open FIFO lots of the position, oldest first, purchase costs included
 * @param executed          sales already executed, with their prices
 * @param planned           sales planned or working, each at its limit
 * @param stressPrice       price to value the remainder at; {@code null} for none
 * @param bid               executable bid for the remainder
 * @param personalThreshold the user's own planning threshold; {@code null} for none
 * @param personalOperator  how the volume compares with it, independent of the tariff's operator
 * @param safetyBuffer      voluntary extra volume above the threshold, shown separately; {@code null} for none
 * @param netTarget         wanted net result of the first sale or of the whole exit; {@code null} for none
 * @param venue             exchange id or LiveTrading partner the sales go through
 * @param at                moment the tariff is evaluated for
 */
public record SalePlanRequest(Listing listing, String issuer, String productGroup, List<FifoLots.Lot> lots,
                              List<Leg> executed, List<Leg> planned, BigDecimal stressPrice, Sourced<BigDecimal> bid,
                              BigDecimal personalThreshold, VolumeOperator personalOperator, BigDecimal safetyBuffer,
                              Money netTarget, String venue, PriceGrid grid, Instant at) {
    /** One sale by quantity and price. */
    public record Leg(BigDecimal quantity, BigDecimal price, OrderIntent intent) {
        public Leg {
            if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive.");
            if (price == null || price.signum() <= 0) throw new IllegalArgumentException("Price must be positive.");
            intent = intent == null ? OrderIntent.MANUAL_EXIT : intent;
        }
    }

    public SalePlanRequest {
        Objects.requireNonNull(listing, "listing");
        issuer = issuer == null ? "" : issuer;
        productGroup = productGroup == null ? "" : productGroup;
        lots = lots == null ? List.of() : List.copyOf(lots);
        executed = executed == null ? List.of() : List.copyOf(executed);
        planned = planned == null ? List.of() : List.copyOf(planned);
        bid = bid == null ? Sourced.unavailable("", "Kein Geldkurs.") : bid;
        venue = venue == null || venue.isBlank() ? listing.exchangeId() : venue;
        grid = grid == null ? PriceGrid.unknown() : grid;
        Objects.requireNonNull(at, "at");
        if (personalThreshold != null && personalOperator == null) personalOperator = VolumeOperator.GT;
    }
}
