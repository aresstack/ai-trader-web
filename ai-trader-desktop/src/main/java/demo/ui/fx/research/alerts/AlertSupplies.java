package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.alerts.AverageCondition;
import com.aresstack.aitrader.analysis.alerts.DrawingCondition;
import com.aresstack.aitrader.analysis.alerts.DrawnLines;
import com.aresstack.aitrader.analysis.alerts.RsiCondition;
import com.aresstack.aitrader.analysis.alerts.SignalCondition;
import com.aresstack.aitrader.analysis.evidence.PatternCondition;
import com.aresstack.aitrader.application.SecurityInformation;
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
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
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
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Connects the alarms with what the rest of the program knows: the depot, the orders, the calendar, the products,
 * the news. Every partner is asked at the moment it is needed, so none has to be there before the alarms.
 */
final class AlertSupplies implements AutoCloseable {
    private final DesktopContext context;
    private final ResearchServices services;
    private final Clock clock;
    /** What was paid for each position, copied whenever the depot changes; conditions are judged on other threads. */
    private volatile Map<String, Money> paid = Map.of();
    private volatile Subscription orders = () -> { };

    AlertSupplies(DesktopContext context, ResearchServices services, Clock clock) {
        this.context = context;
        this.services = services;
        this.clock = clock;
        if (context.accountOverview() == null) return;
        onFx(() -> {
            context.accountOverview().portfolioProperty().addListener((observable, before, now) -> depot(now));
            depot(context.accountOverview().portfolioProperty().get());
        });
    }

    private void depot(AccountPortfolio portfolio) {
        // While the depot is loaded anew it is empty for a moment; what was paid has not changed by that.
        if (portfolio == null) return;
        Map<String, Money> prices = new HashMap<>();
        String currency = portfolio.currency() == null || portfolio.currency().isBlank() ? "EUR" : portfolio.currency();
        for (AccountPosition position : portfolio.positions()) {
            if (position.averageCost() != null && position.quantity() != null && position.quantity().signum() != 0) {
                prices.put(position.instrumentId(), new Money(position.averageCost(), currency));
            }
        }
        paid = Map.copyOf(prices);
    }

    /** What the user paid for a security on average; empty when they hold none. */
    Optional<Money> entry(Instrument instrument) {
        return instrument == null ? Optional.empty() : Optional.ofNullable(paid.get(instrument.id()));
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
                .register(new NewsCondition.Kind()).register(new InsiderCondition.Kind()).register(new AnalystCondition.Kind())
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
                .source(new AnalystRatings(this::analysts, this::subject));
        if (context.orders() == null) return;
        orders = context.orders().feed().subscribe(state -> {
            if (state.changes().isEmpty()) return;
            // Names are looked up at the broker, and the feed must not be kept waiting.
            context.worker().execute(() -> desk.happened(OwnOrders.executed(state, this::name, currency(), clock.instant())));
        });
    }

    private String name(String instrumentId) {
        try {
            return context.overview().instrument(instrumentId).map(Instrument::name).orElse("");
        } catch (RuntimeException unknown) {
            return "";
        }
    }

    private static String currency() {
        return "EUR";
    }

    private List<NewsHeadline> headlines(Instant since, Instrument about) {
        CombinedNews news = MarketIntel.get().news();
        if (news == null) throw new IllegalStateException("Keine Nachrichtenquelle.");
        return news.load(context.news(), since, about).headlines();
    }

    private Optional<AnalystOpinions> analysts(String isin) {
        SecurityInformation information = context.securityInfo();
        if (information == null) throw new IllegalStateException("Keine Quelle für Analystenbewertungen.");
        try {
            information.ensureAnalysts(isin);
        } catch (RuntimeException unread) {
            // What was read earlier still tells what is old.
            if (information.analysts(isin).isEmpty()) throw unread;
        }
        return information.analysts(isin);
    }

    @Override public void close() {
        orders.close();
    }

    private static void onFx(Runnable task) {
        if (Platform.isFxApplicationThread()) task.run();
        else Platform.runLater(task);
    }
}
