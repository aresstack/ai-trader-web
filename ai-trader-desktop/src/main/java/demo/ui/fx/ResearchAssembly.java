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
        // What waits for minutes ends with the program instead of keeping it in memory.
        services.provide(com.aresstack.aitrader.application.Later.class, new com.aresstack.aitrader.application.Later());
        // What features offer each other without knowing one another: the entries of a security's
        // right-click menu, what the search finds in the program, notices to the user, and price lines in the charts.
        services.provide(demo.ui.fx.panel.InstrumentActions.class, new demo.ui.fx.panel.InstrumentActions());
        services.provide(com.aresstack.aitrader.application.search.ProgramSearch.class,
                new com.aresstack.aitrader.application.search.ProgramSearch());
        services.provide(com.aresstack.aitrader.application.notify.Notifications.class,
                new com.aresstack.aitrader.application.notify.Notifications());
        services.provide(com.aresstack.aitrader.application.chart.PriceLines.class,
                new com.aresstack.aitrader.application.chart.PriceLines());
        // What happened to a security, for the marks at the time axis of its charts.
        services.provide(com.aresstack.aitrader.application.chart.ChartEvents.class,
                new com.aresstack.aitrader.application.chart.ChartEvents());
        // Why a watched value deserves a look: whoever knows a reason tells it there.
        services.provide(com.aresstack.aitrader.application.watchlist.WatchHints.class,
                new com.aresstack.aitrader.application.watchlist.WatchHints());
        // Which outside sources deliver right now: every feature that reads one makes it known there.
        services.provide(com.aresstack.aitrader.application.sources.DataSources.class, demo.ui.fx.research.news.MarketIntel.get().sources());
        // The cards of the start page; a feature may register one before the page itself is built.
        services.provide(com.aresstack.aitrader.application.today.TodayCards.class, new com.aresstack.aitrader.application.today.TodayCards());
        return services;
    }

    static void install(DesktopContext context, Path directory, ComdirectConnection connection) {
        ResearchServices services = context.research();
        ResearchViews views = services.find(ResearchViews.class).orElseThrow();
        ResearchSetup setup = new ResearchSetup(context.trading().environment(), directory, context, connection, services, views);
        // Sources first, then the features that read them. No feature may rely on this order:
        // each looks its partners up at the moment it needs them.
        Map<String, Consumer<ResearchSetup>> features = new LinkedHashMap<>();
        features.put("Mein Handel", demo.ui.fx.research.trader.TraderFeature::install);
        features.put("KI im Hintergrund", demo.ui.fx.research.background.BackgroundFeature::install);
        features.put("Schein und Basiswert", demo.ui.fx.research.product.ProductFeature::install);
        features.put("Währungsanteil im Depot", demo.ui.fx.research.currency.DepotCurrencyFeature::install);
        features.put("Produktsuche", demo.ui.fx.research.finder.FinderFeature::install);
        features.put("Kursquellen", QuotesFeature::install);
        features.put("Ereigniskalender", EventsFeature::install);
        features.put("Screener", ScreenerFeature::install);
        features.put("Indizes", demo.ui.fx.research.indexes.IndexesFeature::install);
        features.put("Schwankung und Beta je Aktie", demo.ui.fx.research.statistics.StatisticsFeature::install);
        features.put("Volatilität", demo.ui.fx.research.volatility.VolatilityFeature::install);
        features.put("Branchen und Marktkarte", SectorsFeature::install);
        features.put("Nachrichten und Insidergeschäfte", NewsFeature::install);
        features.put("ETF-Screener", EtfFeature::install);
        features.put("Investmentanalyse", demo.ui.fx.research.insight.InsightFeature::install);
        features.put("Weltlage", demo.ui.fx.world.WorldFeature::install);
        features.put("Tagesberichte", demo.ui.fx.research.daily.DailyFeature::install);
        features.put("Belege", demo.ui.fx.research.evidence.EvidenceFeature::install);
        features.put("Kursalarme", demo.ui.fx.research.alerts.AlertsFeature::install);
        features.put("Handelsplan und Positionen", demo.ui.fx.trading.TradingFeature::install);
        features.put("Rücksetzer", demo.ui.fx.research.pullback.PullbackFeature::install);
        features.put("Aktie auf einen Blick", demo.ui.fx.research.briefing.BriefingFeature::install);
        features.put("Handelsideen", demo.ui.fx.research.ideas.IdeasFeature::install);
        features.put("Handelstagebuch", demo.ui.fx.research.journal.JournalFeature::install);
        features.put("Forschungslabor", demo.ui.fx.research.lab.LabFeature::install);
        features.put("Trading-Schule", demo.ui.fx.research.school.SchoolFeature::install);
        features.put("Watchlist", demo.ui.fx.watchlist.WatchlistFeature::install);
        features.put("Heute", demo.ui.fx.research.today.TodayFeature::install);
        // The start page and the depot window read what a day has done to a depot at the same place.
        features.put("Depot", demo.ui.fx.account.DepotDesk::install);
        // After all features that know when something happened to a security.
        features.put("Ereignisse im Chart", demo.ui.fx.chart.events.ChartEventsFeature::install);
        // After all features that made their sources known.
        features.put("Datenquellen", demo.ui.fx.research.sources.DataSourcesFeature::install);
        features.put("Berater fragen", all -> demo.ui.fx.assistant.AskAboutInstrument.install(all.services()));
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
