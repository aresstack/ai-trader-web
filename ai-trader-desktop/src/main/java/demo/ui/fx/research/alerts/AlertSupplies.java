package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.alerts.AverageCondition;
import com.aresstack.aitrader.analysis.alerts.DrawingCondition;
import com.aresstack.aitrader.analysis.alerts.DrawnLines;
import com.aresstack.aitrader.analysis.alerts.RsiCondition;
import com.aresstack.aitrader.analysis.alerts.SignalCondition;
import com.aresstack.aitrader.analysis.evidence.PatternCondition;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.sources.AnalystRatings;
import com.aresstack.aitrader.application.alerts.sources.ComingDates;
import com.aresstack.aitrader.application.alerts.sources.Headlines;
import com.aresstack.aitrader.application.alerts.sources.InsiderReports;
import com.aresstack.aitrader.application.alerts.sources.OwnOrders;
import com.aresstack.aitrader.application.alerts.sources.ProductBarriers;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.EntryCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NearOrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ScreenerCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import com.aresstack.aitrader.domain.alerts.conditions.VolumeCondition;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Connects the alarms with what the rest of the program knows: the depot, the orders, the calendar, the products,
 * the news. Every partner is asked at the moment it is needed, so none has to be there before the alarms.
 */
final class AlertSupplies implements AutoCloseable {
    /** Both kinds of depots count in euros. */
    static final String CURRENCY = "EUR";
    /** The bank reports an execution a moment after it happened, and its clock need not agree with ours. */
    private static final Duration DELAY = Duration.ofMinutes(10);

    private final DesktopContext context;
    private final ResearchServices services;
    private final Clock clock;
    private volatile Subscription orders = () -> { };

    AlertSupplies(DesktopContext context, ResearchServices services, Clock clock) {
        this.context = context;
        this.services = services;
        this.clock = clock;
    }

    /**
     * What the user paid for a security on average, in the depot of the bank or else in a practice account; empty when
     * they hold none. It does not matter which of them the windows show, or an alarm would move with that choice.
     */
    Optional<Money> entry(Instrument instrument) {
        if (instrument == null) return Optional.empty();
        return context.trading().data().account().positions().stream().filter(position -> instrument.id().equals(position.instrumentId())
                        && position.averageCost() != null && position.quantity() != null && position.quantity().signum() != 0).findFirst()
                .map(AccountPosition::averageCost).or(() -> practised(instrument)).map(price -> new Money(price, CURRENCY));
    }

    private Optional<BigDecimal> practised(Instrument instrument) {
        PracticeBroker broker = practice().orElse(null);
        if (broker == null) return Optional.empty();
        return broker.ownAccounts().stream().flatMap(account -> broker.positions(account).stream()).filter(position -> position.instrument().id().equals(instrument.id()))
                .findFirst().map(PracticePosition::averageCost);
    }

    /** The user's practice accounts; empty where the program has none. */
    Optional<PracticeBroker> practice() {
        return context.accountOverview() == null ? Optional.empty() : context.accountOverview().practice();
    }

    /** An amount in the currency of a venue, at the rate of now; empty while there is none. */
    Optional<Money> in(Money amount, String currency) {
        return amount.currency().equalsIgnoreCase(currency) ? Optional.of(amount)
                : services.findOr(CurrencyRates.class, CurrencyRates.none()).convert(amount, currency);
    }

    private EntryCondition.Entries entries() {
        return new EntryCondition.Entries() {
            @Override public Optional<Money> entry(Instrument instrument) {
                return AlertSupplies.this.entry(instrument);
            }

            @Override public Optional<Money> in(Money paid, String currency) {
                return AlertSupplies.this.in(paid, currency);
            }
        };
    }

    /** The security that moves this one: the underlying of a product, else the very one. */
    Instrument subject(Instrument instrument) {
        return links().subject(instrument);
    }

    ProductLinks links() {
        return services.findOr(ProductLinks.class, ProductLinks.none());
    }

    /** What the program can watch for, in the order in which it is offered. */
    AlertKinds kinds() {
        return new AlertKinds().register(new PriceCondition.Kind()).register(new ChangeCondition.Kind()).register(new TrailingCondition.Kind())
                .register(new EntryCondition.Kind(entries())).register(new ExtremeCondition.Kind()).register(new VolumeCondition.Kind())
                .register(new AverageCondition.Kind(this::evidence)).register(new RsiCondition.Kind(this::evidence))
                .register(new SignalCondition.Kind(this::evidence)).register(new PatternCondition.Kind(this::evidence))
                .register(new DrawingCondition.Kind(new DrawnLines(HistoricalChartView.sharedDrawingStore(), clock.getZone()), clock))
                .register(new KnockOutCondition.Kind(new ProductBarriers(this::links)))
                .register(new NearOrderCondition.Kind(new OwnOrders(() -> context.orders() == null ? List.of() : context.orders().feed().state().orders())))
                .register(new OrderCondition.Kind())
                .register(new NewsCondition.Kind()).register(new InsiderCondition.Kind(this::reporting)).register(new AnalystCondition.Kind())
                .register(new DateCondition.Kind(new ComingDates(() -> services.find(EventCalendar.class), this::links, clock.getZone())))
                .register(new ScreenerCondition.Kind(() -> services.find(AlertSearches.class).map(AlertSearches::choices).orElse(List.of())))
                .register(new TimeCondition.Kind(clock));
    }

    private Evidence evidence() {
        return services.findOr(Evidence.class, Evidence.none());
    }

    /** Lets the desk hear of what happens outside the prices. */
    void feed(AlertDesk desk) {
        desk.source(new Headlines(this::headlines, this::subject, clock))
                .source(new InsiderReports(() -> services.find(InsiderTrades.class), this::subject))
                .source(new AnalystRatings(context::securityInfo, this::subject, clock));
    }

    /** Tells the desk of executed orders. Called once the kept alarms are there: the first list of orders is compared with what they know. */
    void followOrders(AlertDesk desk) {
        if (context.orders() != null) orders = context.orders().feed().subscribe(state -> orders(desk, state));
    }

    /**
     * What is executed is told as it comes in. A list that has just been loaded, after a login or an interruption, also
     * holds what nobody has seen happen: everything since the orders were heard of last.
     */
    private void orders(AlertDesk desk, OwnOrderFeed.State state) {
        if (!state.status().hasOrders() || state.status() == OwnOrderFeed.Status.INTERRUPTED) return;
        Instant now = clock.instant();
        Map<BrokerOrder, Instant> executed = new LinkedHashMap<>();
        if (!state.changes().isEmpty()) OwnOrders.executed(state).forEach(order -> executed.put(order, now));
        else desk.answeredUntil(Happening.ORDERS).ifPresent(until ->
                OwnOrders.executedSince(until.minus(DELAY), state).forEach(order -> executed.put(order, OwnOrders.executedAt(order))));
        // Names are looked up at the broker, and the feed must not be kept waiting.
        context.worker().execute(() -> desk.answered(Happening.ORDERS,
                executed.entrySet().stream().map(one -> OwnOrders.happening(one.getKey(), one.getValue(), this::name, CURRENCY)).toList()));
    }

    private String name(String instrumentId) {
        try {
            return context.overview().instrument(instrumentId).map(Instrument::name).orElse("");
        } catch (RuntimeException unknown) {
            return "";
        }
    }

    private List<NewsHeadline> headlines(Instant since, Instrument about) {
        CombinedNews news = MarketIntel.get().news();
        if (news == null) throw new IllegalStateException("Keine Nachrichtenquelle.");
        return news.load(context.news(), since, about).headlines();
    }

    /**
     * The reports come from the American supervision: whoever is not listed there has none. A product of which nobody
     * knows yet what it is about may turn out to be on an American share.
     */
    private boolean reporting(Instrument instrument) {
        ProductLink link = links().find(instrument);
        Instrument company = link.subject();
        return link.product() && link.underlying().isEmpty() || company.isin().toUpperCase(Locale.ROOT).startsWith("US")
                || services.find(InsiderTrades.class).map(trades -> trades.symbolOf(company).known()).orElse(true);
    }

    @Override public void close() {
        orders.close();
    }
}
