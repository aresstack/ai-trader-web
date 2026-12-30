package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One immutable state of a plan. Earlier versions stay readable, so a forecast can never be
 * rewritten after the fact; an extension of the deadline is a new version with its reason.
 *
 * @param number         1 for the first version
 * @param reason         why this version replaced the previous one
 * @param chartDeviation where the chart contradicted the thesis when the version was written; empty when it did not
 * @param product        chosen product; empty while none is chosen
 * @param productTerms   terms of the product frozen at the time of choice
 * @param entry          entry strategy with its parameters; empty for a discretionary entry
 * @param exits          exit strategies that watch the position
 * @param levels         where it buys, gives up and takes its gain, and for how much; empty while that is open
 */
public record PlanVersion(int number, Instant createdAt, String reason, Thesis thesis, ThesisState state,
                          String chartDeviation, Optional<InstrumentRef> product, Optional<DerivativeTerms> productTerms,
                          Optional<ValuationProfile> profile, Optional<StrategySpec> entry, List<StrategySpec> exits,
                          RiskLimits limits, String contractVersion, Optional<PlanLevels> levels) {
    /** Without levels. */
    public PlanVersion(int number, Instant createdAt, String reason, Thesis thesis, ThesisState state, String chartDeviation,
                       Optional<InstrumentRef> product, Optional<DerivativeTerms> productTerms, Optional<ValuationProfile> profile,
                       Optional<StrategySpec> entry, List<StrategySpec> exits, RiskLimits limits, String contractVersion) {
        this(number, createdAt, reason, thesis, state, chartDeviation, product, productTerms, profile, entry, exits, limits, contractVersion,
                Optional.empty());
    }

    public PlanVersion {
        if (number < 1) throw new IllegalArgumentException("Version numbers start at 1.");
        Objects.requireNonNull(createdAt, "createdAt");
        reason = reason == null ? "" : reason;
        Objects.requireNonNull(thesis, "thesis");
        state = state == null ? ThesisState.ACTIVE : state;
        chartDeviation = chartDeviation == null ? "" : chartDeviation;
        product = product == null ? Optional.empty() : product;
        productTerms = productTerms == null ? Optional.empty() : productTerms;
        profile = profile == null ? Optional.empty() : profile;
        entry = entry == null ? Optional.empty() : entry;
        exits = exits == null ? List.of() : List.copyOf(exits);
        limits = limits == null ? RiskLimits.none() : limits;
        contractVersion = contractVersion == null ? "" : contractVersion;
        levels = levels == null ? Optional.empty() : levels;
    }
}
