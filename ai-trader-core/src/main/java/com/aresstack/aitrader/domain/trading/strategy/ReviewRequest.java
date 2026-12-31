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
 * @param costs what buying and selling the security itself costs
 * @param plan  the plan on this security, for the strategies that need one; empty without
 * @param specs changed settings by strategy id; the defaults apply to all others
 * @param rules when a purchase is sold
 * @param warrant what the orders cost when every purchase is made with a typical warrant on the security, the gap between
 *              its two prices not included; empty to buy the security itself
 */
public record ReviewRequest(BarSeries daily, LocalDate from, TradingCalendar calendar, Instant asOf, ReviewCosts costs,
                            Optional<TradePlan> plan, Map<String, StrategySpec> specs, SellRules rules, Optional<ReviewCosts> warrant) {
    /** The security itself, sold the way each strategy says. */
    public ReviewRequest(BarSeries daily, LocalDate from, TradingCalendar calendar, Instant asOf, ReviewCosts costs, Optional<TradePlan> plan,
                         Map<String, StrategySpec> specs) {
        this(daily, from, calendar, asOf, costs, plan, specs, SellRules.OWN, Optional.empty());
    }

    public ReviewRequest {
        Objects.requireNonNull(daily, "daily");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(asOf, "asOf");
        costs = costs == null ? ReviewCosts.NONE : costs;
        plan = plan == null ? Optional.empty() : plan;
        specs = specs == null ? Map.of() : Map.copyOf(specs);
        rules = rules == null ? SellRules.OWN : rules;
        warrant = warrant == null ? Optional.empty() : warrant;
    }
}
