package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Objects;

public final class PortfolioPosition {
    private final String instrumentId;
    private final BigDecimal quantity;
    private final BigDecimal averageCost;
    private final BigDecimal marketPrice;
    private final BigDecimal priceFactor;
    private final String currency;
    private final BigDecimal conversionToBase;

    public PortfolioPosition(String instrumentId, BigDecimal quantity, BigDecimal averageCost,
                             BigDecimal marketPrice, BigDecimal priceFactor, String currency,
                             BigDecimal conversionToBase) {
        this.instrumentId = Objects.requireNonNull(instrumentId, "instrumentId");
        this.quantity = Objects.requireNonNull(quantity, "quantity");
        this.averageCost = averageCost;
        this.marketPrice = marketPrice;
        this.priceFactor = priceFactor;
        this.currency = currency;
        this.conversionToBase = conversionToBase;
    }

    public String instrumentId() { return instrumentId; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal averageCost() { return averageCost; }
    public BigDecimal marketPrice() { return marketPrice; }
    public BigDecimal priceFactor() { return priceFactor; }
    public String currency() { return currency; }
    public BigDecimal conversionToBase() { return conversionToBase; }
}
