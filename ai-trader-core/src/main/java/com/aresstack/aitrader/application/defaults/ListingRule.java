package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.domain.Instrument;

import java.util.Objects;

/**
 * Preferred venue for instruments matching type and/or issuer.
 *
 * <p>Blank matchers match everything; a rule with both matchers is more specific than one with
 * a single matcher. Rules never invent venues: they only pick among actually available listings.
 *
 * @param purpose whether the venue is for quotes and charts or for preparing orders
 */
public record ListingRule(String instrumentType, String issuer, String exchangeId, Purpose purpose) {
    public enum Purpose { MARKET_DATA, TRADING, ANY }

    public ListingRule {
        instrumentType = instrumentType == null ? "" : instrumentType.strip();
        issuer = issuer == null ? "" : issuer.strip();
        Objects.requireNonNull(exchangeId, "exchangeId");
        if (exchangeId.isBlank()) throw new IllegalArgumentException("Exchange id is required.");
        purpose = purpose == null ? Purpose.ANY : purpose;
    }

    public static ListingRule forType(String instrumentType, String exchangeId) {
        return new ListingRule(instrumentType, "", exchangeId, Purpose.ANY);
    }

    public static ListingRule forIssuer(String issuer, String exchangeId) {
        return new ListingRule("", issuer, exchangeId, Purpose.ANY);
    }

    boolean matches(Instrument instrument, Purpose wanted) {
        boolean typeOk = instrumentType.isEmpty() || instrumentType.equalsIgnoreCase(instrument.type());
        boolean issuerOk = issuer.isEmpty() || issuer.equalsIgnoreCase(instrument.issuer());
        boolean purposeOk = purpose == Purpose.ANY || wanted == Purpose.ANY || purpose == wanted;
        return typeOk && issuerOk && purposeOk;
    }

    /** Higher is more specific: type and issuer, issuer only, type only. */
    int specificity() {
        if (!instrumentType.isEmpty() && !issuer.isEmpty()) return 3;
        if (!issuer.isEmpty()) return 2;
        return instrumentType.isEmpty() ? 0 : 1;
    }
}
