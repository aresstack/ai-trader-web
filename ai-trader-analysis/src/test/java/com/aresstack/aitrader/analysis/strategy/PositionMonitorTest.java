package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.plan.PlanModule;
import com.aresstack.aitrader.application.trading.plan.PositionMonitor;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PositionStatus;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The position monitor with the real rules on synthetic account and price data: one sell
 * intention per position, never for reserved pieces, never on unreliable holdings.
 */
class PositionMonitorTest {
    private static final Instant MONDAY = Instant.parse("2026-03-02T08:30:00Z");
    private static final Instant THURSDAY = Instant.parse("2026-03-05T10:00:00Z");
    private static final String PRODUCT_ID = TradingFixtures.PRODUCT.instrumentId();

    private static final class MovingClock extends Clock {
        private Instant now = MONDAY;

        @Override public ZoneId getZone() { return TradingFixtures.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    /** Account, quote and daily bars of the demo product, all set by the test. */
    private static final class Data implements TradingData {
        AccountState account = AccountState.none(0);
        String[][] rows;
        String bid = "2.10";
        /** Closes of the share at its own venue, when a rule asks for them. */
        String[][] share;
        Listing venue = TradingFixtures.PRODUCT_LISTING;
        /** Dollars for one euro; without it nobody knows the rate. */
        String rate;
        final List<Consumer<AccountState>> followers = new ArrayList<>();

        void push(AccountState state) {
            account = state;
            List.copyOf(followers).forEach(follower -> follower.accept(state));
        }

        @Override public TradingMode mode() { return TradingMode.DEMO; }
        @Override public Optional<Instrument> instrument(InstrumentRef reference) { return Optional.empty(); }
        @Override public List<Listing> listings(InstrumentRef reference) {
            return List.of(reference.sameInstrument(TradingFixtures.PRODUCT) ? venue : TradingFixtures.UNDERLYING_LISTING);
        }
        @Override public QuoteSnapshot quote(Listing listing) { return TradingFixtures.quote(listing, bid, "2.12"); }
        @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) { return () -> { }; }
        @Override public BarSeries bars(Listing listing, HistoryRequest request) {
            return TradingFixtures.series(listing, AggregationPeriod.ONE_DAY,
                    TradingFixtures.candles(Instant.parse("2026-03-02T00:00:00Z"), AggregationPeriod.ONE_DAY, listing == TradingFixtures.UNDERLYING_LISTING ? share : rows));
        }
        @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) { return () -> { }; }
        @Override public TradingCalendar calendar(String exchangeId) { return TradingFixtures.calendar(); }
        @Override public PriceGrid priceGrid(Listing listing) { return TradingFixtures.centGrid(); }
        @Override public AccountState account() { return account; }
        @Override public Subscription followAccount(Consumer<AccountState> onState) {
            followers.add(onState);
            return () -> followers.remove(onState);
        }
        @Override public UnderlyingLink underlying(InstrumentRef product) { return TradingFixtures.link(product); }
        @Override public Optional<ProductSheet> productSheet(InstrumentRef product) { return Optional.empty(); }
        @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) {
            if (rate == null) return Sourced.unavailable("", "Test");
            BigDecimal dollars = new BigDecimal(rate);
            return Sourced.of(baseCurrency.equals("EUR") ? dollars : BigDecimal.ONE.divide(dollars, MathContext.DECIMAL64), MONDAY, "Test", DataQuality.LIVE);
        }
        @Override public OrderCostPort brokerCosts() { return OrderCostPort.unavailable("Test"); }
        @Override public List<DataPath> paths() { return List.of(); }
        @Override public void close() { }
    }

    /** Holdings as the cost planning defines them; everything else is not needed here. */
    private static final class Costs implements CostPlanning {
        boolean feeKnown = true;
        private final CostPlanning none = CostPlanning.unavailable("Test");

        @Override public FeeTariff tariff() { return none.tariff(); }
        @Override public FeeQuote fee(FeeRequest request) {
            return feeKnown ? FeeQuote.estimated(Money.eur("0"), "test", "test") : FeeQuote.unknown("", "Tarif nicht geprüft");
        }
        @Override public SalePlan planExit(SalePlanRequest request) { return none.planExit(request); }
        @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { return none.breakEven(request, quantity, openCost); }
        @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                               BigDecimal quantityStep, SalePlanRequest exits) {
            return none.sizeEntry(listing, purchase, ask, budget, minimumQuantity, quantityStep, exits);
        }
        @Override public Holdings holdings(AccountState account, String instrumentId) {
            BigDecimal total = account.positions().stream().filter(position -> instrumentId.equals(position.instrumentId()))
                    .map(AccountPosition::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (!account.reconciled()) {
                return new Holdings(account.account(), instrumentId, Holdings.Status.STALE, total, null, account.asOf(), "Orderstatus veraltet");
            }
            BigDecimal reserved = account.orders().stream().filter(order -> instrumentId.equals(order.instrumentId()))
                    .map(BrokerOrderState::reserved).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new Holdings(account.account(), instrumentId, Holdings.Status.RECONCILED, total, reserved, account.asOf(), "");
        }
        @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) {
            return none.check(draft, account, links, limits);
        }
        @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) { return List.of(); }
    }

    private final MovingClock clock = new MovingClock();
    private final Data data = new Data();
    private final Costs costs = new Costs();
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, clock);
    private final StrategyAnalysis strategies = StrategyModule.create(environment, new Ta4jIndicatorEngine());
    private final TradePlans plans = PlanModule.plans(environment, TradePlanStore.inMemory(), data);
    private PositionMonitor monitor;

    @AfterEach void close() {
        if (monitor != null) monitor.close();
    }

    private static String[][] closes(String... closes) {
        String[][] rows = new String[closes.length][];
        for (int i = 0; i < closes.length; i++) rows[i] = new String[] {closes[i], closes[i], closes[i], closes[i]};
        return rows;
    }

    private static AccountState account(String quantity, long generation, TradeActivity.OrderState orderState, BrokerOrderState... orders) {
        List<AccountPosition> positions = quantity == null ? List.of()
                : List.of(new AccountPosition(PRODUCT_ID, new BigDecimal(quantity), new BigDecimal("2.02"), null));
        return new AccountState(TradingFixtures.ACCOUNT, true, positions, orderState, List.of(orders), THURSDAY, generation);
    }

    /** A plan opened on Monday with the demo product, a percent stop and a partial profit, looked at on Thursday. */
    private TradePlan start(AccountState account, String... dailyCloses) {
        return start(TradingFixtures.UNDERLYING, account, dailyCloses);
    }

    private TradePlan start(InstrumentRef underlying, AccountState account, String... dailyCloses) {
        data.rows = closes(dailyCloses);
        data.account = account;
        TradePlan opened = plans.open(underlying, TradingFixtures.thesis(), TradePlan.OpenedFrom.FINDER);
        StrategySpec stop = Scenario.spec(StrategyIds.E4_PERCENT_STOP, AggregationPeriod.ONE_DAY);
        StrategySpec partial = Scenario.spec(StrategyIds.E1_PARTIAL_PROFIT, AggregationPeriod.ONE_DAY);
        TradePlan plan = plans.revise(opened.id(), new PlanChange(null, null, null, TradingFixtures.PRODUCT, TradingFixtures.discountCall(),
                null, null, List.of(stop, partial), null), "");
        clock.now = THURSDAY;
        monitor = PlanModule.monitor(environment, plans, data, costs, strategies);
        return plan;
    }

    private PositionStatus status(TradePlan plan) {
        return monitor.position(plan.id()).orElseThrow();
    }

    @Test void aStopBecomesExactlyOneMarketDraftAndStaysOne() {
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "1.40", "1.40");
        List<PositionStatus> heard = new ArrayList<>();
        monitor.onChange(heard::add);

        PositionStatus status = status(plan);
        assertEquals(List.of(OrderIntent.RISK_EXIT), status.signals().stream().map(ExitSignal::intent).toList());
        assertEquals(1, status.openLimits().size());
        PlannedOrder draft = status.openLimits().get(0);
        assertEquals(OrderDraft.Type.MARKET, draft.draft().type());
        assertEquals(OrderDraft.Side.SELL, draft.draft().side());
        assertEquals(0, new BigDecimal("1000").compareTo(draft.quantity()));
        assertEquals(plan.id(), draft.planId());
        assertEquals(TradingMode.DEMO, draft.mode());
        // 1,000 pieces at a bid of 2.10 against a stake of 2,020, fee known as zero.
        assertEquals(0, new BigDecimal("80").compareTo(status.unrealised().orElseThrow().amount()));
        assertTrue(status.realised().isEmpty(), "realised results come from executions, not from an estimate");

        // Ticks, a second look and a reconnect with a new account snapshot: still the same one draft.
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT));
        clock.now = THURSDAY.plus(Duration.ofMinutes(5));
        data.push(account("1000", 3, TradeActivity.OrderState.CURRENT));
        PositionStatus again = status(plan);
        assertEquals(List.of(draft), again.openLimits());
        assertEquals(1, again.signals().size());
        assertEquals(1, monitor.positions().size());
    }

    @Test void aRuleAboutTheCourseReadsTheShareOfThePlanAndOneAboutMoneyWhatIsHeld() {
        data.share = closes("100", "104", "98");
        data.rows = closes("2.02", "2.20", "2.10");
        data.account = account("1000", 1, TradeActivity.OrderState.CURRENT);
        TradePlan opened = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        StrategySpec tired = Scenario.spec(StrategyIds.E4_TIME_REVIEW, AggregationPeriod.ONE_DAY).with("days", BigDecimal.TWO).with("minMovePercent", new BigDecimal("5"));
        StrategySpec stop = Scenario.spec(StrategyIds.E4_PERCENT_STOP, AggregationPeriod.ONE_DAY).with("lossPercent", BigDecimal.TWO);
        PlanLevels levels = new PlanLevels(new BigDecimal("100"), new BigDecimal("90"), new BigDecimal("130"), TradingFixtures.UNDERLYING_LISTING.currency(), "", null, null);
        TradePlan plan = plans.revise(opened.id(), new PlanChange(null, null, null, TradingFixtures.PRODUCT, TradingFixtures.discountCall(), null, null,
                List.of(tired, stop), null, levels), "");
        clock.now = THURSDAY;
        monitor = PlanModule.monitor(environment, plans, data, costs, strategies);
        // The share has gained four percent at best and stands two below its price at the purchase, the warrant is above its own.
        assertEquals(List.of(OrderIntent.TIME_EXIT), status(plan).signals().stream().map(ExitSignal::intent).toList());

        data.rows = closes("2.02", "2.20", "1.90");
        clock.now = THURSDAY.plus(Duration.ofMinutes(5));
        assertEquals(List.of(OrderIntent.TIME_EXIT, OrderIntent.RISK_EXIT), status(plan).signals().stream().map(ExitSignal::intent).toList());
    }

    @Test void aDepotInEurosIsNotMixedUpWithAVenueInDollars() {
        Listing home = TradingFixtures.PRODUCT_LISTING;
        data.venue = new Listing(home.id(), home.instrumentId(), home.exchangeId(), "Demo New York", "USD", BigDecimal.ONE);
        data.rate = "1.25";
        data.bid = "2.65";
        // 2.02 euros are 2.525 dollars: 2.60 is a gain, although a stop at a loss of ten percent would lie at 1.82 of either.
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.CURRENT), "2.52", "2.60", "2.60");
        assertTrue(status(plan).signals().isEmpty());
        // 2,650 dollars are 2,120 euros, 2,020 were paid.
        assertEquals(Money.eur("100.00").amount().stripTrailingZeros(), status(plan).unrealised().orElseThrow().amount().stripTrailingZeros());
        assertEquals("EUR", status(plan).unrealised().orElseThrow().currency());

        data.rows = closes("2.52", "1.75", "1.75");
        clock.now = THURSDAY.plus(Duration.ofMinutes(5));
        assertEquals(List.of(OrderIntent.RISK_EXIT), status(plan).signals().stream().map(ExitSignal::intent).toList());

        data.rate = null;
        clock.now = THURSDAY.plus(Duration.ofMinutes(10));
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT));
        assertTrue(status(plan).unrealised().isEmpty(), "without a rate nothing is claimed");
    }

    @Test void reservedPiecesAreNeverOfferedTwice() {
        BrokerOrderState working = TradingFixtures.sellOrder("O-1", "600", "0", OrderLifecycleStatus.ACTIVE, false);
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.CURRENT, working), "2.02", "1.40", "1.40");
        assertEquals(0, new BigDecimal("400").compareTo(status(plan).openLimits().get(0).quantity()));

        // The whole position rests in a working order: no second order for the same pieces.
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT, TradingFixtures.sellOrder("O-1", "1000", "0", OrderLifecycleStatus.ACTIVE, false)));
        PositionStatus reserved = status(plan);
        assertTrue(reserved.openLimits().isEmpty());
        assertTrue(Finding.contains(reserved.findings(), Finding.Codes.OVERSELL));
        assertEquals(1, reserved.signals().size(), "the signal stays visible");
    }

    @Test void unreliableHoldingsGiveNoDraftAndNoFreePieces() {
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.STALE), "2.02", "1.40", "1.40");
        PositionStatus status = status(plan);
        assertEquals(Holdings.Status.STALE, status.holdings().status());
        assertTrue(status.holdings().free().isEmpty());
        assertTrue(status.openLimits().isEmpty());
        assertTrue(Finding.contains(status.findings(), Finding.Codes.HOLDINGS_UNRELIABLE));
        assertFalse(status.signals().isEmpty(), "the stop is still reported");

        // After the reconnect the account is reconciled again and the draft appears.
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT));
        assertEquals(1, status(plan).openLimits().size());
    }

    @Test void aRefutedThesisOutranksAProfitDraftAndALaterProfitSignalDoesNotReplaceIt() {
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "2.03", "2.04");
        assertTrue(status(plan).signals().isEmpty());
        assertTrue(status(plan).nextCheck().isPresent(), "deadline and holding time are scheduled");

        ExitSignal profit = new ExitSignal(plan.id(), null, "", OrderIntent.PARTIAL_PROFIT, new BigDecimal("500"), THURSDAY, true, List.of(), List.of());
        ExitDecision first = monitor.raise(profit);
        assertEquals(OrderDraft.Type.LIMIT, first.draft().orElseThrow().draft().type());
        assertEquals(0, new BigDecimal("2.10").compareTo(first.draft().orElseThrow().draft().limit()));
        assertEquals(1, status(plan).openLimits().size());

        // The user declares the thesis refuted: the rule raises a thesis exit by itself.
        plans.revise(plan.id(), PlanChange.state(ThesisState.REFUTED), "Prognose gesenkt");
        PositionStatus refuted = status(plan);
        assertEquals(1, refuted.openLimits().size(), "one sell intention for the same pieces");
        assertEquals(OrderIntent.THESIS_EXIT, refuted.openLimits().get(0).intent());
        assertEquals(OrderDraft.Type.MARKET, refuted.openLimits().get(0).draft().type());

        ExitDecision later = monitor.raise(new ExitSignal(plan.id(), null, "", OrderIntent.PROFIT_TARGET, null, THURSDAY.plusSeconds(60), true, List.of(), List.of()));
        assertEquals(OrderIntent.THESIS_EXIT, later.winner().orElseThrow().intent());
        assertEquals(OrderIntent.THESIS_EXIT, status(plan).openLimits().get(0).intent());
    }

    @Test void aClosedPositionHasNoSignalsAndUnknownFeesGiveNoNetValue() {
        TradePlan plan = start(account(null, 1, TradeActivity.OrderState.CURRENT), "2.02", "1.40", "1.40");
        PositionStatus flat = status(plan);
        assertTrue(flat.holdings().confirmedFlat());
        assertTrue(flat.signals().isEmpty());
        assertTrue(flat.openLimits().isEmpty());
        assertTrue(flat.unrealised().isEmpty());

        costs.feeKnown = false;
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT));
        PositionStatus open = status(plan);
        assertTrue(open.unrealised().isEmpty(), "no net value without known fees");
        assertTrue(Finding.contains(open.findings(), Finding.Codes.FEE_UNKNOWN));
        // The risk exit is drafted all the same: a cost question never holds it back.
        assertEquals(OrderIntent.RISK_EXIT, open.openLimits().get(0).intent());
    }

    @Test void plansWithoutProductOrClosedPlansAreNotWatched() {
        TradePlan plan = start(account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "2.03");
        plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.CHART);
        assertEquals(1, monitor.positions().size());
        plans.revise(plan.id(), PlanChange.state(ThesisState.CLOSED), "Position verkauft");
        assertTrue(monitor.positions().isEmpty());
        assertTrue(monitor.position(new PlanId("unbekannt")).isEmpty());
    }

    // ── Event calendar ──────────────────────────────────────────

    private static final InstrumentRef LISTED = new InstrumentRef("DEMO-A", "DEMOA1", "XX0000000017", "Demo Industrie AG");

    private static MarketEvent report(LocalDate day, Instant observedAt) {
        return MarketEvent.earnings(EventSubject.company("DEMA", "XX0000000017", "Demo Industrie AG"),
                EventTiming.us(day, MarketPhase.AFTER_CLOSE), EventStatus.UNKNOWN, new EventSource("Testquelle", "", observedAt));
    }

    private static long count(PositionStatus status, String code) {
        return status.findings().stream().filter(finding -> finding.code().equals(code)).count();
    }

    @Test void aReportInsideTheHoldingTimeIsAHintAndAMovedDateGivesExactlyOneMoreWithoutHoldingBackTheSale() {
        EventCalendar calendar = new EventCalendar(clock);
        // The plan runs from Monday 2026-03-02 to its deadline on 2026-03-23.
        calendar.record(List.of(report(LocalDate.of(2026, 3, 10), MONDAY)));
        EventWatch watch = new EventWatch(calendar);
        TradePlan plan = start(LISTED, account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "1.40", "1.40");
        assertTrue(PlanModule.watchEvents(monitor, watch));

        PositionStatus before = status(plan);
        assertEquals(1, count(before, "PLAN_REPORT_IN_HOLDING"));
        assertEquals(0, count(before, "PLAN_EVENT_CHANGED"));
        assertEquals(OrderIntent.RISK_EXIT, before.openLimits().get(0).intent());

        // The report moves behind the deadline; the same observation arrives three times.
        clock.now = THURSDAY.plus(Duration.ofMinutes(5));
        for (int i = 0; i < 3; i++) calendar.record(List.of(report(LocalDate.of(2026, 3, 30), clock.now)));
        PositionStatus after = status(plan);
        assertEquals(1, count(after, "PLAN_EVENT_CHANGED"));
        assertEquals(0, count(after, "PLAN_REPORT_IN_HOLDING"), "the current date lies outside");
        // Looking again repeats the same hint and adds none.
        data.push(account("1000", 2, TradeActivity.OrderState.CURRENT));
        assertEquals(1, count(status(plan), "PLAN_EVENT_CHANGED"));
        // The sale is drafted as before and no hint is a refusal.
        assertEquals(before.openLimits(), status(plan).openLimits());
        assertTrue(status(plan).findings().stream().noneMatch(finding -> finding.severity() == Finding.Severity.BLOCKING));

        // A second postponement back into the holding time is a second hint.
        clock.now = THURSDAY.plus(Duration.ofMinutes(10));
        calendar.record(List.of(report(LocalDate.of(2026, 3, 17), clock.now)));
        PositionStatus back = status(plan);
        assertEquals(2, count(back, "PLAN_EVENT_CHANGED"));
        assertEquals(1, count(back, "PLAN_REPORT_IN_HOLDING"));
        assertEquals(OrderIntent.RISK_EXIT, back.openLimits().get(0).intent());
    }

    @Test void aGuessedReportIsSaidAsAGuess() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company("DEMA", "XX0000000017", "Demo Industrie AG"),
                EventTiming.us(LocalDate.of(2026, 3, 27), MarketPhase.UNKNOWN), EventStatus.ESTIMATED, new EventSource("Testquelle", "", MONDAY))));
        TradePlan plan = start(LISTED, account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "1.40", "1.40");
        PlanModule.watchEvents(monitor, new EventWatch(calendar));
        assertEquals(List.of("Ein Berichtstermin liegt möglicherweise im geplanten Haltezeitraum (voraussichtlich um den 27.03.2026, geschätzt von Testquelle)."),
                status(plan).findings().stream().filter(finding -> finding.code().equals("PLAN_REPORT_IN_HOLDING")).map(Finding::message).toList(), "four days after the plan's end");
    }

    @Test void withoutAKnownReportOrWithoutIsinTheRiskIsUnknownNotAbsent() {
        EventWatch watch = new EventWatch(new EventCalendar(clock));
        TradePlan plan = start(LISTED, account("1000", 1, TradeActivity.OrderState.CURRENT), "2.02", "2.03");
        assertEquals(0, count(status(plan), "PLAN_REPORT_UNKNOWN"), "not connected, no statement");
        PlanModule.watchEvents(monitor, watch);
        assertEquals(1, count(status(plan), "PLAN_REPORT_UNKNOWN"));
        assertEquals(0, count(status(plan), "PLAN_REPORT_IN_HOLDING"));

        // An underlying without ISIN cannot be matched against the calendar at all.
        TradePlan other = plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.FINDER);
        plans.revise(other.id(), new PlanChange(null, null, null, TradingFixtures.PRODUCT, TradingFixtures.discountCall(), null, null, List.of(), null), "");
        assertEquals(1, count(status(other), "PLAN_REPORT_UNKNOWN"));
    }
}
