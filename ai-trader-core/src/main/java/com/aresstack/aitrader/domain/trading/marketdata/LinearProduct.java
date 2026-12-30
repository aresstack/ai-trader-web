package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * A product whose price follows its underlying in a fixed proportion, so the underlying can be
 * calculated back from it: an unlevered tracker or index certificate without cap, barrier, bonus
 * or path dependence. Classic warrants, discount, bonus and factor products never qualify.
 *
 * @param ratio              pieces of the underlying per product, e.g. 0.01
 * @param underlyingCurrency currency the underlying is quoted in
 * @param productCurrency    currency the product is quoted in
 * @param quanto             whether one unit of the underlying currency pays one unit of the product currency
 * @param offset             amount in the underlying currency the product leaves out, e.g. the strike of a knock-out; zero for a tracker
 * @param approximate        whether the relation ignores a premium, as with a knock-out product
 * @param verified           whether the terms were confirmed by the user or a verified reading
 */
public record LinearProduct(InstrumentRef product, UnderlyingId underlying, BigDecimal ratio, String underlyingCurrency,
                            String productCurrency, boolean quanto, BigDecimal offset, boolean approximate, boolean verified,
                            String issuer, String source) {
    public LinearProduct {
        Objects.requireNonNull(product, "product");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(ratio, "ratio");
        if (ratio.signum() <= 0) throw new IllegalArgumentException("The ratio must be positive.");
        underlyingCurrency = underlyingCurrency == null ? "" : underlyingCurrency.strip().toUpperCase(java.util.Locale.ROOT);
        productCurrency = productCurrency == null ? "" : productCurrency.strip().toUpperCase(java.util.Locale.ROOT);
        offset = offset == null ? BigDecimal.ZERO : offset;
        issuer = issuer == null ? "" : issuer;
        source = source == null ? "" : source;
    }

    /** A plain tracker in the underlying's own currency. */
    public static LinearProduct tracker(InstrumentRef product, UnderlyingId underlying, String ratio, String currency, boolean verified) {
        return new LinearProduct(product, underlying, new BigDecimal(ratio), currency, currency, false, BigDecimal.ZERO, false,
                verified, "", "");
    }

    /** Whether calculating back needs an exchange rate. */
    public boolean needsFx() {
        return !quanto && !underlyingCurrency.isEmpty() && !productCurrency.isEmpty() && !underlyingCurrency.equals(productCurrency);
    }

    /**
     * Reads the relation from contract terms, or says why the product does not qualify. Accepted:
     * the underlying itself or a certificate without strike, cap and barrier (linear), and a
     * knock-out product with a strike (approximate: the premium is ignored). The result counts
     * as verified only when no term it uses is marked unverified and the kind is unambiguous.
     */
    public static Qualification fromTerms(DerivativeTerms terms) {
        Objects.requireNonNull(terms, "terms");
        if (terms.underlying().isEmpty()) return Qualification.refused("Basiswert nicht eindeutig.");
        if (terms.adjusted()) return Qualification.refused("Bedingungen wurden angepasst; Bezugsverhältnis nicht verlässlich.");
        if (terms.ratio() == null || terms.ratio().signum() <= 0) return Qualification.refused("Bezugsverhältnis unbekannt.");
        ProductType type = terms.type();
        boolean plain = terms.strike() == null && terms.cap() == null && terms.barrier() == null;
        boolean termsVerified = !terms.unverified().contains("ratio") && !terms.unverified().contains("type");
        if (type == ProductType.UNDERLYING || ((type == ProductType.OTHER_CERTIFICATE || type == ProductType.INDEX_CERTIFICATE) && plain)) {
            // A certificate may hide a bonus or a yearly fee; it stays unverified until the user confirms it.
            boolean verified = termsVerified && type == ProductType.UNDERLYING;
            return Qualification.accepted(new LinearProduct(terms.product(), terms.underlying().get(), terms.ratio(),
                    terms.underlyingCurrency(), terms.settlementCurrency(), terms.quanto(), BigDecimal.ZERO, false, verified,
                    terms.issuer(), terms.source()));
        }
        if (type == ProductType.TURBO_LONG && terms.strike() != null) {
            return Qualification.accepted(new LinearProduct(terms.product(), terms.underlying().get(), terms.ratio(),
                    terms.underlyingCurrency(), terms.settlementCurrency(), terms.quanto(), terms.strike(), true,
                    termsVerified && !terms.unverified().contains("strike"), terms.issuer(), terms.source()));
        }
        return Qualification.refused(type.label() + ": Preis folgt dem Basiswert nicht linear.");
    }

    /** Either the relation or the reason there is none. */
    public record Qualification(Optional<LinearProduct> product, String reason) {
        static Qualification accepted(LinearProduct product) {
            return new Qualification(Optional.of(product), "");
        }

        static Qualification refused(String reason) {
            return new Qualification(Optional.empty(), reason);
        }
    }
}
