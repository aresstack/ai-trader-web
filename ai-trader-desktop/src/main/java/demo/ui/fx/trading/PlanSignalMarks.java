package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.chart.CandleChart;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The confirmed signals of the plans on one instrument, as marks for its chart. A mark stands at
 * the close of the confirming candle; what was actually executed comes from the account and is
 * drawn separately, so confirmation and execution are never the same mark.
 */
public final class PlanSignalMarks {
    private PlanSignalMarks() {
    }

    /** Blocking; call from a worker. Empty without a plan, a rule or a venue. */
    public static List<CandleChart.SignalMark> load(TradingDesk desk, Instrument instrument, Listing listing) {
        InstrumentRef reference = InstrumentRef.of(instrument);
        Listing venue = listing != null ? listing : desk.data().listings(reference).stream().findFirst().orElse(null);
        if (venue == null) return List.of();
        Instant now = desk.environment().clock().instant();
        List<CandleChart.SignalMark> marks = new ArrayList<>();
        for (TradePlan plan : desk.plans().plans()) {
            boolean underlying = plan.underlyingInstrument().sameInstrument(reference);
            boolean product = plan.current().product().map(reference::sameInstrument).orElse(false);
            if (!underlying && !product) continue;
            List<StrategySpec> rules = new ArrayList<>();
            // Entry rules read the underlying, exit rules the product that is actually held.
            if (underlying) plan.current().entry().ifPresent(rules::add);
            if (product || plan.current().product().isEmpty()) rules.addAll(plan.current().exits());
            for (StrategySpec rule : rules) {
                try {
                    int days = rule.signalInterval() == AggregationPeriod.ONE_DAY ? 400 : 30;
                    BarSeries bars = desk.data().bars(venue, HistoryRequest.recentDays(days, rule.signalInterval()));
                    BarSeries daily = rule.signalInterval() == AggregationPeriod.ONE_DAY ? bars
                            : desk.data().bars(venue, HistoryRequest.recentDays(400, AggregationPeriod.ONE_DAY));
                    StrategyContext context = new StrategyContext(bars, Optional.of(daily), Optional.of(plan), Optional.empty(), List.of(),
                            desk.data().calendar(venue.exchangeId()), now);
                    List<StrategySignal> signals = desk.strategies().evaluate(rule, context).signals();
                    if (signals == null) continue;
                    for (StrategySignal signal : signals) {
                        if (signal.referencePrice() == null) continue;
                        marks.add(new CandleChart.SignalMark(signal.confirmedAt(), signal.referencePrice(),
                                signal.type() == StrategySignal.Type.ENTRY, name(desk, signal.strategyId())));
                    }
                } catch (RuntimeException unavailable) {
                    // One rule without data leaves the others and the chart untouched.
                }
            }
        }
        return marks;
    }

    private static String name(TradingDesk desk, String strategyId) {
        return desk.strategies().definition(strategyId).map(StrategyDefinition::name).orElse(strategyId);
    }
}
