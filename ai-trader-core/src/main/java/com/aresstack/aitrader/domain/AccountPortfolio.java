package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AccountPortfolio {
    private final BigDecimal netValue;
    private final List<AccountPosition> positions;
    public AccountPortfolio(BigDecimal netValue, List<AccountPosition> positions) {
        this.netValue = netValue;
        this.positions = Collections.unmodifiableList(new ArrayList<AccountPosition>(positions));
    }
    public BigDecimal netValue() { return netValue; }
    public List<AccountPosition> positions() { return positions; }
}
