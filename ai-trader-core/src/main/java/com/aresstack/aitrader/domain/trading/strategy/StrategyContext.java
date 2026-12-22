package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything a rule may look at. The evaluation sees the series cut at {@code asOf} and only
 * finished bars; nothing that became known later.
 *
 * @param signalBars bars of the signal interval
 * @param dailyBars  daily bars for higher-level filters; empty when the rule needs none or none exist
 * @param plan       plan with its thesis as of {@code asOf}; empty for a run without thesis
 * @param position   the open position an exit rule watches; empty for entry rules
 * @param known      observations from earlier evaluations, so states and ids continue
 * @param asOf       moment of the evaluation
 */
public record StrategyContext(BarSeries signalBars, Optional<BarSeries> dailyBars, Optional<TradePlan> plan,
                              Optional<Position> position, List<Observation> known, TradingCalendar calendar,
                              Instant asOf) {
    /**
     * @param entryTime  time of the entry execution
     * @param entryPrice entry price of the instrument the bars belong to
     * @param stake      cost of the position in the product, purchase costs included; {@code null} when unknown
     */
    public record Position(Instant entryTime, BigDecimal entryPrice, BigDecimal quantity, BigDecimal stake) {
    }

    public StrategyContext {
        Objects.requireNonNull(signalBars, "signalBars");
        dailyBars = dailyBars == null ? Optional.empty() : dailyBars;
        plan = plan == null ? Optional.empty() : plan;
        position = position == null ? Optional.empty() : position;
        known = known == null ? List.of() : List.copyOf(known);
        Objects.requireNonNull(asOf, "asOf");
    }
}
