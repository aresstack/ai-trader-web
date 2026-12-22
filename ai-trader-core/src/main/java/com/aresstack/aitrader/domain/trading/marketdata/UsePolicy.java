package com.aresstack.aitrader.domain.trading.marketdata;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * What a price must fulfil for one use. The numbers are starting values, not findings: they are
 * meant to be reviewed against live data.
 *
 * @param maxAge            oldest acceptable price time; a price without a time fails unless {@code allowUnknownAge}
 * @param maxDelay          longest acceptable known delay of the source; {@code null} accepts any
 * @param allowUnknownDelay whether a source that is delayed by an unstated amount is acceptable
 * @param allowIndicative   whether issuer indications and third-party values are acceptable
 * @param allowDerived      whether values reconstructed from linear products are acceptable
 * @param requireTradable   whether only a venue quote with both sides current is acceptable
 * @param tolerancePercent  largest deviation from the other sources before a price counts as implausible
 */
public record UsePolicy(PriceUse use, Duration maxAge, Duration maxDelay, boolean allowUnknownAge, boolean allowUnknownDelay,
                        boolean allowIndicative, boolean allowDerived, boolean requireTradable, BigDecimal tolerancePercent) {
    public UsePolicy {
        Objects.requireNonNull(use, "use");
        Objects.requireNonNull(maxAge, "maxAge");
        Objects.requireNonNull(tolerancePercent, "tolerancePercent");
    }

    /** Delayed, indicative and derived values up to five days old, so a weekend plan can rest on Friday's prices. */
    public static UsePolicy analysis() {
        return new UsePolicy(PriceUse.ANALYSIS, Duration.ofDays(5), null, true, true, true, true, false, new BigDecimal("1.0"));
    }

    /** At most one minute old and at most one minute delayed; indications and linear derivations count. */
    public static UsePolicy alert() {
        return new UsePolicy(PriceUse.ALERT, Duration.ofSeconds(60), Duration.ofSeconds(60), false, false, true, true, false,
                new BigDecimal("0.75"));
    }

    /** A tradable venue quote, undelayed and at most fifteen seconds old. */
    public static UsePolicy order() {
        return new UsePolicy(PriceUse.ORDER, Duration.ofSeconds(15), Duration.ZERO, false, false, false, false, true,
                new BigDecimal("0.5"));
    }

    public static Map<PriceUse, UsePolicy> defaults() {
        Map<PriceUse, UsePolicy> policies = new EnumMap<>(PriceUse.class);
        policies.put(PriceUse.ANALYSIS, analysis());
        policies.put(PriceUse.ALERT, alert());
        policies.put(PriceUse.ORDER, order());
        return policies;
    }
}
