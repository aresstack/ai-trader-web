package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Everything that defines a run, fixed before it starts. Two runs with equal specs on equal data
 * give equal results; any change is a new run with a new id.
 *
 * @param question      research question the run answers; {@code null} for a plain backtest
 * @param variant       the variant within the question, e.g. "original", "only-first-order", "e2", "sell+3d"
 * @param listingId     listing whose bars drive the signals
 * @param entry         entry strategy; {@code null} to replay imported real entries
 * @param exits         exit strategies
 * @param trainFrom     start of the training period
 * @param trainTo       end of the training period; nothing after it may influence parameters
 * @param testFrom      start of the later check period
 * @param testTo        end of the check period
 * @param benchmark     what the result is compared with, e.g. "buy-and-hold"
 * @param slippagePercent slippage per fill in percent of the price
 * @param feeProfile    tariff version used for costs
 * @param modelVersion  version of the valuation model used for products
 */
public record RunSpec(Kind kind, ResearchQuestion question, String variant, String listingId, StrategySpec entry,
                      List<StrategySpec> exits, Instant trainFrom, Instant trainTo, Instant testFrom, Instant testTo,
                      Money initialCapital, String benchmark, BigDecimal slippagePercent, String feeProfile,
                      String modelVersion, SizeRule sizeRule) {
    /** The three kinds never mix: a conditional calculation, a replay of history and a live comparison. */
    public enum Kind { SCENARIO, REPLAY, LIVE_SHADOW }

    public enum ResearchQuestion { MARKET_THESIS, TIMING, POSITION_SIZE, EXIT, PRODUCT_CHOICE }

    /** How a simulated position is sized. */
    public enum SizeRule { AS_TRADED, FIRST_ORDER_ONLY, FIRST_DAY_ONLY, NO_ADDING_AT_LOSS, FIXED_BUDGET, CONSTANT_STRESS_RISK }

    public RunSpec {
        Objects.requireNonNull(kind, "kind");
        variant = variant == null ? "" : variant;
        exits = exits == null ? List.of() : List.copyOf(exits);
        benchmark = benchmark == null ? "" : benchmark;
        feeProfile = feeProfile == null ? "" : feeProfile;
        modelVersion = modelVersion == null ? "" : modelVersion;
        sizeRule = sizeRule == null ? SizeRule.AS_TRADED : sizeRule;
        if (trainTo != null && testFrom != null && testFrom.isBefore(trainTo)) {
            throw new IllegalArgumentException("The check period must not start before the training period ends.");
        }
    }
}
