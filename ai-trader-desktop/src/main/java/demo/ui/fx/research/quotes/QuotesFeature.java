package demo.ui.fx.research.quotes;

import com.aresstack.aitrader.adapter.comdirect.quotes.MorganStanleyIndicationSource;
import com.aresstack.aitrader.adapter.demo.trading.marketdata.DemoPriceSources;
import com.aresstack.aitrader.adapter.local.quotes.JsonQuoteChoices;
import com.aresstack.aitrader.adapter.local.quotes.JsonSpreadMemory;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.VenueHistories;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.PriceSource;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.panel.QuoteSourcesPanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Entry point of the feature "P8: Kursquellen zusammenführen und bewerten". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class QuotesFeature {
    private QuotesFeature() {
    }

    public static void install(ResearchSetup setup) {
        Path folder = setup.folder("quotes");
        setup.services().provide(QuoteChoices.class, new QuoteChoices(new JsonQuoteChoices(folder.resolve("choices.json")), setup.environment().worker()));
        setup.services().provide(SpreadMemory.class, new SpreadMemory(new JsonSpreadMemory(folder.resolve("spreads.json")), setup.environment().worker()));
        setup.services().provide(VenueHistories.class, new VenueHistories((venue, request) -> setup.context().overview().history(venue, request).candles(), setup.environment().clock()));
        setup.views().panel(PanelKind.QUOTE_SOURCES, (state, context, workspace) -> new QuoteSourcesPanel(state, context, workspace, elsewhere(context)));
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
