package demo.ui.fx.research.product;

import com.aresstack.aitrader.adapter.local.product.JsonProductLinkStore;
import com.aresstack.aitrader.application.product.ProductDirectory;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductLookup;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point of everything that ties a warrant, knock-out or certificate to its underlying: which security
 * moves it, its terms and how it stands.
 */
public final class ProductFeature {
    private static final Duration RETRY = Duration.minutes(1);

    private ProductFeature() {
    }

    public static void install(ResearchSetup setup) {
        TradingDesk desk = setup.context().trading();
        ProductLinks links = links(setup);
        setup.services().provide(ProductLinks.class, links);
        setup.services().provide(ProductSituations.class, new ProductSituations(links, desk.data(), desk.derivatives(),
                MarketDataModule.create(desk.environment(), desk.data()), setup.context().listingPreference(), setup.environment()));
    }

    /** The broker answers only while connected; until then, and after a lost connection, the questions wait. */
    private static ProductDirectory links(ResearchSetup setup) {
        TradingDesk desk = setup.context().trading();
        ConnectionController connection = setup.context().connection();
        AtomicBoolean connected = new AtomicBoolean(connection == null || connection.state() == ConnectionController.State.CONNECTED);
        ProductDirectory links = new ProductDirectory(
                new ProductLookup(desk.data(), desk.derivatives(), setup.context().listingPreference())::look,
                new JsonProductLinkStore(setup.folder("product").resolve("links.json")),
                setup.environment().worker(), setup.environment().clock(), connected::get);
        if (connection != null) connection.stateProperty().addListener((observable, before, state) -> {
            connected.set(state == ConnectionController.State.CONNECTED);
            if (connected.get()) links.refresh();
        });
        Timeline retry = new Timeline(new KeyFrame(RETRY, tick -> links.refresh()));
        retry.setCycleCount(Timeline.INDEFINITE);
        retry.play();
        return links;
    }
}
