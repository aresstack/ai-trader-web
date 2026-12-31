package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.adapter.local.alerts.JsonAlertStore;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.sources.OwnLists;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.plan.PlanAlarms;
import com.aresstack.aitrader.application.trading.position.PositionSource;
import com.aresstack.aitrader.application.trading.position.PracticePositions;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.notify.NoticeHistory;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.trading.TradingActions;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Entry point of alarms on prices, moves, indicators, news and dates, and of showing notices to the user.
 *
 * <p>Provides {@link NoticeCenter}, which shows whatever any part of the program tells {@link Notifications}, and
 * {@link AlertDesk}, where any part sets alarms. See docs/architecture/kursalarme.md.</p>
 */
public final class AlertsFeature {
    /** The last trades of a venue, or an answer of the windows, come within a moment or not at all; seconds. */
    private static final int PATIENCE = 5;
    /** The depot tells of every new price; what lies in it changes far less often. */
    private static final Duration LISTS = Duration.ofSeconds(1);

    private AlertsFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        Path folder = setup.folder("alerts");
        Clock clock = setup.environment().clock().withZone(ZoneId.systemDefault());

        // Notices first: they show what every part of the program has to tell, with or without alarms.
        Notifications notifications = setup.services().findOr(Notifications.class, new Notifications());
        NoticeSettings.get().install(folder.resolve("notice-settings.json"));
        NoticeCenter center = new NoticeCenter(notifications, new NoticeHistory(folder.resolve("notices.json"), setup.environment().worker()),
                NoticeSettings.get(), clock);
        setup.services().provide(NoticeCenter.class, center);
        AlertSupplies supplies = new AlertSupplies(context, setup.services(), clock);
        setup.services().provide(AlertSupplies.class, supplies);
        // The open windows of the alarms by their ids; only touched on the JavaFX thread.
        Map<String, AlertsPanel> windows = new HashMap<>();
        AlertPlaces places = new AlertPlaces(setup.environment().worker(), kind -> ResearchPanels.offered(context, kind), supplies::subject,
                () -> setup.services().find(AlertSearches.class), () -> setup.services().find(EventViews.class), () -> setup.services().find(PracticeDesk.class),
                alert -> setup.services().find(PlanAlarms.class).flatMap(plans -> plans.plan(alert)).map(plan -> TradingActions.opening(context, plan.id())).orElse(null),
                (window, list) -> Platform.runLater(() -> setup.services().find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(desk -> show(desk, window, list))),
                (window, alarms) -> Platform.runLater(() -> Optional.ofNullable(windows.get(window)).ifPresent(panel -> panel.bring(alarms))));
        center.history().openWith(notice -> places.chart(notice.instrument()));

        Path file = folder.resolve("alerts.json");
        AlertMarket market = AlertMarket.of(context.overview(), context.listingPreference(), listing -> lastTrade(context.timeAndSales(), listing));
        AlertDesk desk = new AlertDesk(supplies.kinds(), new JsonAlertStore(file), market, clock, setup.environment().worker());
        supplies.feed(desk);
        OwnLists lists = lists(setup, supplies);
        setup.services().provide(OwnLists.class, lists);
        desk.lists(lists);
        // An executed order is worth knowing without having to ask for it; it stands in the list like any other alarm.
        boolean first = !Files.exists(file);
        if (first) desk.add(AlertRequest.of(null, null, new OrderCondition()).repeating());
        DemoAlerts demo = setup.services().find(DemoMarket.class).map(prices -> new DemoAlerts(desk, prices, clock)).orElse(null);
        if (first && demo != null) demo.fill(context.connection());
        setup.services().provide(AlertDesk.class, desk);
        center.history().openWith(notice -> AlertNotices.place(notice, desk, places));
        AlertNotices notices = new AlertNotices(desk, notifications, center::mention, places, background(context, setup.services(), supplies, market, clock),
                setup.environment().worker(), clock);
        AlertLines lines = new AlertLines(desk, setup.services().findOr(PriceLines.class, new PriceLines()),
                alert -> setup.services().find(PlanAlarms.class).map(plans -> plans.drawn(alert)).orElse(false), clock);
        AlertActions actions = new AlertActions(desk, supplies, context, lines, clock);
        setup.services().provide(AlertActions.class, actions);
        setup.services().find(InstrumentActions.class).ifPresent(actions::install);
        AlertColumn column = new AlertColumn(desk, actions);
        // The offers outlive the program in a test that starts it twice; each has its own column.
        SuppliedColumn.offer(asking -> asking == context ? column : null);
        AlertMemo memo = new AlertMemo(folder.resolve("window.json"), setup.environment().worker());
        setup.views().panel(PanelKind.ALERTS, (state, with, workspace) -> {
            AlertsPanel panel = new AlertsPanel(desk, actions, supplies, places, center, with, workspace, memo,
                    view -> demo == null ? Optional.empty() : demo.trigger(view), clock, () -> windows.remove(state.panelId()));
            windows.put(state.panelId(), panel);
            return panel;
        });
        AlertWatch watch = new AlertWatch(desk, notices, () -> {
            lines.look();
            column.look();
        }, context.connection());
        setup.services().provide(AlertWatch.class, watch);
        new AlertTools(desk, new AlertUndo(desk, center::mention, clock), world(context, setup.services(), supplies), context.overview(),
                context.listingPreference(), setup.environment().worker(), clock).register(setup.tools());
        PositionAlarms positions = new PositionAlarms(desk, market, supplies::links, listing -> spot(context, listing).map(Spot::price),
                () -> setup.services().find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard).horizon().tradingDays(), clock);
        setup.services().provide(PositionAlarms.class, positions);
        setup.services().provide(PositionOffers.class, offers(context, new PositionOffers(positions, desk, center::mention, places::chart, setup.environment().worker(), clock)));
        watch.start(() -> supplies.followOrders(desk));
    }

    /** The watchlist window shows this list from now on, as if the user had chosen it there. */
    private static void show(FxWorkspace desk, String window, String list) {
        desk.state().panel(window).map(PanelState::settings).filter(PanelSettings.WatchlistSettings.class::isInstance).map(PanelSettings.WatchlistSettings.class::cast)
                .ifPresent(settings -> desk.execute(new WorkspaceCommand.ConfigureWatchlist(window, settings.withWatchlist(list))));
    }

    /** What an alarm can be for as a whole. */
    private static OwnLists lists(ResearchSetup setup, AlertSupplies supplies) {
        DesktopContext context = setup.context();
        List<PositionSource> practice = supplies.practice().<PositionSource>map(PracticePositions::new).map(List::of).orElse(List.of());
        return new OwnLists(context.watchlists(), Holdings.of(context.trading().data()), context.trading().data()::instrument, practice, supplies::links,
                setup.environment().worker(), LISTS).start();
    }

    /** What stands behind an alarm that has gone off, asked from the features of the program that know. */
    private static AlertBackground background(DesktopContext context, ResearchServices services, AlertSupplies supplies, AlertMarket market, Clock clock) {
        OwnPositions positions = new OwnPositions(Holdings.of(context.trading().data()), supplies::practice, supplies::links,
                (product, holding) -> services.find(ProductSituations.class).map(situations -> situations.now(product, holding)), clock);
        return new AlertBackground(services, supplies, market, listing -> spot(context, listing), positions, clock);
    }

    private static Optional<Spot> spot(DesktopContext context, Listing listing) {
        return Spot.of(context.overview().marketData(listing));
    }

    private static PositionOffers offers(DesktopContext context, PositionOffers offers) {
        if (context.accountOverview() != null) context.accountOverview().practice().ifPresent(offers::follow);
        if (context.orders() != null) offers.follow(context.orders().feed(), context.trading().data(), context.overview());
        return offers;
    }

    /** What the advisors' tools ask the rest of the program. */
    private static AlertTools.World world(DesktopContext context, ResearchServices services, AlertSupplies supplies) {
        return new AlertTools.World() {
            @Override public NamedSecurities.Found find(String words) {
                return new NamedSecurities(context.overview(), services.findOr(SecurityLookup.class, new SecurityLookup(List.of(), null))).find(words);
            }

            @Override public Optional<Selection> front() {
                CompletableFuture<Optional<Selection>> front = new CompletableFuture<>();
                Platform.runLater(() -> front.complete(services.find(ActiveDesk.class).map(ActiveDesk::get).flatMap(FxWorkspace::focusSelection)));
                return now(front).orElse(Optional.empty());
            }

            @Override public Instrument subject(Instrument instrument) {
                return supplies.subject(instrument);
            }

            @Override public Optional<LocalDate> lastDay(Instrument instrument) {
                return supplies.links().find(instrument).lastDay();
            }
        };
    }

    /** The newest trade from the list of the last trades; empty when there is none within a moment. */
    private static Optional<MarketDataSnapshot.Quote> lastTrade(TimeAndSales trades, Listing listing) {
        if (trades == null) return Optional.empty();
        CompletableFuture<TickHistorySnapshot> first = new CompletableFuture<>();
        try (Subscription following = trades.follow(listing, TimeAndSalesWindow.TEN_MINUTES, first::complete, first::completeExceptionally)) {
            return now(first).flatMap(found -> found.ticks().stream().max(Comparator.comparing(TradeTick::time)))
                    .map(trade -> new MarketDataSnapshot.Quote(trade.price(), trade.size(), trade.time()));
        }
    }

    /** What is there within a moment. */
    private static <T> Optional<T> now(CompletableFuture<T> coming) {
        try {
            return Optional.ofNullable(coming.get(PATIENCE, TimeUnit.SECONDS));
        } catch (ExecutionException | TimeoutException none) {
            return Optional.empty();
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
