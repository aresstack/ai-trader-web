package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AccountPortfolio {
    private final BigDecimal netValue;
    private final String currency;
    private final List<AccountPosition> positions;
    public AccountPortfolio(BigDecimal netValue, List<AccountPosition> positions) {
        this(netValue, null, positions);
    }
    public AccountPortfolio(BigDecimal netValue, String currency, List<AccountPosition> positions) {
        this.netValue = netValue;
        this.currency = currency;
        this.positions = Collections.unmodifiableList(new ArrayList<AccountPosition>(positions));
    }
    public BigDecimal netValue() { return netValue; }
    public String currency() { return currency; }
    public List<AccountPosition> positions() { return positions; }
}
