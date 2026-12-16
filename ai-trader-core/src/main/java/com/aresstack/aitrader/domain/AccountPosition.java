package com.aresstack.aitrader.domain;

import java.math.BigDecimal;

public final class AccountPosition {
    private final String instrumentId;
    private final BigDecimal quantity;
    private final BigDecimal averageCost;
    private final BigDecimal netValue;
    public AccountPosition(String instrumentId, BigDecimal quantity, BigDecimal averageCost, BigDecimal netValue) {
        this.instrumentId = instrumentId;
        this.quantity = quantity;
        this.averageCost = averageCost;
        this.netValue = netValue;
    }
    public String instrumentId() { return instrumentId; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal averageCost() { return averageCost; }
    public BigDecimal netValue() { return netValue; }
}
