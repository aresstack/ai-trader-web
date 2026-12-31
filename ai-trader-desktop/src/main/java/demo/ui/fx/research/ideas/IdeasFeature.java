package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.adapter.warehouse.H2IdeaStore;
import com.aresstack.aitrader.analysis.ideas.ChartIdeas;
import com.aresstack.aitrader.analysis.ideas.ChartPlanner;
import com.aresstack.aitrader.analysis.ideas.HoldingRules;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.ideas.IdeaDebates;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.ideas.IdeaPriceLines;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStore;
import com.aresstack.aitrader.application.ideas.IdeaTools;
import com.aresstack.aitrader.application.ideas.SearchedProducts;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.sources.CompanyPages;
import com.aresstack.aitrader.application.ideas.sources.CompanySource;
import com.aresstack.aitrader.application.ideas.sources.FallSource;
import com.aresstack.aitrader.application.ideas.sources.InsiderSource;
import com.aresstack.aitrader.application.ideas.sources.NewsSource;
import com.aresstack.aitrader.application.ideas.sources.ReportSource;
import com.aresstack.aitrader.application.ideas.sources.ScreenerSource;
import com.aresstack.aitrader.application.ideas.sources.SignalSource;
import com.aresstack.aitrader.application.ideas.sources.ThesisSource;
import com.aresstack.aitrader.application.ideas.sources.WorldSource;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.sources.RateReaders;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point of the trade ideas: "Was könnte ich gerade kaufen oder verkaufen?". Puts the sources, the idea book and
 * the services of the application together and offers the result as {@link IdeasDesk}. Ideas are proposals; nothing
 * in here sends an order.
 */
public final class IdeasFeature {
    private static final Logger LOG = Logger.getLogger(IdeasFeature.class.getName());
    /** How long all ideas of one run together may wait for the search for real products. */
    private static final Duration PRODUCT_PATIENCE = Duration.ofSeconds(60);
    private static final String FOLDER = "ideas";

    private IdeasFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        if (context == null || context.overview() == null) return;
        ResearchServices services = setup.services();
        Clock clock = setup.environment().clock();
        IdeaStore store = store(setup);
        MarketShares shares = new MarketShares(services, () -> context.watchlists() == null ? List.of() : context.watchlists().all(), context.overview()::commonName,
                context.trading() == null ? security -> Optional.empty() : new BrokerPrices(context.trading().data(), clock));
        IdeaInstruments instruments = new IdeaInstruments(context.overview(), shares);
        MarketFacts facts = new MarketFacts(context.overview(), () -> connected(context), services, shares,
                RateReaders.curves(setup.folder(FOLDER).resolve("cache"), setup.environment()), clock);
        CompanyReader reader = new CompanyReader(setup, instruments);
        Supplier<TraderProfile> profile = () -> services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
        HeldPositions positions = new HeldPositions(context, shares, facts::inEuros, clock);
        Supplier<IdeaPreferences> preferences = () -> IdeaPreferences.of(profile.get(), shares.choices());
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(clock, store, shares, facts, new ChartPlanner(), new HoldingRules(),
                sources(services, shares, new CompanyPages(reader), instruments),
                new SearchedProducts(() -> services.find(FittingProducts.class), profile, PRODUCT_PATIENCE), preferences, positions, IdeaAuthors::name));
        InFront front = new InFront(new IdeaPriceLines(services.findOr(PriceLines.class, new PriceLines()), services.findOr(CurrencyRates.class, CurrencyRates.none()),
                clock, IdeasView.ZONE));
        IdeasDesk desk = new IdeasDesk(ideas, store, instruments, shares, facts, positions, front, clock,
                DemoMode.active() ? IdeasDesk.Pace.IMMEDIATE : IdeasDesk.Pace.GENTLE);
        if (DemoMode.active()) desk.before(new DemoBook(store, shares, facts, preferences, clock)::fill);
        DebateDesk.Speakers speakers = DemoMode.active() ? new DemoSpeakers() : new ModelSpeakers(services);
        IdeaDebates debates = new IdeaDebates(ideas, store, speakers, clock, IdeasView.ZONE);
        DebateDesk weighing = new DebateDesk(debates, speakers, desk::atStop);
        // Closed with the other research services when the application ends.
        services.provide(IdeasDesk.class, desk);
        services.find(PositionAlarms.class).ifPresent(marks -> marks.follow((held, about, rising, currency) -> ideas.book().open(shares.of(about))
                .map(IdeaEntry::idea).filter(idea -> rising == (idea.direction() == IdeaDirection.RISING)).map(idea -> new PositionAlarms.Intent(
                        positions.converted(idea.levels().stop(), idea.security().currency(), currency),
                        positions.converted(idea.levels().target(), idea.security().currency(), currency), "wie in der Handelsidee"))));
        services.provide(CompanyReader.class, reader);
        setup.views().panel(PanelKind.IDEAS, (state, panelContext, workspace) -> new IdeasPanel(panelContext, workspace, desk, weighing, clock));
        IdeaTools.register(setup.tools(), ideas, debates, new AdvisorAccess(context.overview(), services, shares, desk), clock, IdeasView.ZONE);
        desk.start(context);
    }

    private static boolean connected(DesktopContext context) {
        return context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** Where candidates come from, in the order the user sees them. Each one copes with a service that is not there. */
    private static List<IdeaSource> sources(ResearchServices services, MarketShares shares, CompanyPages pages, IdeaInstruments instruments) {
        // Pullback, breakout, branch, trend: nothing but daily prices.
        List<IdeaSource> chart = ChartIdeas.sources(shares);
        List<IdeaSource> all = new ArrayList<>(chart.subList(0, 2));
        all.add(new SignalSource(() -> services.findOr(Evidence.class, Evidence.none())));
        all.add(new ReportSource((from, to) -> services.find(EventCalendar.class)
                .map(calendar -> calendar.entries(EventQuery.between(from, to).ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE)))).orElse(List.of())));
        all.add(new ThesisSource(() -> services.find(Insights.class).map(Insights::hypotheses).orElse(List.of())));
        all.add(new ScreenerSource(() -> services.findOr(ScreenerHits.class, ScreenerHits.none())));
        all.addAll(chart.subList(2, chart.size()));
        all.add(new CompanySource(pages));
        all.add(new InsiderSource(pages));
        all.add(new NewsSource(pages));
        all.add(new WorldSource(() -> services.find(WorldImpact.class)));
        all.add(new FallSource(security -> services.find(PullbackRadar.class)
                .flatMap(radar -> radar.explain(instruments.find(security).instrument(), PullbackSpan.MONTH))));
        return all;
    }

    private static IdeaStore store(ResearchSetup setup) {
        try {
            H2IdeaStore store = H2IdeaStore.open(setup.folder(FOLDER));
            // The daily backup asks the open database for its copy.
            setup.services().find(LiveFiles.class).ifPresent(files -> files.add("research/" + FOLDER + "/" + H2IdeaStore.FILE, store));
            return store;
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(Level.WARNING, "Das Ideenbuch ist nicht geöffnet; die Ideen gehen beim Beenden verloren.", failure);
            return H2IdeaStore.inMemory("ideas-" + System.nanoTime());
        }
    }
}
