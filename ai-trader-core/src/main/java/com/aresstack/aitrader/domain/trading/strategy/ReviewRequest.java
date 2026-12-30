package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What the strategies are to be checked against.
 *
 * @param daily daily bars of the security; the ones before {@code from} only warm the rules up
 * @param from  first day a purchase counts; later when the bars before it are too few to warm the rules up
 * @param plan  the plan on this security, for the strategies that need one; empty without
 * @param specs changed settings by strategy id; the defaults apply to all others
 */
public record ReviewRequest(BarSeries daily, LocalDate from, TradingCalendar calendar, Instant asOf, ReviewCosts costs,
                            Optional<TradePlan> plan, Map<String, StrategySpec> specs) {
    public ReviewRequest {
        Objects.requireNonNull(daily, "daily");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(asOf, "asOf");
        costs = costs == null ? ReviewCosts.NONE : costs;
        plan = plan == null ? Optional.empty() : plan;
        specs = specs == null ? Map.of() : Map.copyOf(specs);
    }
}
