package com.aresstack.aitrader.application.research.history;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One trading day of one listing.
 *
 * @param session the trading day at the listing's venue
 * @param volume  traded units of the day; null when the source states none
 */
public record DailyBar(LocalDate session, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal volume) {
    public DailyBar {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(close, "close");
        open = open == null ? close : open;
        high = high == null ? close.max(open) : high;
        low = low == null ? close.min(open) : low;
    }
}
