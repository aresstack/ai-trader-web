package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.adapter.comdirect.news.ComdirectNews;
import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoNewsArchive;
import com.aresstack.aitrader.adapter.demo.app.DemoPublicNews;
import com.aresstack.aitrader.adapter.demo.app.DemoWorld;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.reaction.NewsReactions;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.StoryWeight.Stake;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.Isin;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.sources.SourceCatalog;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Puts together the one place all news of the program come to, and lets it read. */
final class NewsDeskSetup {
    private NewsDeskSetup() {
    }

    static NewsDesk start(ResearchSetup setup) {
        boolean demo = DemoMode.active();
        Clock clock = setup.environment().clock();
        ZoneId zone = ZoneId.systemDefault();
        Industries industries = Industries.bundled();
        Companies companies = demo ? new Companies(DemoWorld.companies(industries), industries) : Companies.bundled(industries);
        HeadlineReader reader = new HeadlineReader(WorldTopics.bundled(), HeadlinePlaces.bundled(), companies);
        Path folder = setup.folder("news");
        // The invented news move along with the date, also those of the months before; the demo's user looked last yesterday evening.
        NewsArchive archive = demo ? new DemoNewsArchive(clock, zone) : new NewsArchiveFiles(folder.resolve("cache").resolve("archive"));
        NewsLook look = new NewsLook(demo ? NewsLook.Store.inMemory(new NewsLook.State(null, yesterdayEvening(clock, zone), Set.of()))
                : new NewsLookFile(folder.resolve("look.json")));
        NewsDesk desk = new NewsDesk(() -> setup.context().news(), () -> MarketIntel.get().news(), reader, NewsDeskSetup::isin, archive, look,
                () -> stakes(setup), () -> setup.services().findOr(NewsInGerman.class, NewsInGerman.none()), clock, zone).with(pages(setup, folder, clock))
                .with(setup.services().findOr(NewsSubscriptions.class, null)).with(new ValueNames(companies, InstrumentDirectory::bundled));
        DataSources told = setup.services().find(DataSources.class).orElse(null);
        if (told != null && !demo && setup.connection() != null) told.add(SourceCatalog.COMDIRECT_NEWS, null, desk::readSite);
        ConnectionController connection = setup.context().connection();
        if (connection != null) {
            connection.stateProperty().addListener((observable, before, now) -> {
                if (now == ConnectionController.State.CONNECTED) desk.read();
            });
        }
        // A key or a feed the user sets up elsewhere brings its headlines without a click here.
        MarketIntel.get().onSourcesChanged(desk::read);
        measure(setup, desk, companies, clock, zone);
        if (setup.context().watchlists() != null) setup.context().watchlists().observe(lists -> desk.arrangeSoon());
        return desk.start();
    }

    /** What the prices made of the news, for whoever shows them, and for how much a story matters. */
    private static void measure(ResearchSetup setup, NewsDesk desk, Companies companies, Clock clock, ZoneId zone) {
        if (setup.context().overview() == null) return;
        NewsReactions reactions = new NewsReactions(new ReactionPrices(setup.context().overview(), setup.context().listingPreference(), companies,
                () -> setup.services().find(DailyHistory.class).orElse(null)), clock, zone);
        ConnectionController connection = setup.context().connection();
        if (connection != null) {
            reactions.online(connection.state() == ConnectionController.State.CONNECTED);
            connection.stateProperty().addListener((observable, before, now) -> reactions.online(now == ConnectionController.State.CONNECTED));
        }
        reactions.follow(desk);
        setup.services().provide(NewsReactions.class, reactions);
    }

    /** The broker's public news pages; the demo invents them, and a program without a broker asks nothing outside. */
    private static PublicNews pages(ResearchSetup setup, Path folder, Clock clock) {
        if (DemoMode.active()) return new DemoPublicNews(clock);
        if (setup.connection() == null) return PublicNews.none();
        PublicNews pages = new ComdirectNews(InformerPages.of(setup.services(), clock), clock, folder.resolve("cache").resolve("comdirect-pages.properties"));
        return setup.services().find(DataSources.class).map(told -> Watched.pages(told, SourceCatalog.COMDIRECT_NEWS.id(), pages)).orElse(pages);
    }

    /** The ISIN of a security the broker tagged a headline with; its id at the broker is the ISIN, the demo has ids of its own. */
    static String isin(String instrumentId) {
        if (Isin.valid(instrumentId)) return instrumentId;
        return DemoMode.active() ? DemoCompanies.byInstrumentId(instrumentId).map(DemoCompanies.Company::isin).orElse("") : "";
    }

    private static Map<String, Stake> stakes(ResearchSetup setup) {
        Map<String, Stake> stakes = new LinkedHashMap<>();
        setup.services().find(WorldImpact.class).ifPresent(impact -> impact.own().forEach(own ->
                stakes.put(own.company().isin(), own.held() ? Stake.HELD : Stake.WATCHED)));
        return stakes;
    }

    private static Instant yesterdayEvening(Clock clock, ZoneId zone) {
        return clock.instant().atZone(zone).toLocalDate().minusDays(1).atTime(LocalTime.of(22, 14)).atZone(zone).toInstant();
    }
}
