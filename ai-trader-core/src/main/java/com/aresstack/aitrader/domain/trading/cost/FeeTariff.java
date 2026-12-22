package com.aresstack.aitrader.domain.trading.cost;

import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * A versioned set of fee rules as an infrastructure adapter read and validated it.
 *
 * @param version  version of the rule file; stored with every preview that used it
 * @param zone     time zone the validity days of the rules refer to
 * @param verified whether a person confirmed the rules against the broker's current price list
 */
public record FeeTariff(String version, ZoneId zone, List<FeeRule> rules, String source, boolean verified) {
    public FeeTariff {
        version = version == null ? "" : version;
        Objects.requireNonNull(zone, "zone");
        rules = rules == null ? List.of() : List.copyOf(rules);
        source = source == null ? "" : source;
    }

    /** No rules at all: every fee is unknown. */
    public static FeeTariff none() {
        return new FeeTariff("", ZoneId.of("Europe/Berlin"), List.of(), "", false);
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }
}
