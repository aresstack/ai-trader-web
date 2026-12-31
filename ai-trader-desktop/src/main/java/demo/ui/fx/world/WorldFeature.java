package demo.ui.fx.world;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoWorld;
import com.aresstack.aitrader.adapter.demo.app.DemoWorldArchive;
import com.aresstack.aitrader.adapter.demo.app.DemoWorldDates;
import com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.briefing.WorldAround;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.impact.AroundCompany;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.ImpactTools;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.IndustryTools;
import com.aresstack.aitrader.application.impact.StoredCasePrices;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.news.story.DeskHeadlines;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldDates;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.application.world.WorldTools;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.DemoMode;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Entry point of the world situation: the events of the world, the way from each of them to the shares it reaches,
 * and the tools that tell the advisors the same. Other features take {@link WorldImpact} from the research services.
 */
public final class WorldFeature {
    /** Like the calendar's own upkeep; whoever pages further makes it read on. */
    private static final int DATES_AHEAD = 35;
    /** Among the entries that look at a security, see {@link InstrumentActions#register}. */
    private static final int MENU = 440;

    private WorldFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        boolean demo = DemoMode.active();
        Clock clock = setup.environment().clock();
        ZoneId zone = ZoneId.systemDefault();
        HeadlinePlaces places = HeadlinePlaces.bundled();
        WorldCountries countries = WorldCountries.bundled(places);

        // One reading of the world for the window, the advisors and every other feature.
        WorldMarketSource markets = demo ? new DemoWorldMarkets(clock) : new HistoryWorldMarkets(() -> services.find(DailyHistory.class), clock);
        WorldSituation situation = new WorldSituation(clock, LeadIndexes.bundled(), places, markets,
                new DeskHeadlines(() -> services.find(NewsDesk.class).orElse(null)), () -> services.find(EventCalendar.class));
        services.provide(WorldSituation.class, situation);

        CaseArchive archive = demo ? new DemoWorldArchive(clock, places) : new CaseFile(setup.folder("world").resolve("events.json"));
        WorldTopics topics = WorldTopics.bundled();
        WorldCases cases = new WorldCases(situation, places, countries, topics, archive);
        Industries industries = Industries.bundled();
        Companies companies = demo ? new Companies(DemoWorld.companies(industries), industries) : Companies.bundled(industries);
        ImpactChain chain = new ImpactChain(ImpactRules.bundled(), companies, countries,
                demo ? DemoWorld::links : new RecordedLinks(() -> services.find(Insights.class).map(Insights::countries), countries, clock));
        CaseMoves moves = new CaseMoves(new StoredCasePrices(() -> services.find(DailyHistory.class)), companies, clock);
        OwnShares own = OwnShares.of(context, companies);
        services.provide(OwnShares.class, own);
        OwnPrices prices = new OwnPrices(() -> services.find(DailyHistory.class), moves::changed);
        WorldDates politics = demo ? DemoWorldDates.source(clock) : WorldDates.bundled(clock);
        services.find(EventCalendar.class).ifPresent(calendar -> context.worker().execute(() -> enter(calendar, politics)));
        CaseDates dates = new CaseDates(politics, () -> services.find(EventCalendar.class), topics, places, clock);
        WorldImpact impact = new WorldImpact(cases, chain, moves, own::list, words -> lookup(context, own, words), prices::read, dates, clock, zone);
        services.provide(WorldImpact.class, impact);
        services.find(HistoryKeeper.class).ifPresent(keeper -> keeper.listen(new HistoryKeeper.Listener() {
            @Override public void updated(HistoryKeeper.Update update) {
                moves.changed(update.all());
            }
        }));

        IndustryBook book = new IndustryBook(() -> {
            StockSectors sectors = services.findOr(StockSectors.class, new StockSectors());
            return demo ? CountryIndustries.withInvented(Companies.bundled(industries), companies, sectors) : CountryIndustries.bundled(companies, sectors);
        }, firm -> !demo || DemoCompanies.byIsin(firm.isin()).isPresent(),
                name -> context.overview() == null ? List.of() : context.overview().findInstruments(name).instruments());
        WorldMemory memory = new WorldMemory(setup.folder("world").resolve("view.json"), context.worker());
        WorldDesk desk = new WorldDesk(impact, own, memory, markets, book, isin -> instrument(context, demo, isin),
                () -> services.find(ActiveDesk.class).ifPresent(front -> front.get().execute(WorkspaceCommand.OpenPanel.of(PanelKind.WORLD))),
                context.worker());
        services.provide(WorldDesk.class, desk);
        services.provide(WorldAround.Source.class, new AroundCompany(impact, own::share));
        WorldOfShare around = new WorldOfShare() {
            @Override public boolean knows(Instrument security) {
                return own.share(security).isPresent();
            }

            @Override public void show(Instrument security, String event) {
                own.share(security).ifPresent(company -> desk.ask(new WorldDesk.Question(company, event)));
            }
        };
        services.provide(WorldOfShare.class, around);
        services.find(InstrumentActions.class).ifPresent(actions -> actions.register("world", MENU, target -> entry(around, target.instrument())));

        WorldTools.register(setup.tools(), situation, countries, MarketCentres.major(), politics, places, zone);
        ImpactTools.register(setup.tools(), impact);
        IndustryTools.register(setup.tools(), book, countries);
        GlobeTools.register(setup.tools(), desk);
    }

    /** "Weltlage zur Aktie" in the menu of every share, and of every product on one. */
    private static List<MenuItem> entry(WorldOfShare around, Instrument security) {
        if (!around.knows(security)) return List.of();
        MenuItem item = new MenuItem("Weltlage zur Aktie");
        item.setId("world-of-share");
        item.setOnAction(event -> around.show(security, null));
        return List.of(MenuTips.tip(item, "Welche Vorgänge in der Welt die Aktie treffen, ob sie helfen oder schaden, und in welchen Ländern die Firma ihr Geschäft macht"));
    }

    /** Elections, summits, deadlines and rate decisions stand in the calendar like every other date, also when it has been read before. */
    private static void enter(EventCalendar calendar, WorldDates politics) {
        calendar.addSource(politics);
        LocalDate today = LocalDate.now(calendar.clock().withZone(GermanMoment.ZONE));
        calendar.refresh(EventQuery.between(today, today.plusDays(DATES_AHEAD)).ofKinds(WorldEvents.KINDS), politics.name()::equals);
    }

    /** The window; a program without the research features has no events to show. */
    public static Optional<WorkspacePanel> panel(DesktopContext context, FxWorkspace workspace) {
        return context.research() == null ? Optional.empty()
                : context.research().find(WorldDesk.class).map(desk -> new WorldPanel(desk, context, workspace));
    }

    private static Optional<Instrument> instrument(DesktopContext context, boolean demo, String isin) {
        if (demo) return DemoCompanies.byIsin(isin).map(DemoCompanies.Company::instrument);
        return context.overview() == null ? Optional.empty() : BrokerInstruments.byIsin(context.overview(), isin);
    }

    /** A share outside the known companies, as the broker's search finds it. */
    private static Optional<Company> lookup(DesktopContext context, OwnShares own, String words) {
        MarketOverview overview = context.overview();
        if (overview == null) return Optional.empty();
        Optional<Instrument> found = SelectionDefaults.instrument(overview.findInstruments(words).instruments(), words);
        return found.flatMap(own::share);
    }
}
