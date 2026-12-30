package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.domain.trader.TraderProfile;

/**
 * What an idea brought, or brings so far, when it is followed with a product instead of the share.
 *
 * @param product what was held; a real product and the typical one of the same kind are told apart by {@code isin}
 * @param isin    empty for the typical product
 * @param price   what a sale of one piece brings
 * @param percent gain or loss since the purchase; buying at the ask and selling at the bid are in it, fees are not
 */
public record ProductOutcome(TraderProfile.Product product, String isin, double price, double percent) {
    public ProductOutcome {
        isin = isin == null ? "" : isin;
    }
}
