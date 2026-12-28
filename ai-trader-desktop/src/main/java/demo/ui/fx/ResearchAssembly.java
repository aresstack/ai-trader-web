package demo.ui.fx;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.application.research.ResearchServices;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import demo.ui.fx.research.etf.EtfFeature;
import demo.ui.fx.research.events.EventsFeature;
import demo.ui.fx.research.news.NewsFeature;
import demo.ui.fx.research.quotes.QuotesFeature;
import demo.ui.fx.research.screener.ScreenerFeature;
import demo.ui.fx.research.sectors.SectorsFeature;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Installs the research features (screener, sectors and market map, event calendar, news and
 * insider trades, ETF screener, quote sources). Each one is reached through one entry point with
 * a fixed signature and is installed on its own: a feature that fails is logged and skipped, the
 * others and the existing broker functions stay usable.
 */
final class ResearchAssembly {
    private static final Logger LOG = Logger.getLogger(ResearchAssembly.class.getName());

    private ResearchAssembly() {
    }

    /** The services of the context, before any feature is installed; holds the view registry. */
    static ResearchServices services() {
        ResearchServices services = new ResearchServices();
        services.provide(ResearchViews.class, new ResearchViews());
        return services;
    }

    static void install(DesktopContext context, Path directory, ComdirectConnection connection) {
        ResearchServices services = context.research();
        ResearchViews views = services.find(ResearchViews.class).orElseThrow();
        ResearchSetup setup = new ResearchSetup(context.trading().environment(), directory, context, connection, services, views);
        // Sources first, then the features that read them. No feature may rely on this order:
        // each looks its partners up at the moment it needs them.
        Map<String, Consumer<ResearchSetup>> features = new LinkedHashMap<>();
        features.put("Kursquellen", QuotesFeature::install);
        features.put("Ereigniskalender", EventsFeature::install);
        features.put("Screener", ScreenerFeature::install);
        features.put("Branchen und Marktkarte", SectorsFeature::install);
        features.put("Nachrichten und Insidergeschäfte", NewsFeature::install);
        features.put("ETF-Screener", EtfFeature::install);
        features.put("Investmentanalyse", demo.ui.fx.research.insight.InsightFeature::install);
        features.forEach((name, feature) -> {
            try {
                feature.accept(setup);
            } catch (RuntimeException | LinkageError failure) {
                LOG.log(Level.WARNING, name + " konnte nicht gestartet werden und bleibt aus.", failure);
            }
        });
        // Positions show report dates inside the planned holding time once the calendar is there.
        try {
            services.find(com.aresstack.aitrader.application.events.EventWatch.class).ifPresent(watch ->
                    com.aresstack.aitrader.application.trading.plan.PlanModule.watchEvents(context.trading().monitor(), watch));
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(Level.WARNING, "Terminhinweise an Positionen bleiben aus.", failure);
        }
    }
}
