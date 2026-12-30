package demo.ui.fx.research.product;

import com.aresstack.aitrader.adapter.local.product.JsonProductLinkStore;
import com.aresstack.aitrader.adapter.local.product.JsonProductMemoryStore;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.KnockOutAlarms;
import com.aresstack.aitrader.application.product.ProductDirectory;
import com.aresstack.aitrader.application.product.ProductLines;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductLookup;
import com.aresstack.aitrader.application.product.ProductMemory;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.product.ProductSuccessors;
import com.aresstack.aitrader.application.product.ProductWatch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point of everything that ties a warrant, knock-out or certificate to its underlying: which security
 * moves it, its terms and how it stands.
 */
public final class ProductFeature {
    private static final Duration MINUTE = Duration.minutes(1);

    private ProductFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        TradingDesk desk = context.trading();
        AtomicBoolean connected = connected(context.connection());
        ProductLinks links = links(setup, connected);
        Holdings holdings = ChosenDepot.of(Holdings.of(desk.data()), context.accountOverview());
        ProductMemory memory = new ProductMemory(new JsonProductMemoryStore(setup.folder("product").resolve("settings.json")), setup.environment().worker());
        ProductSituations situations = new ProductSituations(links, holdings, desk.data(), desk.derivatives(),
                MarketDataModule.create(desk.environment(), desk.data()), context.listingPreference(), setup.environment());
        PriceLines charts = services.findOr(PriceLines.class, new PriceLines());
        ProductLines lines = new ProductLines(links, situations, holdings, () -> watched(context), services.findOr(CurrencyRates.class, CurrencyRates.none()),
                charts, memory, setup.environment());
        charts.register(lines);
        ProductSuccessors successors = new ProductSuccessors(() -> services.find(FittingProducts.class), situations, desk.derivatives(), desk.costs(), setup.environment());
        ProductDesk products = new ProductDesk(links, situations, successors, new ProductOrders(setup, links, situations, holdings), context.overview(),
                setup.environment().worker());
        services.provide(ProductLinks.class, links);
        services.provide(Holdings.class, holdings);
        services.provide(ProductSituations.class, situations);
        services.provide(ProductSuccessors.class, successors);
        services.provide(ProductLines.class, lines);
        services.provide(ProductDesk.class, products);
        services.provide(ProductMemory.class, memory);
        ProductActions.install(products, lines, services);
        services.provide(ProductWatch.class, watch(setup, products, memory, connected));
    }

    /** What the user hears of the products in their depot and in their practice accounts. */
    private static ProductWatch watch(ResearchSetup setup, ProductDesk products, ProductMemory memory, AtomicBoolean connected) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        TradingData data = context.trading().data();
        List<ProductWatch.Depot> depots = new ArrayList<>(List.of(new ProductWatch.Depot("", Holdings.of(data))));
        if (context.accountOverview() != null) {
            context.accountOverview().practice().ifPresent(practice -> depots.add(new ProductWatch.Depot("Übung", new PracticeHoldings(practice))));
        }
        ProductWatch watch = new ProductWatch(products.links(), products.situations(), depots, () -> services.find(UpcomingEvents.class).orElseGet(UpcomingEvents::none),
                data, connected::get, new KnockOutAlarms(() -> services.find(AlertDesk.class), memory), memory, setup.environment(),
                new ProductNotices(services.findOr(Notifications.class, new Notifications()), services, setup.environment().clock()));
        everyMinute(watch::look);
        return watch;
    }

    private static void everyMinute(Runnable task) {
        Timeline minutes = new Timeline(new KeyFrame(MINUTE, tick -> task.run()));
        minutes.setCycleCount(Timeline.INDEFINITE);
        minutes.play();
    }

    private static List<InstrumentRef> watched(DesktopContext context) {
        return context.watchlists().all().stream().flatMap(list -> list.entries().stream())
                .map(entry -> new InstrumentRef(entry.listing().instrumentId(), entry.wkn(), entry.isin(), entry.instrumentName())).toList();
    }

    /** Whether the broker answers, for any thread. */
    private static AtomicBoolean connected(ConnectionController connection) {
        AtomicBoolean connected = new AtomicBoolean(connection == null || connection.state() == ConnectionController.State.CONNECTED);
        if (connection != null) {
            connection.stateProperty().addListener((observable, before, state) -> connected.set(state == ConnectionController.State.CONNECTED));
        }
        return connected;
    }

    /** The broker answers only while connected; until then, and after a lost connection, the questions wait. */
    private static ProductDirectory links(ResearchSetup setup, AtomicBoolean connected) {
        TradingDesk desk = setup.context().trading();
        ConnectionController connection = setup.context().connection();
        ProductDirectory links = new ProductDirectory(
                new ProductLookup(desk.data(), desk.derivatives(), setup.context().listingPreference())::look,
                new JsonProductLinkStore(setup.folder("product").resolve("links.json")),
                setup.environment().worker(), setup.environment().clock(), connected::get);
        if (connection != null) connection.stateProperty().addListener((observable, before, state) -> {
            if (connected.get()) links.refresh();
        });
        everyMinute(links::refresh);
        return links;
    }
}
