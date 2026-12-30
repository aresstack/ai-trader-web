package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.PositionMonitor;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * A desk of stand-ins for view tests: the shared fixtures as data supply, plans kept in memory
 * and whatever cost planning, monitor or analysis a test passes. Everything runs on the calling
 * thread with the fixtures' fixed clock.
 */
public final class TradingTestDesk {
    public static final Instrument UNDERLYING = new Instrument(TradingFixtures.UNDERLYING.instrumentId(), TradingFixtures.UNDERLYING.name(),
            "XETRA", "EUR", "", TradingFixtures.UNDERLYING.wkn(), BigDecimal.ONE, List.of("XETRA"), "DEMOA", "Aktie");
    public static final Instrument PRODUCT = new Instrument(TradingFixtures.PRODUCT.instrumentId(), TradingFixtures.PRODUCT.name(),
            TradingFixtures.VENUE, "EUR", "", TradingFixtures.PRODUCT.wkn(), BigDecimal.ONE, List.of(TradingFixtures.VENUE), "DEMO01",
            "Optionsschein", TradingFixtures.ISSUER);

    private TradingTestDesk() {
    }

    static TradingEnvironment environment() {
        return TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    }

    static TradingDesk desk(TradingData data, CostPlanning costs, TradePlans plans) {
        return desk(data, costs, plans, PositionMonitor.unavailable(), StrategyAnalysis.unavailable("Nicht Teil dieses Tests."),
                DerivativeAnalysis.unavailable("Nicht Teil dieses Tests."), TradeHistory.unavailable("Nicht Teil dieses Tests."),
                Evaluation.unavailable("Nicht Teil dieses Tests."));
    }

    static TradingDesk desk(TradingData data, CostPlanning costs, TradePlans plans, PositionMonitor monitor, StrategyAnalysis strategies,
                            DerivativeAnalysis derivatives, TradeHistory history, Evaluation evaluation) {
        return new TradingDesk(environment(), data, costs, derivatives, strategies, plans, monitor, history, evaluation);
    }

    /** The fixtures as a data supply: one underlying, one product with a quote, one account. */
    static final class Data implements TradingData {
        private final List<Consumer<AccountState>> accountListeners = new CopyOnWriteArrayList<>();
        private final List<Consumer<QuoteSnapshot>> quoteListeners = new CopyOnWriteArrayList<>();
        private AccountState account = AccountState.none(0);
        private QuoteSnapshot productQuote = TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, "2.10", "2.12");
        BarSeries bars;

        /** The reference position in the selected account, reconciled, with the given own orders. */
        void holdReferencePosition(String quantity, BrokerOrderState... orders) {
            account = new AccountState(TradingFixtures.ACCOUNT, true,
                    List.of(new AccountPosition(TradingFixtures.PRODUCT.instrumentId(), TradingFixtures.n(quantity),
                            TradingFixtures.n(TradingFixtures.REFERENCE_PRICE), null)),
                    TradeActivity.OrderState.CURRENT, List.of(orders), TradingFixtures.NOW, account.generation() + 1);
            accountListeners.forEach(listener -> listener.accept(account));
        }

        void quote(String bid, String ask) {
            productQuote = TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, bid, ask);
            quoteListeners.forEach(listener -> listener.accept(productQuote));
        }

        void staleQuote(String bid, String ask) {
            productQuote = TradingFixtures.staleQuote(TradingFixtures.PRODUCT_LISTING, bid, ask);
            quoteListeners.forEach(listener -> listener.accept(productQuote));
        }

        @Override public TradingMode mode() { return TradingMode.DEMO; }

        @Override public Optional<Instrument> instrument(InstrumentRef reference) {
            if (TradingFixtures.PRODUCT.sameInstrument(reference)) return Optional.of(PRODUCT);
            if (TradingFixtures.UNDERLYING.sameInstrument(reference)) return Optional.of(UNDERLYING);
            return Optional.empty();
        }

        @Override public List<Listing> listings(InstrumentRef reference) {
            if (TradingFixtures.PRODUCT.sameInstrument(reference)) return List.of(TradingFixtures.PRODUCT_LISTING);
            if (TradingFixtures.UNDERLYING.sameInstrument(reference)) return List.of(TradingFixtures.UNDERLYING_LISTING);
            return List.of();
        }

        @Override public QuoteSnapshot quote(Listing listing) {
            return listing.equals(TradingFixtures.PRODUCT_LISTING) ? productQuote : TradingFixtures.quote(listing, "100", "100.10");
        }

        @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
            onQuote.accept(quote(listing));
            if (!listing.equals(TradingFixtures.PRODUCT_LISTING)) return () -> { };
            quoteListeners.add(onQuote);
            return () -> quoteListeners.remove(onQuote);
        }

        @Override public BarSeries bars(Listing listing, HistoryRequest request) {
            return bars != null ? bars : TradingFixtures.series(listing, request.period(), List.of());
        }

        @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
            onSeries.accept(bars(listing, request));
            return () -> { };
        }

        @Override public TradingCalendar calendar(String exchangeId) { return TradingFixtures.calendar(); }
        @Override public PriceGrid priceGrid(Listing listing) { return TradingFixtures.centGrid(); }
        @Override public AccountState account() { return account; }

        @Override public Subscription followAccount(Consumer<AccountState> onState) {
            onState.accept(account);
            accountListeners.add(onState);
            return () -> accountListeners.remove(onState);
        }

        @Override public UnderlyingLink underlying(InstrumentRef product) { return TradingFixtures.link(product); }
        @Override public Optional<ProductSheet> productSheet(InstrumentRef product) { return Optional.empty(); }
        @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) { return Sourced.unavailable("Demo", "Kein Wechselkurs."); }
        @Override public OrderCostPort brokerCosts() { return OrderCostPort.unavailable("Keine Kostenauskunft im Test."); }
        @Override public List<DataPath> paths() { return List.of(); }
        @Override public void close() { }

        int accountListenerCount() {
            return accountListeners.size();
        }
    }

    /** Versioned plans kept in memory; every revision appends a version. */
    static final class Plans implements TradePlans {
        private final TradePlanStore store = TradePlanStore.inMemory();
        private final List<Consumer<TradePlan>> listeners = new CopyOnWriteArrayList<>();
        private int next = 1;
        private Instant now = TradingFixtures.NOW;

        @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from) {
            PlanVersion first = new PlanVersion(1, tick(), "", thesis, null, "", null, null, null, null, null, null, TradingContracts.VERSION);
            TradePlan plan = new TradePlan(new PlanId("PLAN-" + next++), Optional.of(TradingFixtures.UNDERLYING_ID), underlyingInstrument,
                    TradingMode.DEMO, from, List.of(first));
            return publish(plan);
        }

        /** Like the real plans: one version that holds everything it was opened with. */
        @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from, PlanChange with) {
            PlanVersion first = new PlanVersion(1, tick(), "Plan angelegt", thesis, null, with.chartDeviation(), Optional.ofNullable(with.product()),
                    Optional.ofNullable(with.productTerms()), Optional.ofNullable(with.profile()), Optional.ofNullable(with.entry()), with.exits(), with.limits(),
                    TradingContracts.VERSION, Optional.ofNullable(with.levels()));
            return publish(new TradePlan(new PlanId("PLAN-" + next++), Optional.of(TradingFixtures.UNDERLYING_ID), underlyingInstrument, TradingMode.DEMO, from, List.of(first)));
        }

        @Override public TradePlan revise(PlanId id, PlanChange change, String reason) {
            TradePlan plan = plan(id).orElseThrow();
            if (reason == null || reason.isBlank()) throw new IllegalArgumentException("Eine Änderung braucht einen Grund.");
            PlanVersion current = plan.current();
            PlanVersion version = new PlanVersion(current.number() + 1, tick(), reason,
                    change.thesis() != null ? change.thesis() : current.thesis(), change.state() != null ? change.state() : current.state(),
                    change.chartDeviation() != null ? change.chartDeviation() : current.chartDeviation(),
                    change.product() != null ? Optional.of(change.product()) : current.product(),
                    change.productTerms() != null ? Optional.of(change.productTerms()) : current.productTerms(),
                    change.profile() != null ? Optional.of(change.profile()) : current.profile(),
                    change.entry() != null ? Optional.of(change.entry()) : current.entry(),
                    change.exits() != null ? change.exits() : current.exits(), change.limits() != null ? change.limits() : current.limits(),
                    TradingContracts.VERSION, change.levels() != null ? Optional.of(change.levels()) : current.levels());
            return publish(plan.with(version));
        }

        private Instant tick() {
            now = now.plusSeconds(60);
            return now;
        }

        private TradePlan publish(TradePlan plan) {
            store.save(plan);
            listeners.forEach(listener -> listener.accept(plan));
            return plan;
        }

        @Override public Optional<TradePlan> plan(PlanId id) {
            return store.load().stream().filter(plan -> plan.id().equals(id)).findFirst();
        }

        @Override public List<TradePlan> plans() {
            List<TradePlan> plans = new ArrayList<>(store.load());
            plans.sort((left, right) -> right.current().createdAt().compareTo(left.current().createdAt()));
            return plans;
        }

        @Override public Subscription onChange(Consumer<TradePlan> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }
}
