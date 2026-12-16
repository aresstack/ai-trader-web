package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record Candle(Instant time, BigDecimal open, BigDecimal high,
                     BigDecimal low, BigDecimal close, BigDecimal volume) {
    public Candle(Instant time, BigDecimal open, BigDecimal high, BigDecimal low,
                  BigDecimal close, long volume) {
        this(time, open, high, low, close, BigDecimal.valueOf(volume));
    }
}
