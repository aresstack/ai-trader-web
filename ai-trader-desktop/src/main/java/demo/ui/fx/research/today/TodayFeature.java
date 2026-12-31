package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.depot.DepotDays;
import com.aresstack.aitrader.adapter.demo.app.DemoTodayMarkets;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsHistory;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.today.TodayCards;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.TodayTools;
import com.aresstack.aitrader.application.today.cards.AlertsCard;
import com.aresstack.aitrader.application.today.cards.DayCourses;
import com.aresstack.aitrader.application.today.cards.DepotCard;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.today.cards.EventsCard;
import com.aresstack.aitrader.application.today.cards.FewAtATime;
import com.aresstack.aitrader.application.today.cards.Headlines;
import com.aresstack.aitrader.application.today.cards.IdeasCard;
import com.aresstack.aitrader.application.today.cards.LastCloses;
import com.aresstack.aitrader.application.today.cards.MarketEntry;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import com.aresstack.aitrader.application.today.cards.MoversCard;
import com.aresstack.aitrader.application.today.cards.NewsCard;
import com.aresstack.aitrader.application.today.cards.OwnValues;
import com.aresstack.aitrader.application.today.cards.PullbacksCard;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.application.today.cards.Underlyings;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.events.EventKind;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.setup.FirstStart;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Entry point of the start page „Heute“: the day on one page. Any part of the program puts a card of its own on it with
 * {@code services.find(TodayCards.class)} and {@link TodayCards#register}. See docs/architecture/startseite-heute.md.
 */
public final class TodayFeature {
    private TodayFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        ConnectionController connection = context.connection();
        Executor worker = setup.environment().worker();
        Clock clock = setup.environment().clock();
        LongSupplier nanos = System::nanoTime;
        JsonTodayStore store = new JsonTodayStore(setup.folder("today"));
        // A new installation goes through the setup first, if need be over several starts. Without one, the window leaves
        // its place behind when the program ends; as long as there is none, nobody has used the program yet.
        Path home = setup.directory().getParent();
        BooleanSupplier settled = () -> FirstStart.open(home).isEmpty();
        boolean first = !DemoMode.active() && store.settings().isEmpty() && (!settled.getAsBoolean() || !Files.exists(home.resolve("window.json")));

        // What several cards read together is asked for once.
        TodayQuotes quotes = new TodayQuotes(context.overview(), worker, nanos);
        TodayInstruments instruments = new TodayInstruments(context.overview(), context.listingPreference(), new FewAtATime(worker, 4), nanos);
        DayCourses courses = new DayCourses(context.overview(), new FewAtATime(worker, 3), nanos, clock::instant);
        AtomicBoolean online = new AtomicBoolean(connection.state() == ConnectionController.State.CONNECTED);
        quotes.online(online.get());
        connection.stateProperty().addListener((observable, before, state) -> {
            online.set(state == ConnectionController.State.CONNECTED);
            // What the broker did not know before the login was only never asked.
            if (online.get()) instruments.lookAgain();
            quotes.online(online.get());
        });
        Depots depots = context.accountOverview() == null ? null : new Depots(context.accountOverview(), services.find(PracticeDesk.class).orElse(null));
        DepotSource depot = depots == null ? DepotSource.none() : new BrokerDepot(context.accountOverview(), context.orders(), context.trading().data());
        DepotSource practice = depots == null || depots.practice() == null ? DepotSource.none() : new PracticeDepot(depots.practice(), context.accountOverview());
        Underlyings underlyings = new ProductsBehind(services, worker, nanos);
        OwnValues values = new OwnValues(context.watchlists()::all, depot, practice, instruments, underlyings);
        Headlines headlines = Headlines.of(() -> services.find(NewsDesk.class), () -> services.findOr(NewsInGerman.class, NewsInGerman.none()), clock::instant);
        LastCloses closes = new LastCloses(() -> services.find(DailyHistory.class));
        CurrencyRates currencies = services.findOr(CurrencyRates.class, CurrencyRates.none());

        TodayCards cards = services.find(TodayCards.class).orElseGet(TodayCards::new);
        TodayOverview overview = new TodayOverview(cards, store, clock, nanos, worker, online::get);
        services.provide(TodayOverview.class, overview);
        cards.register(new MarketsCard(DemoMode.active() ? DemoTodayMarkets.entries() : MarketEntry.all(), () -> overview.chosen(MarketsCard.KEY),
                keys -> overview.choose(MarketsCard.KEY, keys), instruments, quotes, courses, closes, currencies, rates(clock), worker, nanos));
        services.provide(TodayQuotes.class, quotes);
        services.provide(TodayInstruments.class, instruments);
        services.provide(DepotDays.class, new DepotDays(instruments, quotes, courses, underlyings, currencies));
        cards.register(new DepotCard(depot, instruments, quotes, courses, underlyings, currencies));
        if (practice instanceof PracticeDepot) cards.register(DepotCard.practice(practice, instruments, quotes, courses, underlyings, currencies));
        services.find(EventCalendar.class).ifPresent(calendar -> {
            services.find(CalendarReader.class).ifPresent(dates -> cards.register(new EventsCard(dates,
                    day -> calendar.covered(EventKind.EARNINGS_RELEASE, day) || calendar.covered(EventKind.ECONOMIC_RELEASE, day), reports(services), values, nanos)));
            cards.register(new MoversCard(values, quotes, courses, closes, headlines, calendar));
        });
        cards.register(new NewsCard(headlines, values));
        // Those whose service is not there yet have nothing to show and so do not appear.
        cards.register(new IdeasCard(() -> services.find(IdeasDesk.class).map(desk -> IdeasCard.of(desk.ideas(), desk.pending(),
                services.find(TraderProfiles.class).map(profiles -> profiles.current().preferred()).orElse(null))), instruments));
        cards.register(new PullbacksCard(() -> services.find(PullbackRadar.class)));
        cards.register(new AlertsCard(() -> services.find(AlertDesk.class).map(AlertDesk::views)));

        setup.tools().topic(TodayTools.TOPIC).register(TodayTools.read(overview));
        setup.views().panel(PanelKind.TODAY, (state, desktop, workspace) -> {
            TodayNavigator navigator = new TodayNavigator(kind -> ResearchPanels.offered(desktop, kind), services, worker, workspace, depots);
            List<WelcomeView.Invitation> invitations = first ? invitations(setup, depots, navigator) : List.of();
            return new TodayPanel(overview, new TodayPage(overview, cards, navigator, services, connection, invitations, settled), connection);
        });
    }

    /** What former reports did to a price is read in the background once a company stands on the page. */
    private static EventsCard.Reports reports(ResearchServices services) {
        return services.find(EarningsHistory.class).<EventsCard.Reports>map(history -> company -> {
            history.request(company);
            return history.known(company).orElse(null);
        }).orElse(EventsCard.Reports.none());
    }

    /** The publishers of interest rates; the demo has one of its own. */
    private static Supplier<MarketContext> rates(Clock clock) {
        if (!DemoMode.active()) return () -> MarketIntel.get().context();
        MarketContext invented = new MarketContext(null, null, List.of(DemoTodayMarkets.yields(clock)), null, null, clock);
        return () -> invented;
    }

    /** The ways to begin. One that the program does not have yet is not offered. */
    private static List<WelcomeView.Invitation> invitations(ResearchSetup setup, Depots depots, TodayNavigator navigator) {
        List<WelcomeView.Invitation> invitations = new ArrayList<>();
        invitations.add(new WelcomeView.Invitation(Icons.PLUG, "Bei comdirect anmelden", "Deine Kurse, dein Depot und deine Orders", true, setup.context().connection()::connect));
        if (depots != null && depots.practice() != null) {
            invitations.add(new WelcomeView.Invitation(Icons.WALLET, "Mit dem Übungskonto beginnen", "Kaufen und verkaufen mit Spielgeld", false,
                    () -> navigator.go(TodayTarget.in(PanelKind.PORTFOLIO, DepotCard.PRACTICE))));
        }
        setup.services().find(SchoolDesk.class).ifPresent(school -> invitations.add(new WelcomeView.Invitation(Icons.SCHOOL, "Rundgang mit dem Berater",
                "Das Programm in ein paar Minuten kennenlernen", false, () -> school.start("programm/erste-schritte"))));
        return invitations;
    }
}
