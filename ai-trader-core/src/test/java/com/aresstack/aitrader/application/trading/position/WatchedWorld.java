package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.product.ProductWorld;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.PlanModule;
import com.aresstack.aitrader.application.trading.plan.PositionMonitor;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;


import static com.aresstack.aitrader.application.product.ProductWorld.HOME;
import static com.aresstack.aitrader.application.product.ProductWorld.NOW;
import static com.aresstack.aitrader.application.product.ProductWorld.SHARE;

/** A depot at the bank with a warrant in euros on a share in dollars, a practice account, trade plans, and the watch over them. */
final class WatchedWorld {
    static final AccountId PRACTICE = new AccountId("UEBUNG-1");

    final ProductWorld market = new ProductWorld();
    Instant now = NOW;
    final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    final List<OwnPosition> practised = new ArrayList<>();
    final List<BrokerOrder> orders = new ArrayList<>();
    Runnable changed = () -> { };
    final TradePlans plans;
    /** What the exit rule of a plan says, and how often it was asked. */
    boolean raised;
    int asked;
    final PositionWatch watch;

    WatchedWorld() {
        market.tradedNow();
        market.curve = ProductWorld.straight(market.links.get("DEMO-W").terms().orElseThrow());
        var environment = market.environment(clock);
        plans = PlanModule.plans(environment, TradePlanStore.inMemory(), market.data);
        TradingDesk desk = new TradingDesk(environment, market.data, CostPlanning.unavailable(""), DerivativeAnalysis.unavailable(""), rules(), plans, PositionMonitor.unavailable(),
                TradeHistory.unavailable(""), Evaluation.unavailable(""));
        PositionSource practice = new PositionSource() {
            @Override public List<OwnPosition> read() { return practised; }
            @Override public boolean known() { return true; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
        watch = new PositionWatch(desk, new BankPositions(market.data, desk.costs(), () -> orders, ListingPreference.first(), CurrencyRates::none, clock), List.of(practice),
                new PositionWatch.Surroundings() {
                    @Override public ProductLinks links() { return market.service; }
                    @Override public Optional<ProductSituations> products() { return Optional.of(market.situations(clock)); }
                    @Override public Optional<AlertDesk> alarms() { return Optional.empty(); }
                    @Override public Optional<UpcomingEvents> events() { return Optional.empty(); }
                    @Override public CurrencyRates rates() { return CurrencyRates.none(); }
                    @Override public ProductReminders reminders() { return ProductReminders.USUAL; }
                    @Override public Optional<PositionAdvice> advice(OwnPosition position) { return Optional.empty(); }
                    @Override public Subscription onChange(Runnable listener) {
                        changed = listener;
                        return () -> changed = () -> { };
                    }
                }, Duration.ZERO);
    }

    private StrategyAnalysis rules() {
        StrategyAnalysis none = StrategyAnalysis.unavailable("");
        return (StrategyAnalysis) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {StrategyAnalysis.class}, (proxy, method, arguments) -> {
            if (!method.getName().equals("evaluate")) return method.invoke(none, arguments);
            asked++;
            StrategySpec spec = (StrategySpec) arguments[0];
            List<StrategySignal> signals = !raised ? List.of() : List.of(new StrategySignal(new ObservationId("o"), spec.strategyId(), 1, StrategySignal.Type.EXIT, Direction.LONG,
                    OrderIntent.RISK_EXIT, now, null, null, List.of("Der Kurs ist zu weit gefallen."), List.of()));
            return new StrategyEvaluation(spec, ((StrategyContext) arguments[1]).asOf(), List.of(), signals, List.of());
        });
    }

    /** Ten pieces of the share in the practice account, bought at 88. */
    void share(String price) {
        practised.add(new OwnPosition(PRACTICE, "Übungskonto", SHARE, HOME, new BigDecimal("10"), null, new BigDecimal("80"), "EUR", new BigDecimal("88"), new BigDecimal(price),
                new BigDecimal("909"), new BigDecimal("109"), 13.6, null, null, NOW));
    }

    /** A plan for the share with its target at 120. */
    TradePlan plan(InstrumentRef product, String stop, LocalDate deadline, StrategySpec... exits) {
        return plans.open(InstrumentRef.of(SHARE), thesis(deadline), TradePlan.OpenedFrom.CHART, new PlanChange(null, null, null, product, null, null, null, List.of(exits), null,
                new PlanLevels(new BigDecimal("99"), new BigDecimal(stop), new BigDecimal("120"), "USD", "NAS", null, null)));
    }

    void extend(TradePlan plan, LocalDate deadline) {
        plans.revise(plan.id(), new PlanChange(thesis(deadline), null, null, null, null, null, null, null, null, null), "Es dauert länger");
    }

    private static Thesis thesis(LocalDate deadline) {
        return new Thesis("Erholung", null, NOW, "", "", "", "", List.of(), Direction.LONG, null, null, deadline, "", 0, Thesis.Origin.MANUAL);
    }

    static StrategySpec rule(String id) {
        return new StrategySpec(id, 1, Map.of(), AggregationPeriod.ONE_DAY, null);
    }
}
