package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.local.alerts.JsonAlertStore;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertReason;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import com.aresstack.aitrader.domain.alerts.conditions.VolumeCondition;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.notify.NoticeHistory;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.research.ResearchPanels;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.Comparator;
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
    /** The last trades of a venue come within a moment or not at all; seconds. */
    private static final int PATIENCE = 5;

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
        AlertPlaces places = new AlertPlaces(setup.environment().worker(), kind -> ResearchPanels.offered(context, kind));
        center.history().openWith(notice -> places.chart(notice.instrument()));

        AlertDesk desk = new AlertDesk(kinds(clock), new JsonAlertStore(folder.resolve("alerts.json")),
                AlertMarket.of(context.overview(), context.listingPreference(), listing -> lastTrade(context.timeAndSales(), listing)),
                clock, setup.environment().worker());
        setup.services().provide(AlertDesk.class, desk);
        center.history().openWith(notice -> place(notice, desk, places));
        AlertNotices notices = new AlertNotices(desk, notifications, center::mention, places,
                instrument -> AlertReason.of(setup.services().find(EventCalendar.class).orElse(null), instrument, clock.instant()), clock);
        AlertWatch watch = new AlertWatch(desk, notices, context.connection());
        setup.services().provide(AlertWatch.class, watch);
        watch.start();
    }

    /** What the program can watch for, in the order in which it is offered. */
    private static AlertKinds kinds(Clock clock) {
        return new AlertKinds().register(new PriceCondition.Kind()).register(new ChangeCondition.Kind()).register(new TrailingCondition.Kind())
                .register(new ExtremeCondition.Kind()).register(new VolumeCondition.Kind()).register(new TimeCondition.Kind(clock));
    }

    /** Where a notice of an earlier run leads: to the place of its alarm while there is one, else to its security. */
    private static Runnable place(Notice notice, AlertDesk desk, AlertPlaces places) {
        Runnable chart = places.chart(notice.instrument());
        if (!notice.id().startsWith(AlertNotices.ALERT)) return chart;
        return desk.find(notice.id().substring(AlertNotices.ALERT.length())).map(places::of).orElse(chart);
    }

    /** The newest trade from the list of the last trades; empty when there is none within a moment. */
    private static Optional<MarketDataSnapshot.Quote> lastTrade(TimeAndSales trades, Listing listing) {
        if (trades == null) return Optional.empty();
        CompletableFuture<TickHistorySnapshot> first = new CompletableFuture<>();
        try (Subscription following = trades.follow(listing, TimeAndSalesWindow.TEN_MINUTES, first::complete, first::completeExceptionally)) {
            return first.get(PATIENCE, TimeUnit.SECONDS).ticks().stream().max(Comparator.comparing(TradeTick::time))
                    .map(trade -> new MarketDataSnapshot.Quote(trade.price(), trade.size(), trade.time()));
        } catch (ExecutionException | TimeoutException none) {
            return Optional.empty();
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
