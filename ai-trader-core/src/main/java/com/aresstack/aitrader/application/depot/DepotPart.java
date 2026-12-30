package com.aresstack.aitrader.application.depot;

import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.statistics.MarketBeta;

import java.time.LocalDate;

/**
 * One holding as the risk of a depot sees it: a warrant is about the share behind it, and so are its industry and its beta.
 *
 * @param name      what the user calls the holding
 * @param behind    name of the share, index or currency that moves it; for a share its own
 * @param behindKey tells the same behind apart, e.g. its ISIN
 * @param kind      what it is, in the plural, e.g. "Aktien"
 * @param leveraged whether it can end worthless although what is behind it still has a value
 * @param industry  empty when not known
 * @param currency  in which what is behind it is quoted
 * @param value     in money of the depot; null when not known
 * @param gained    what the day brought; null when not known
 * @param profit    since the purchase; null when not known
 * @param lastDay   null for a holding without one
 * @param beta      of what is behind it; null when it cannot be measured
 * @param index     whether what is behind it is an index
 * @param situation how a product stands; null for a share, and as long as it is not known
 */
public record DepotPart(String name, String behind, String behindKey, String kind, boolean leveraged, String industry, String currency, Double value,
                        Double gained, Double profit, LocalDate lastDay, MarketBeta beta, boolean index, ProductSituation situation) {
    /** Whether it is a share or a fund itself. */
    public boolean plain() {
        return situation == null && lastDay == null && !leveraged;
    }
}
