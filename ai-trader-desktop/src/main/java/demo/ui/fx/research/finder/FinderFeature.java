package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.ProductSearch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.ResearchSetup;
import javafx.scene.control.MenuItem;

import java.util.List;

/** Entry point of the search for the warrant, knock-out product or certificate that fits an expectation. */
public final class FinderFeature {
    /** Right after "Order" in the common menu: whoever trades products wants those on the share he looks at. */
    private static final int ORDER = 110;

    private FinderFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        TradingDesk desk = setup.context().trading();
        FinderChoices choices = new FinderChoices(setup.folder("finder").resolve("choices.json"), setup.environment().worker());
        services.provide(FinderChoices.class, choices);
        services.provide(FittingProducts.class, new ProductSearch(setup.context().derivatives(), desk.data(), desk.derivatives(),
                () -> services.findOr(CurrencyRates.class, CurrencyRates.none()),
                () -> services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard),
                setup.context().listingPreference(), choices::issuer, choices::issuer, setup.environment().clock(), setup.environment().worker()));
        FinderDesk finder = new FinderDesk(setup.context(), choices, setup.environment().clock());
        services.provide(FinderDesk.class, finder);
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("finder", ORDER, target -> products(finder, target)));
    }

    /** The search for products on a security; in the search itself it is there already. */
    private static List<MenuItem> products(FinderDesk finder, InstrumentActions.Target target) {
        PanelKind search = finder.usual();
        // Of a product nobody has looked up yet the share is unknown.
        ProductLink link = finder.links().find(target.instrument());
        if (target.from() == search || link.product() && !link.known()) return List.of();
        MenuItem item = new MenuItem(search.label());
        item.setId("products-on");
        item.setOnAction(event -> finder.open(target.instrument()));
        return List.of(item);
    }
}
