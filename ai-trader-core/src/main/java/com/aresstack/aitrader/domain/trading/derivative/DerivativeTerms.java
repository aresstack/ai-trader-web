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
 * @param cap                level above which the payout no longer grows, in the underlying currency
 * @param barrier            knock-out barrier, or the barrier a bonus or a protection depends on; a later change by the
 *                           issuer needs a new snapshot
 * @param ratio              pieces of the underlying per product, e.g. 0.1
 * @param valuationDate      day the payout is determined
 * @param maturity           day the product is paid out or stops trading
 * @param minimumAmount      contractual minimum payout per piece in the settlement currency; never converted again
 * @param quanto             whether the product is currency-hedged
 * @param adjusted           whether a corporate action or an issuer adjustment changed the terms
 * @param unverified         names of terms read from a page but not confirmed, e.g. "minimumAmount"
 * @param collectedAt        when the terms were read
 * @param certificate        terms only certificates have, e.g. bonus level, coupon or participation; never {@code null}
 */
public record DerivativeTerms(InstrumentRef product, ProductType type, Optional<UnderlyingId> underlying,
                              String underlyingCurrency, String settlementCurrency, BigDecimal strike, BigDecimal cap,
                              BigDecimal barrier, BigDecimal ratio, LocalDate valuationDate, LocalDate maturity,
                              Money minimumAmount, boolean quanto, boolean adjusted, String issuer,
                              Set<String> unverified, String source, Instant collectedAt, CertificateTerms certificate) {
    public DerivativeTerms {
        Objects.requireNonNull(product, "product");
        type = type == null ? ProductType.UNKNOWN : type;
        underlying = underlying == null ? Optional.empty() : underlying;
        underlyingCurrency = underlyingCurrency == null ? "" : underlyingCurrency;
        settlementCurrency = settlementCurrency == null ? "" : settlementCurrency;
        issuer = issuer == null ? "" : issuer;
        unverified = unverified == null ? Set.of() : Set.copyOf(unverified);
        source = source == null ? "" : source;
        certificate = certificate == null ? CertificateTerms.NONE : certificate;
    }

    /** Terms of a warrant, a knock-out product or an underlying, which need no certificate terms. */
    public DerivativeTerms(InstrumentRef product, ProductType type, Optional<UnderlyingId> underlying, String underlyingCurrency,
                           String settlementCurrency, BigDecimal strike, BigDecimal cap, BigDecimal barrier, BigDecimal ratio,
                           LocalDate valuationDate, LocalDate maturity, Money minimumAmount, boolean quanto, boolean adjusted,
                           String issuer, Set<String> unverified, String source, Instant collectedAt) {
        this(product, type, underlying, underlyingCurrency, settlementCurrency, strike, cap, barrier, ratio, valuationDate, maturity,
                minimumAmount, quanto, adjusted, issuer, unverified, source, collectedAt, CertificateTerms.NONE);
    }

    /** The same terms with the underlying filled in. */
    public DerivativeTerms withUnderlying(UnderlyingId id) {
        return new DerivativeTerms(product, type, Optional.ofNullable(id), underlyingCurrency, settlementCurrency, strike, cap, barrier, ratio,
                valuationDate, maturity, minimumAmount, quanto, adjusted, issuer, unverified, source, collectedAt, certificate);
    }

    /** The same terms under another name, e.g. one built from the terms where the source gives none. */
    public DerivativeTerms named(String name) {
        return new DerivativeTerms(new InstrumentRef(product.instrumentId(), product.wkn(), product.isin(), name), type, underlying, underlyingCurrency, settlementCurrency,
                strike, cap, barrier, ratio, valuationDate, maturity, minimumAmount, quanto, adjusted, issuer, unverified, source, collectedAt, certificate);
    }

    /** The same terms with the currency of the levels, for a source that writes them without one; it is listed as unverified. */
    public DerivativeTerms withConcludedCurrency(String currency) {
        Set<String> open = new java.util.LinkedHashSet<>(unverified);
        open.add("underlyingCurrency");
        return new DerivativeTerms(product, type, underlying, currency, settlementCurrency, strike, cap, barrier, ratio,
                valuationDate, maturity, minimumAmount, quanto, adjusted, issuer, open, source, collectedAt, certificate);
    }

    /** The same terms with a ratio that was concluded instead of read; it is listed as unverified. */
    public DerivativeTerms withConcludedRatio(BigDecimal concluded) {
        Set<String> open = new java.util.LinkedHashSet<>(unverified);
        open.add("ratio");
        return new DerivativeTerms(product, type, underlying, underlyingCurrency, settlementCurrency, strike, cap, barrier, concluded,
                valuationDate, maturity, minimumAmount, quanto, adjusted, issuer, open, source, collectedAt, certificate);
    }

    /** The same terms with other certificate terms. */
    public DerivativeTerms withCertificate(CertificateTerms other) {
        return new DerivativeTerms(product, type, underlying, underlyingCurrency, settlementCurrency, strike, cap, barrier, ratio,
                valuationDate, maturity, minimumAmount, quanto, adjusted, issuer, unverified, source, collectedAt, other);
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
