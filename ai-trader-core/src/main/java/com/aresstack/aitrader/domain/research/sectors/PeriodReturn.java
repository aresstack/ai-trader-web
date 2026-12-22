package com.aresstack.aitrader.domain.research.sectors;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A return over one time window as the source reported it.
 *
 * @param percent  return in percent, e.g. {@code -4.0} for a loss of four percent
 * @param session  trading day the window ends on, null when the source gave none
 * @param from     first day of the window, null when the source gave none (for one trading day the session itself)
 * @param basis    what the return includes
 * @param currency ISO currency the return was measured in, null when the source gave none
 */
public record PeriodReturn(BigDecimal percent, LocalDate session, LocalDate from, ReturnBasis basis, String currency) {
    public PeriodReturn {
        Objects.requireNonNull(percent, "percent");
        basis = basis == null ? ReturnBasis.UNKNOWN : basis;
        currency = currency == null || currency.isBlank() ? null : currency.strip().toUpperCase(java.util.Locale.ROOT);
    }

    /** A price return in US dollars for the window ending on {@code session}. */
    public static PeriodReturn price(String percent, LocalDate session) {
        return new PeriodReturn(new BigDecimal(percent), session, null, ReturnBasis.PRICE, "USD");
    }

    public boolean falling() {
        return percent.signum() < 0;
    }
}
