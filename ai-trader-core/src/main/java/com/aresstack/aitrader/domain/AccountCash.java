package com.aresstack.aitrader.domain;

import java.math.BigDecimal;

public final class AccountCash {
    private final String currency;
    private final BigDecimal amount;
    public AccountCash(String currency, BigDecimal amount) {
        this.currency = currency;
        this.amount = amount;
    }
    public String currency() { return currency; }
    public BigDecimal amount() { return amount; }
}
