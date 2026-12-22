package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * What a fee is asked for: one order or one execution of it.
 *
 * @param venue        exchange id or LiveTrading partner
 * @param issuer       issuer of the product; empty when unknown
 * @param productGroup product group as the tariff names it; empty when unknown
 * @param volume       quantity times price in the order currency
 * @param at           moment the order is placed or executed; decides which rule is in force
 * @param execution    1 for the first execution of an order, 2 for the second, …; partial-fill rules depend on it
 */
public record FeeRequest(String broker, String depotModel, String venue, String issuer, String productGroup,
                         OrderDraft.Side side, OrderDraft.Type orderType, BigDecimal quantity, Money volume,
                         Instant at, int execution) {
    public FeeRequest {
        broker = broker == null ? "" : broker;
        depotModel = depotModel == null ? "" : depotModel;
        venue = venue == null ? "" : venue;
        issuer = issuer == null ? "" : issuer;
        productGroup = productGroup == null ? "" : productGroup;
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(volume, "volume");
        Objects.requireNonNull(at, "at");
        execution = Math.max(1, execution);
    }
}
