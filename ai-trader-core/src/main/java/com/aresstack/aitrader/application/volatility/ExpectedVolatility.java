package com.aresstack.aitrader.application.volatility;

import java.time.Instant;
import java.util.Objects;

/**
 * The fluctuation the market counts on for the time to come, as a fraction a year.
 *
 * @param days     calendar days ahead it is about
 * @param products how many warrants it was read from; zero for an index
 * @param issuers  how many issuers these are from
 * @param source   name of the volatility index; empty for warrants
 */
public record ExpectedVolatility(Basis basis, double value, int days, int products, int issuers, String source, Instant at) {
    public enum Basis {
        /** A volatility index, calculated by an exchange from option prices. */
        INDEX,
        /** The prices of comparable warrants; they contain what the issuers add for themselves. */
        WARRANTS
    }

    public ExpectedVolatility {
        Objects.requireNonNull(basis, "basis");
        Objects.requireNonNull(at, "at");
        source = source == null ? "" : source;
        if (!(value > 0) || Double.isInfinite(value)) throw new IllegalArgumentException("no volatility: " + value);
    }
}
