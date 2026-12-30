package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.analysis.strategy.StrategyScan;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One entry strategy of the program's catalogue with its default settings, on daily prices. Something always gives a
 * buy signal somewhere, so only a strategy whose earlier signals did better than buying on any day speaks here.
 */
final class StrategyRule implements ChartRule {
    /** Left out: the first two need a thesis, and the library computes the last a hundred times slower than all others. */
    private static final Set<String> SKIPPED = Set.of(StrategyIds.S1_EVENT_REBOUND, StrategyIds.S5_ENTRY_COMPARISON, CatalogStrategyIds.PARABOLIC_SAR);

    private final StrategyAnalysis analysis;
    private final StrategyDefinition definition;
    private final StrategySpec spec;

    private StrategyRule(StrategyAnalysis analysis, StrategyDefinition definition, StrategySpec spec) {
        this.analysis = analysis;
        this.definition = definition;
        this.spec = spec;
    }

    static List<ChartRule> all(StrategyAnalysis analysis) {
        List<ChartRule> rules = new ArrayList<>();
        for (StrategyDefinition definition : analysis.catalog()) {
            if (definition.kind() != StrategyDefinition.Kind.ENTRY || SKIPPED.contains(definition.id())) continue;
            analysis.defaults(definition.id()).ifPresent(spec -> rules.add(new StrategyRule(analysis, definition, spec)));
        }
        return rules;
    }

    @Override public String id() {
        return "strategy/" + definition.id();
    }

    /** The name without its number, which says nothing to the reader. */
    @Override public String name() {
        return definition.name().replaceFirst("^[A-Z]\\d+\\s+", "");
    }

    @Override public boolean standsAlone() {
        return false;
    }

    private record Days(Map<Instant, Integer> index, StrategyContext context) {
        static Days of(Course course) {
            Map<Instant, Integer> index = new HashMap<>();
            var candles = course.candles();
            for (int i = 0; i < candles.size(); i++) index.put(candles.get(i).time(), i);
            Instant end = candles.getLast().time().plus(BarSeries.nominal(AggregationPeriod.ONE_DAY));
            BarSeries series = BarSeries.ofClosed(new Listing(new ListingId("ideas"), "", "", "", "", null), AggregationPeriod.ONE_DAY, ZoneOffset.UTC, candles, "Tageskurse",
                    DataQuality.DELAYED, end);
            return new Days(index, new StrategyContext(series, Optional.of(series), Optional.empty(), Optional.empty(), List.of(),
                    TradingCalendar.weekdays(ZoneOffset.UTC, LocalTime.of(8, 0), LocalTime.of(22, 0), null), end));
        }
    }

    @Override public List<Signal> signals(Course course) {
        List<Signal> found = new ArrayList<>();
        if (course.size() < 60) return found;
        Days days = course.share(Days.class, Days::of);
        for (StrategySignal signal : StrategyScan.all(analysis, spec, days.context()).signals()) {
            if (signal.type() != StrategySignal.Type.ENTRY || signal.direction() != Direction.LONG) continue;
            int i = index(days, signal.confirmedAt());
            if (i < 0 || !found.isEmpty() && found.getLast().index() >= i) continue;
            ChartPlanner.Reach reach = ChartPlanner.reach(course, i, IdeaDirection.RISING, Horizon.WEEKS);
            if (reach != null) found.add(new Signal(i, reach.stop(), reach.target(), Horizon.WEEKS, i, signal));
        }
        return found;
    }

    /** The day a signal was confirmed at the close of; -1 when it belongs to none. */
    private static int index(Days days, Instant confirmedAt) {
        Integer exact = days.index().get(confirmedAt.minus(BarSeries.nominal(AggregationPeriod.ONE_DAY)));
        if (exact != null) return exact;
        // A bar counts as closed when its successor begins.
        Integer next = days.index().get(confirmedAt);
        return next == null ? -1 : next - 1;
    }

    @Override public void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
        idea.because(new IdeaReason("strategy", ReasonOrigin.CHART, "Die Strategie „" + name() + "“ hat am " + IdeaText.day(course.day(signal.index()), today)
                + " ein Kaufsignal gegeben.", definition.description(), 18));
        idea.lapses("Schließt die Aktie unter " + IdeaText.price(signal.stop(), security.currency()) + ", hat das Signal nicht getragen.");
    }
}
