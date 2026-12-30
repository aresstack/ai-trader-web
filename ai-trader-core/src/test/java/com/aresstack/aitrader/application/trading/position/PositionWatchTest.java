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
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT_VENUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The watch over a depot at the bank and a practice account: a warrant in euros on a share in dollars. */
class PositionWatchTest {
    private static final AccountId PRACTICE = new AccountId("UEBUNG-1");

    private final ProductWorld world = new ProductWorld();
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<OwnPosition> practised = new ArrayList<>();
    private final List<BrokerOrder> orders = new ArrayList<>();
    private Runnable changed = () -> { };
    private TradePlans plans;
    /** What the exit rule of a plan says, and how often it was asked. */
    private boolean raised;
    private int asked;
    private PositionWatch watch;

    @BeforeEach void open() {
        world.tradedNow();
        world.curve = ProductWorld.straight(world.links.get("DEMO-W").terms().orElseThrow());
        var environment = world.environment(clock);
        plans = PlanModule.plans(environment, TradePlanStore.inMemory(), world.data);
        TradingDesk desk = new TradingDesk(environment, world.data, CostPlanning.unavailable(""), DerivativeAnalysis.unavailable(""), rules(), plans, PositionMonitor.unavailable(),
                TradeHistory.unavailable(""), Evaluation.unavailable(""));
        PositionSource practice = new PositionSource() {
            @Override public List<OwnPosition> read() { return practised; }
            @Override public boolean known() { return true; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
        watch = new PositionWatch(desk, new BankPositions(world.data, desk.costs(), () -> orders, ListingPreference.first(), CurrencyRates::none, clock), List.of(practice),
                new PositionWatch.Surroundings() {
                    @Override public ProductLinks links() { return world.service; }
                    @Override public Optional<ProductSituations> products() { return Optional.of(world.situations(clock)); }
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

    private void share(AccountId account, String price) {
        practised.add(new OwnPosition(account, "Übungskonto", SHARE, HOME, new BigDecimal("10"), null, new BigDecimal("80"), "EUR", new BigDecimal("88"), new BigDecimal(price),
                new BigDecimal("909"), new BigDecimal("109"), 13.6, null, null, NOW));
    }

    private TradePlan plan(InstrumentRef product, String stop, LocalDate deadline, StrategySpec... exits) {
        Thesis thesis = new Thesis("Erholung", null, NOW, "", "", "", "", List.of(), Direction.LONG, null, null, deadline, "", 0, Thesis.Origin.MANUAL);
        return plans.open(InstrumentRef.of(SHARE), thesis, TradePlan.OpenedFrom.CHART, new PlanChange(null, null, null, product, null, null, null, List.of(exits), null,
                new PlanLevels(new BigDecimal("99"), new BigDecimal(stop), new BigDecimal("120"), "USD", "NAS", null, null)));
    }

    private static StrategySpec rule(String id) {
        return new StrategySpec(id, 1, Map.of(), AggregationPeriod.ONE_DAY, null);
    }

    private WatchedPosition find(String key) {
        return watch.now().find(key).orElseThrow();
    }

    @Test void depotAndPracticeAccountStandInOneList() {
        world.holds("DEMO-W", "300", "1.00");
        share(PRACTICE, "100");
        PositionWatch.Board board = watch.look();
        assertTrue(board.complete() && board.depot());
        assertEquals(List.of("depot:DEMO-W", "UEBUNG-1:DEMO-A"), board.positions().stream().map(one -> one.position().key()).toList());
        assertEquals("Alles ruhig, du musst gerade nichts tun.", board.summary());

        WatchedPosition warrant = find("depot:DEMO-W");
        assertEquals(WARRANT_VENUE, warrant.position().listing());
        assertEquals(new BigDecimal("1.20"), warrant.position().price());
        assertEquals("USD", warrant.range().currency(), "it is looked at by its share");
        assertEquals(new BigDecimal("100"), warrant.range().now());
        assertEquals(new BigDecimal("300"), warrant.product().holding().orElseThrow().quantity());
    }

    @Test void withoutTheDepotNobodySaysThatItIsEmpty() {
        world.depot = null;
        PositionWatch.Board board = watch.look();
        assertFalse(board.depot());
        assertEquals("", board.summary());
    }

    @Test void theStopOfThePlanIsWatchedAtTheShare() {
        world.holds("DEMO-W", "300", "1.00");
        plan(InstrumentRef.of(WARRANT), "97", null);
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        world.quotes.put("NAS", ProductWorld.quote(HOME, "95.9", "96.1", "96", DataQuality.LIVE, NOW));
        PositionNote note = watch.look().positions().getFirst().state().orElseThrow();
        assertEquals("Die Aktie steht bei 96,00 $, dein Stopp liegt bei 97,00 $.", note.text());
        assertEquals("Eine Position braucht dich jetzt.", watch.now().summary());
    }

    @Test void anOrderAtTheBankCountsAtItsVenue() {
        world.holds("DEMO-W", "300", "1.00");
        orders.add(new BrokerOrder("1", "DEMO-W", "STU", OrderDraft.Side.SELL, "", new BigDecimal("300"), null, new BigDecimal("0.90"), "", OrderLifecycleStatus.UNTRIGGERED,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        orders.add(new BrokerOrder("2", "DEMO-W", "STU", OrderDraft.Side.BUY, "", new BigDecimal("300"), new BigDecimal("0.50"), null, "", OrderLifecycleStatus.ACTIVE,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        orders.add(new BrokerOrder("3", "DEMO-W", "FRA", OrderDraft.Side.SELL, "", new BigDecimal("300"), new BigDecimal("3"), null, "", OrderLifecycleStatus.ACTIVE,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        OwnPosition position = watch.look().positions().getFirst().position();
        assertEquals(new BigDecimal("0.90"), position.stop());
        assertEquals(null, position.target(), "waits at a venue nobody knows here");
        assertEquals(PositionRange.Origin.ORDER, find("depot:DEMO-W").range().stop().origin());
    }

    @Test void whoeverFollowsHearsAtOnceAndAfterEveryChange() {
        world.holds("DEMO-W", "300", "1.00");
        List<PositionWatch.Board> heard = new ArrayList<>();
        Subscription following = watch.follow(heard::add);
        assertFalse(heard.getFirst().complete(), "what is held is on show before anybody has thought about it");
        assertFalse(heard.getFirst().positions().getFirst().seen());
        assertTrue(heard.getLast().complete());
        assertTrue(heard.getLast().positions().getFirst().seen());

        int before = heard.size();
        plan(InstrumentRef.of(WARRANT), "97", null);
        assertEquals("Läuft nach Plan", heard.getLast().positions().getFirst().state().orElseThrow().title());
        assertTrue(heard.subList(before, heard.size()).stream().allMatch(board -> board.positions().getFirst().seen()), "never empty again");
        changed.run();
        world.streams.get("STU").accept(ProductWorld.quote(WARRANT_VENUE, "1.30", "1.32", null, DataQuality.LIVE, NOW));
        assertTrue(heard.size() > before + 2);

        following.close();
        before = heard.size();
        assertTrue(world.streams.isEmpty(), "nobody watches, so no price is followed");
        changed.run();
        plan(InstrumentRef.of(WARRANT), "98", null);
        assertEquals(before, heard.size());
    }

    @Test void theRulesOfAPlanAreAskedFromTimeToTime() {
        share(PRACTICE, "100");
        plan(null, "90", null, rule("e4-atr-trail"));
        raised = true;
        PositionNote note = watch.look().positions().getFirst().state().orElseThrow();
        assertEquals("Dein Plan sagt: verkaufen", note.title());
        assertEquals("„Ausstiegsregel“: Der Kurs ist zu weit gefallen.", note.text());
        watch.look();
        assertEquals(1, asked, "finished candles say nothing new every second");
        raised = false;
        now = NOW.plus(Duration.ofMinutes(6));
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        assertEquals(2, asked);
    }

    @Test void aPlanThatWasExtendedCountsAnew() {
        share(PRACTICE, "100");
        TradePlan plan = plan(null, "90", LocalDate.of(2026, 3, 4));
        now = NOW.plus(Duration.ofDays(2));
        assertEquals("Letzter geplanter Tag", watch.look().positions().getFirst().state().orElseThrow().title());
        now = NOW.plus(Duration.ofDays(3));
        assertEquals("Geplante Zeit ist um", watch.look().positions().getFirst().state().orElseThrow().title());
        Thesis longer = new Thesis("Erholung", null, NOW, "", "", "", "", List.of(), Direction.LONG, null, null, LocalDate.of(2026, 3, 20), "", 0, Thesis.Origin.MANUAL);
        plans.revise(plan.id(), new PlanChange(longer, null, null, null, null, null, null, null, null, null), "Es dauert länger");
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        assertEquals(LocalDate.of(2026, 3, 20), find("UEBUNG-1:DEMO-A").leave());
    }

    @Test void theSummaryCountsWhatMatters() {
        assertEquals("Nichts Dringendes. 2 Positionen solltest du dir ansehen.", board(PositionNote.Urgency.LOOK, PositionNote.Urgency.LOOK, PositionNote.Urgency.CALM).summary());
        assertEquals("2 Positionen brauchen dich jetzt.", board(PositionNote.Urgency.ACT, PositionNote.Urgency.LOOK, PositionNote.Urgency.ACT).summary());
        assertEquals("Nichts Dringendes. Eine Position solltest du dir ansehen.", board(PositionNote.Urgency.LOOK).summary());
    }

    private static PositionWatch.Board board(PositionNote.Urgency... states) {
        List<WatchedPosition> all = new ArrayList<>();
        for (PositionNote.Urgency state : states) {
            OwnPosition position = new OwnPosition(null, "", SHARE, HOME, BigDecimal.TEN, null, null, "EUR", null, null, null, null, null, null, null, null);
            all.add(new WatchedPosition(position, ProductLink.itself(SHARE), null, null, null, null, null, null,
                    List.of(new PositionNote(PositionNote.Topic.RUNNING, state, "Test", "", PositionNote.Step.NONE))));
        }
        return new PositionWatch.Board(all, true, true);
    }
}
