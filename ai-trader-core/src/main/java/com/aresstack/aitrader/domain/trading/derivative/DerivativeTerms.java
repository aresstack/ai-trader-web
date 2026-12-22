package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The contract terms of one product as far as they are known. A term the source did not state is
 * {@code null}; a term that was read but not verified is listed in {@code unverified}. No model
 * may run on terms it needs but does not find here.
 *
 * @param underlying         unique underlying; empty while the link is ambiguous or unknown
 * @param underlyingCurrency currency the underlying, strike, cap and barrier are quoted in
 * @param settlementCurrency currency the product pays in
 * @param strike             strike in the underlying currency
 * @param cap                cap of a discount product, in the underlying currency
 * @param barrier            knock-out barrier; a later change by the issuer needs a new snapshot
 * @param ratio              pieces of the underlying per product, e.g. 0.1
 * @param valuationDate      day the payout is determined
 * @param maturity           day the product is paid out or stops trading
 * @param minimumAmount      contractual minimum payout per piece in the settlement currency; never converted again
 * @param quanto             whether the product is currency-hedged
 * @param adjusted           whether a corporate action or an issuer adjustment changed the terms
 * @param unverified         names of terms read from a page but not confirmed, e.g. "minimumAmount"
 * @param collectedAt        when the terms were read
 */
public record DerivativeTerms(InstrumentRef product, ProductType type, Optional<UnderlyingId> underlying,
                              String underlyingCurrency, String settlementCurrency, BigDecimal strike, BigDecimal cap,
                              BigDecimal barrier, BigDecimal ratio, LocalDate valuationDate, LocalDate maturity,
                              Money minimumAmount, boolean quanto, boolean adjusted, String issuer,
                              Set<String> unverified, String source, Instant collectedAt) {
    public DerivativeTerms {
        Objects.requireNonNull(product, "product");
        type = type == null ? ProductType.UNKNOWN : type;
        underlying = underlying == null ? Optional.empty() : underlying;
        underlyingCurrency = underlyingCurrency == null ? "" : underlyingCurrency;
        settlementCurrency = settlementCurrency == null ? "" : settlementCurrency;
        issuer = issuer == null ? "" : issuer;
        unverified = unverified == null ? Set.of() : Set.copyOf(unverified);
        source = source == null ? "" : source;
    }

    /** Whether paying out needs an exchange rate: currencies differ and the product is not hedged. */
    public boolean needsFx() {
        return !quanto && !underlyingCurrency.isEmpty() && !settlementCurrency.isEmpty()
                && !underlyingCurrency.equalsIgnoreCase(settlementCurrency);
    }

    /** Cap minus strike in the underlying currency; empty for products without both. */
    public Optional<BigDecimal> capWidth() {
        return strike == null || cap == null ? Optional.empty() : Optional.of(cap.subtract(strike).abs());
    }

    /** Calendar days from a day to the valuation date; empty when that date is unknown. */
    public Optional<Long> daysToValuation(LocalDate from) {
        return valuationDate == null ? Optional.empty()
                : Optional.of(java.time.temporal.ChronoUnit.DAYS.between(from, valuationDate));
    }
}
