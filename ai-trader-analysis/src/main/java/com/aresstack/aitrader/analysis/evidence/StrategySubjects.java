package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyEngine;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The entry signals of the strategy catalogue on daily candles, with the parameters each strategy
 * starts with. Measured is what the price did after the signal, not a whole trade with its exit;
 * that is what a backtest is for.
 *
 * <p>Left out are the event rebound, which needs a written thesis, and the comparison of entries,
 * which is no signal of its own.
 */
final class StrategySubjects implements SignalSource {
    private static final long DAY = 86_400L;
    private static final Listing LISTING = new Listing(new ListingId("evidence"), "", "", "", "", null);

    private record Rule(StrategySpec spec, StrategyDefinition definition, boolean bothSides) {
    }

    private final StrategyEngine engine;
    private final List<Rule> rules = new ArrayList<>();

    StrategySubjects(IndicatorEngine indicators) {
        engine = new StrategyEngine(indicators);
        for (String id : List.of(StrategyIds.S2_TREND_PULLBACK, StrategyIds.S3_BAND_REVERSION, StrategyIds.S4_BREAKOUT_RETEST)) {
            rules.add(new Rule(engine.defaults(id).orElseThrow(), engine.definition(id).orElseThrow(), false));
        }
        for (String id : CatalogStrategyIds.entries()) {
            // 0 stands for both directions, so one pass gives the buy and the sell signals.
            rules.add(new Rule(engine.defaults(id).orElseThrow().with("direction", BigDecimal.ZERO), engine.definition(id).orElseThrow(), true));
        }
    }

    /** The name without the number the catalogue puts in front. */
    private static String name(StrategyDefinition definition) {
        return definition.name().replaceFirst("^[A-Z]\\d+ ", "");
    }

    @Override public List<EvidenceSubject> subjects() {
        List<EvidenceSubject> subjects = new ArrayList<>();
        for (Rule rule : rules) {
            StrategyDefinition definition = rule.definition();
            String name = name(definition);
            subjects.add(new EvidenceSubject(EvidenceIds.strategyBuy(definition.id()), EvidenceFamily.STRATEGY,
                    rule.bothSides() ? name + ", Kaufsignal" : name, Expectation.HIGHER, definition.entryRule()));
            if (rule.bothSides()) {
                subjects.add(new EvidenceSubject(EvidenceIds.strategySell(definition.id()), EvidenceFamily.STRATEGY,
                        name + ", Verkaufssignal", Expectation.LOWER, definition.entryRule()));
            }
        }
        return subjects;
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        if (prices.size() == 0) return;
        Instant end = Instant.ofEpochSecond((prices.day(prices.size() - 1) + 1) * DAY);
        BarSeries series = BarSeries.ofClosed(LISTING, AggregationPeriod.ONE_DAY, ZoneOffset.UTC, prices.candles(), "", DataQuality.SIMULATED, end);
        StrategyContext context = new StrategyContext(series, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), null, end);
        for (Rule rule : rules) {
            for (StrategySignal signal : engine.scan(rule.spec(), context).signals()) {
                // A daily bar counts as closed one day after it began, so the day before the confirmation gave the signal.
                int index = Arrays.binarySearch(prices.days(), (int) (signal.confirmedAt().getEpochSecond() / DAY) - 1);
                if (index < 0) continue;
                boolean buy = signal.direction() == Direction.LONG;
                sink.at(buy ? EvidenceIds.strategyBuy(rule.spec().strategyId()) : EvidenceIds.strategySell(rule.spec().strategyId()), index);
            }
        }
    }
}
