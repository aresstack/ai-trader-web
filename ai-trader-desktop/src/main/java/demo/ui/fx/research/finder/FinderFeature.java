package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.ProductSearch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;

/** Entry point of the search for the warrant, knock-out product or certificate that fits an expectation. */
public final class FinderFeature {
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
        services.provide(FinderDesk.class, new FinderDesk(setup.context(), choices, setup.environment().clock()));
    }
}
