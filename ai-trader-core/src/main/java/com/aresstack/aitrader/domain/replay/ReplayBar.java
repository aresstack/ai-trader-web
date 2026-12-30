package com.aresstack.aitrader.domain.replay;

import java.time.LocalDate;
import java.util.Objects;

/** One trading day of a past course. {@code volume} is 0 when the source states none. */
public record ReplayBar(LocalDate day, double open, double high, double low, double close, double volume) {
    public ReplayBar {
        Objects.requireNonNull(day, "day");
        if (!(open > 0 && high > 0 && low > 0 && close > 0)) throw new IllegalArgumentException("Prices must be positive: " + day);
        high = Math.max(high, Math.max(open, close));
        low = Math.min(low, Math.min(open, close));
        volume = volume > 0 ? volume : 0;
    }
}
