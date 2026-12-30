package demo.ui.fx.research.quotes;

import com.aresstack.aitrader.adapter.comdirect.quotes.MorganStanleyIndicationSource;
import com.aresstack.aitrader.adapter.demo.trading.marketdata.DemoPriceSources;
import com.aresstack.aitrader.adapter.local.quotes.JsonQuoteChoices;
import com.aresstack.aitrader.adapter.local.quotes.JsonSpreadMemory;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.UsualOrder;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.tools.data.VenueTools;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.PriceSource;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.panel.QuoteSourcesPanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Entry point of the feature "P8: Kursquellen zusammenführen und bewerten". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()}, registers its panels
 * through {@code setup.views()} and the advisors' tools about venues through {@code setup.tools()}.
 * Only the body changes, never the signature. A failure in here is reported and leaves every other
 * feature running.
 */
public final class QuotesFeature {
    private QuotesFeature() {
    }

    public static void install(ResearchSetup setup) {
        Path folder = setup.folder("quotes");
        QuoteChoices choices = new QuoteChoices(new JsonQuoteChoices(folder.resolve("choices.json")), setup.environment().worker());
        SpreadMemory spreads = new SpreadMemory(new JsonSpreadMemory(folder.resolve("spreads.json")), setup.environment().worker());
        VenueHistories histories = new VenueHistories((venue, request) -> setup.context().overview().history(venue, request).candles(), setup.environment().clock());
        setup.services().provide(QuoteChoices.class, choices);
        setup.services().provide(SpreadMemory.class, spreads);
        setup.services().provide(VenueHistories.class, histories);
        setup.views().panel(PanelKind.QUOTE_SOURCES, (state, context, workspace) -> new QuoteSourcesPanel(state, context, workspace, elsewhere(context)));
        new VenueTools(desk(setup, choices, spreads, histories), setup.environment().worker(), setup.environment().clock(), ZoneId.systemDefault()).register(setup.tools());
    }

    /** What the advisors work with is what the windows show. The features named here in a lambda are installed later or not at all. */
    private static VenueTools.Desk desk(ResearchSetup setup, QuoteChoices choices, SpreadMemory spreads, VenueHistories histories) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        return new VenueTools.Desk(context.overview(),
                () -> new NamedSecurities(context.overview(), services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null))),
                context.listingPreference(), context::timeAndSales, () -> context.trading().costs(),
                () -> services.findOr(CurrencyRates.class, CurrencyRates.none()), () -> services.findOr(ProductLinks.class, ProductLinks.none()), spreads, histories,
                (instrument, side) -> UsualOrder.of(side, services.find(Holdings.class).flatMap(depot -> depot.of(instrument)).map(Holding::quantity), choices.current().amount(),
                        services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).stakePerTrade()));
    }

    /** Who names prices besides the venues. The demo never leaves the machine; the issuer's page is asked only on real data and unless switched off. */
    private static MarketDataAggregation elsewhere(DesktopContext context) {
        TradingDesk desk = context.trading();
        List<PriceSource> more = desk.mode() == TradingMode.DEMO ? List.of(new DemoPriceSources(desk.data(), desk.environment().clock()))
                : MorganStanleyIndicationSource.enabled() ? List.of(new MorganStanleyIndicationSource(desk.data(), desk.environment().clock(),
                Watched.requests(MarketIntel.get().sources(), SourceCatalog.MORGAN_STANLEY.id(), Watched.UNDERLYINGS))) : List.of();
        return MarketDataModule.create(desk.environment(), desk.data(), more, Map.of());
    }
}
