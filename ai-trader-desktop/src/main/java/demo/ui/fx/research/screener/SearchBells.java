package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.ScreenerCondition;
import demo.ui.fx.research.screener.SearchDesk.Request;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Tells the user about new hits. A bell is an alarm of the kind "Treffer im Screener", so it stands in the list of all alarms
 * and can be switched off there too; this class sets it, and hands every new hit to {@link AlertDesk#happened}.
 *
 * <p>May be used from any thread.
 */
final class SearchBells implements AutoCloseable {
    private static final String KEY = "search:";
    private static final int TRIES = 40;

    private final Supplier<Optional<AlertDesk>> alerts;
    private final Clock clock;
    private final Instant started;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** When a hit was seen first; guarded by itself, like {@code ran}. */
    private final Map<String, Instant> seen = new HashMap<>();
    private final Set<Request> ran = new HashSet<>();
    private AlertDesk attached;
    private Subscription changes = () -> { };
    private volatile boolean closed;

    /** @param alerts the program's alarms; they may be installed after the searches */
    SearchBells(Supplier<Optional<AlertDesk>> alerts, Clock clock) {
        this.alerts = alerts;
        this.clock = clock;
        this.started = clock.instant();
    }

    /** Which search in which market, as the alarms store it. */
    static String profile(Request place) {
        return place.search() + "@" + place.market();
    }

    static Optional<Request> place(String profile) {
        int at = profile == null ? -1 : profile.indexOf('@');
        return at <= 0 ? Optional.empty() : Optional.of(new Request(profile.substring(at + 1), profile.substring(0, at)));
    }

    /** Called when a bell was switched on or off, here or in the list of alarms. */
    void onChange(Runnable listener) {
        listeners.add(listener);
    }

    /** Waits for the alarms to be installed and then tells the listeners once. */
    void start(Executor worker) {
        attach(worker, TRIES);
    }

    private void attach(Executor worker, int tries) {
        if (closed) return;
        if (desk().isPresent()) {
            listeners.forEach(Runnable::run);
        } else if (tries > 0) {
            CompletableFuture.delayedExecutor(250, TimeUnit.MILLISECONDS, task -> {
                try {
                    worker.execute(task);
                } catch (RejectedExecutionException ending) {
                    // The program ends before it was ready.
                }
            }).execute(() -> attach(worker, tries - 1));
        }
    }

    private synchronized Optional<AlertDesk> desk() {
        if (attached == null && !closed) {
            attached = alerts.get().orElse(null);
            if (attached != null) changes = attached.onChange(() -> listeners.forEach(Runnable::run));
        }
        return Optional.ofNullable(attached);
    }

    boolean on(Request place) {
        return alarm(place).isPresent();
    }

    private Optional<Alert> alarm(Request place) {
        Instant now = clock.instant();
        return desk().flatMap(desk -> desk.find(KEY + profile(place))).filter(alert -> alert.armed(now));
    }

    /** @param name what the user calls it, e.g. "Stark gefallen, S&P 500" */
    void ring(Request place, String name, boolean on) {
        desk().ifPresent(desk -> {
            String key = KEY + profile(place);
            if (!on) desk.remove(key);
            else desk.add(AlertRequest.of(null, null, new ScreenerCondition(profile(place), name)).key(key).repeating());
        });
    }

    /** Every search somebody waits for, also through an alarm that was set in the window of the alarms. */
    Set<Request> watched() {
        Instant now = clock.instant();
        Set<Request> places = new LinkedHashSet<>();
        desk().ifPresent(desk -> desk.all().stream().filter(alert -> alert.armed(now)).forEach(alert -> {
            if (alert.condition() instanceof ScreenerCondition wanted) place(wanted.profile()).ifPresent(places::add);
        }));
        return places;
    }

    /** All alarms on this search, armed or not. */
    private List<Request> places(String search) {
        List<Request> places = new ArrayList<>();
        desk().ifPresent(desk -> desk.all().forEach(alert -> {
            if (alert.condition() instanceof ScreenerCondition wanted) place(wanted.profile()).filter(place -> place.search().equals(search)).ifPresent(places::add);
        }));
        return places;
    }

    /** A deleted search has nothing to tell any more. */
    void forget(String search) {
        desk().ifPresent(desk -> places(search).forEach(place -> desk.remove(KEY + profile(place))));
    }

    /** The search has another name now; its alarms say so too. */
    void renamed(String search, java.util.function.Function<Request, String> name) {
        for (Request place : places(search)) if (on(place)) ring(place, name.apply(place), true);
    }

    /**
     * Hands over the hits that were none the trading day before. What was there before the alarm was set is no news.
     *
     * @param tell false for a result that is only the beginning of one: its hits are remembered, not told
     */
    void found(SearchResult result, boolean tell) {
        if (result.session() == null) return;
        Request place = new Request(result.market(), result.search().id());
        Optional<Alert> alarm = alarm(place);
        String profile = profile(place);
        Instant now = clock.instant();
        List<Happening> news = new ArrayList<>();
        synchronized (seen) {
            // An alarm somebody has set for a search that never ran: what it finds first was there all the time.
            boolean before = ran.add(place) && alarm.filter(set -> set.created().isAfter(started)).isPresent();
            for (Hit hit : result.hits()) {
                if (!hit.fresh()) continue;
                String id = result.session() + ":" + hit.stock().isin() + ":" + profile;
                Instant first = seen.computeIfAbsent(id, key -> before ? started : now);
                news.add(new Happening(Happening.SCREENER, id, first, hit.stock().name(), hit.reason(), Set.of(hit.stock().isin()),
                        Map.of(ScreenerCondition.PROFILE, profile)));
            }
        }
        if (tell && alarm.isPresent() && !news.isEmpty()) desk().ifPresent(desk -> desk.happened(news));
    }

    @Override public synchronized void close() {
        closed = true;
        changes.close();
    }
}
