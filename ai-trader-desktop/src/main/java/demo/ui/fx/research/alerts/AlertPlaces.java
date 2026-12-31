package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.sources.OwnLists;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ScreenerCondition;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.events.EventViews;
import javafx.application.Platform;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/** Where a click on an alarm leads: to the chart of its security, or to the window that shows what it waited for. */
final class AlertPlaces implements AlertNotices.Places {
    private static final System.Logger LOG = System.getLogger(AlertPlaces.class.getName());
    /** In front of the key of a reminder the event calendar has set. */
    private static final String EVENT = "event:";

    private final Executor worker;
    private final Predicate<PanelKind> offered;
    private final UnaryOperator<Instrument> subject;
    private final Supplier<Optional<AlertSearches>> searches;
    private final Supplier<Optional<EventViews>> events;
    private final Supplier<Optional<PracticeDesk>> practice;
    private final Function<Alert, Runnable> plans;
    private final BiConsumer<String, String> watchlists;
    private final BiConsumer<String, Collection<String>> alarms;

    /**
     * @param offered  whether the program has a window of this kind
     * @param subject  the security that moves another one: the underlying of a warrant, else the very one
     * @param searches brings a saved search on screen
     * @param events   shows a certain date in the calendar
     * @param practice the practice accounts, where a position can be sold
     * @param plans    brings the trade plan on screen an alarm belongs to; null for one that belongs to none
     * @param watchlists shows in a window, named first, the watchlist with this id
     * @param alarms   puts the alarms with these ids on top in a window of the alarms, named first
     */
    AlertPlaces(Executor worker, Predicate<PanelKind> offered, UnaryOperator<Instrument> subject, Supplier<Optional<AlertSearches>> searches,
                Supplier<Optional<EventViews>> events, Supplier<Optional<PracticeDesk>> practice, Function<Alert, Runnable> plans,
                BiConsumer<String, String> watchlists, BiConsumer<String, Collection<String>> alarms) {
        this.worker = worker;
        this.offered = offered;
        this.subject = subject;
        this.searches = searches;
        this.events = events;
        this.practice = practice;
        this.plans = plans;
        this.watchlists = watchlists;
        this.alarms = alarms;
    }

    @Override public Runnable of(Alert alert) {
        Runnable window = window(alert);
        if (window != null) return window;
        // The same goes for a barrier.
        Runnable chart = chart(alert.condition().kind().equals(KnockOutCondition.KIND) ? about(alert) : alert.instrument());
        return chart != null ? chart : list(List.of(alert.id()));
    }

    /** The window that shows what the alarm waited for; null where that is a chart. */
    Runnable window(Alert alert) {
        if (alert.condition() instanceof ListCondition whole) return list(whole.list());
        if (alert.condition() instanceof ScreenerCondition search && searches.get().isPresent()) {
            return () -> worker.execute(() -> searches.get().ifPresent(found -> found.open(search.profile())));
        }
        if (alert.key().startsWith(EVENT) && offered.test(PanelKind.EVENT_CALENDAR)) {
            Runnable calendar = open(PanelKind.EVENT_CALENDAR, null);
            // The window learns which date is wanted whether it is open already or not.
            return () -> {
                events.get().ifPresent(views -> views.open(null, alert.key().substring(EVENT.length())));
                calendar.run();
            };
        }
        Runnable plan = plans.apply(alert);
        if (plan != null) return plan;
        PanelKind kind = kind(alert);
        // News and figures are about what moves the product, not about the product.
        return kind == null || !offered.test(kind) ? null : open(kind, kind.instrumentBound() ? about(alert) : null);
    }

    private Instrument about(Alert alert) {
        return alert.instrument() == null ? null : subject.apply(alert.instrument());
    }

    @Override public Runnable list(Collection<String> first) {
        return offered.test(PanelKind.ALERTS) ? open(PanelKind.ALERTS, null, window -> alarms.accept(window, first)) : null;
    }

    /** At its stop or target a practice position is mostly sold: the ticket opens filled in, and nothing is sent. */
    @Override public Optional<Notice.Action> next(Alert alert) {
        PositionAlarms.Position watched = PositionAlarms.of(alert).orElse(null);
        PracticeDesk desk = practice.get().orElse(null);
        if (watched == null || watched.practice() == null || desk == null) return Optional.empty();
        AccountId account = watched.practice();
        return desk.broker().positions(account).stream().filter(position -> position.instrument().id().equals(watched.instrumentId())).findFirst()
                .map(position -> Notice.Action.of("Verkaufen", () -> Platform.runLater(() -> {
                    desk.choose(account);
                    desk.prepare(new PracticeTicket(position.instrument(), position.listing(), OrderDraft.Side.SELL,
                            desk.broker().free(account, watched.instrumentId()), null, null, null, ""));
                })));
    }

    /** A list an alarm is for as a whole: the depot, or a watchlist; null while there is no window for it. */
    private Runnable list(String list) {
        boolean depot = list.equals(OwnLists.DEPOT) || list.equals(OwnLists.UNDERLYINGS);
        if (depot) return offered.test(PanelKind.PORTFOLIO) ? open(PanelKind.PORTFOLIO, null) : null;
        return offered.test(PanelKind.WATCHLIST) ? open(PanelKind.WATCHLIST, null, window -> watchlists.accept(window, list)) : null;
    }

    /** The chart of a security; null without one. */
    Runnable chart(Instrument instrument) {
        return instrument == null ? null : open(PanelKind.CHART, instrument);
    }

    /** Null for the chart. */
    private static PanelKind kind(Alert alert) {
        return switch (alert.condition().kind()) {
            case NewsCondition.KIND -> PanelKind.NEWS;
            case InsiderCondition.KIND -> PanelKind.INSIDER_TRADES;
            case AnalystCondition.KIND -> PanelKind.ANALYSTS;
            case DateCondition.KIND -> PanelKind.EVENT_CALENDAR;
            case ScreenerCondition.KIND -> PanelKind.SCREENER;
            case OrderCondition.KIND -> PanelKind.PORTFOLIO;
            default -> null;
        };
    }

    /** Opening waits for the window, so it never happens on the thread that draws it. */
    private Runnable open(PanelKind kind, Instrument instrument) {
        return open(kind, instrument, window -> { });
    }

    /** @param opened is told which window it is */
    private Runnable open(PanelKind kind, Instrument instrument, Consumer<String> opened) {
        return () -> worker.execute(() -> {
            try {
                opened.accept(Stagehand.get().open(kind, instrument));
            } catch (RuntimeException unopened) {
                LOG.log(System.Logger.Level.WARNING, "Fenster „" + kind.label() + "“ nicht geöffnet", unopened);
            }
        });
    }
}
