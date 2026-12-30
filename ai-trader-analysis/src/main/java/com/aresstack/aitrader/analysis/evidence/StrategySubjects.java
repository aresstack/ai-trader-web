package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.strategy.StrategyEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyScan;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The signals of the strategy catalogue on daily candles, with the parameters each strategy starts
 * with: when it buys, and for the chart rules also every moment they say to sell again. Measured is
 * what the price did after the signal, not a whole trade with its exit; that is what a backtest is
 * for.
 *
 * <p>Left out are the event rebound, which needs a written thesis, the comparison of entries, which
 * is no signal of its own, and the exits that need a position.
 */
final class StrategySubjects implements SignalSource {
    private static final long DAY = 86_400L;
    private static final Listing LISTING = new Listing(new ListingId("evidence"), "", "", "", "", null);

    /** @param sells the strategy that sells on the rule's counter signal, or null when it has none */
    private record Rule(StrategySpec spec, StrategyDefinition buys, StrategyDefinition sells) {
    }

    private final StrategyEngine engine;
    private final List<Rule> rules = new ArrayList<>();

    /** @param patterns the tolerances the strategies on patterns recognise them with */
    StrategySubjects(IndicatorEngine indicators, PatternSettings patterns) {
        engine = new StrategyEngine(indicators, () -> patterns);
        for (String id : List.of(StrategyIds.S2_TREND_PULLBACK, StrategyIds.S3_BAND_REVERSION, StrategyIds.S4_BREAKOUT_RETEST)) {
            rules.add(new Rule(engine.defaults(id).orElseThrow(), engine.definition(id).orElseThrow(), null));
        }
        for (String id : CatalogStrategyIds.entries()) {
            rules.add(new Rule(engine.defaults(id).orElseThrow(), engine.definition(id).orElseThrow(),
                    engine.definition(CatalogStrategyIds.exitOf(id)).orElseThrow()));
        }
    }

    @Override public List<EvidenceSubject> subjects() {
        List<EvidenceSubject> subjects = new ArrayList<>();
        for (Rule rule : rules) {
            StrategyDefinition buys = rule.buys(), sells = rule.sells();
            subjects.add(new EvidenceSubject(EvidenceIds.strategyBuy(buys.id()), EvidenceFamily.STRATEGY, buys.name(), Expectation.HIGHER,
                    buys.summary() + " " + buys.entryRule()));
            if (sells == null) continue;
            // Measured is every counter signal, not only the first after a purchase, so its rule is taken from the buying side.
            subjects.add(new EvidenceSubject(EvidenceIds.strategySell(buys.id()), EvidenceFamily.STRATEGY, sells.name(), Expectation.LOWER,
                    sells.summary() + " " + buys.exitRule().replaceFirst("^Gegensignal: ", "")));
        }
        return subjects;
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        if (prices.size() == 0) return;
        Instant end = Instant.ofEpochSecond((prices.day(prices.size() - 1) + 1) * DAY);
        BarSeries series = BarSeries.ofClosed(LISTING, AggregationPeriod.ONE_DAY, ZoneOffset.UTC, prices.candles(), "", DataQuality.SIMULATED, end);
        StrategyContext context = new StrategyContext(series, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), null, end);
        for (Rule rule : rules) {
            String id = rule.buys().id();
            report(prices, StrategyScan.all(engine, rule.spec(), context), EvidenceIds.strategyBuy(id), sink);
            if (rule.sells() != null) report(prices, StrategyScan.sells(engine, rule.spec(), context), EvidenceIds.strategySell(id), sink);
        }
    }

    private static void report(PriceHistory prices, StrategyEvaluation evaluation, String subject, Sink sink) {
        for (StrategySignal signal : evaluation.signals()) {
            // A daily bar counts as closed one day after it began, so the day before the confirmation gave the signal.
            int index = Arrays.binarySearch(prices.days(), (int) (signal.confirmedAt().getEpochSecond() / DAY) - 1);
            if (index >= 0) sink.at(subject, index);
        }
    }
}
