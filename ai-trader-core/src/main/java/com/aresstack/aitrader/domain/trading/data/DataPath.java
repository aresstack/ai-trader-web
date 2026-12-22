package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.trading.Verification;

/**
 * One data path of the system and how well it is proven, for the status view and the final
 * report, e.g. "Kostenauskunft (TBMX costs)" → unverified.
 *
 * @param id     stable key, e.g. {@code quotes}, {@code bars}, {@code account-orders}, {@code broker-costs}
 * @param detail what the verdict rests on or what is missing
 */
public record DataPath(String id, String label, Verification verification, String detail) {
    public static final String QUOTES = "quotes";
    public static final String BARS = "bars";
    public static final String ACCOUNT_POSITIONS = "account-positions";
    public static final String ACCOUNT_ORDERS = "account-orders";
    public static final String BROKER_COSTS = "broker-costs";
    public static final String PRODUCT_SHEETS = "product-sheets";
    public static final String UNDERLYING_LINKS = "underlying-links";
    public static final String FX_RATES = "fx-rates";
    public static final String PRICE_GRIDS = "price-grids";
    public static final String FUNDAMENTALS = "fundamentals";
}
