package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Asks the sources nobody has needed yet, a while after the start and after the login, so that the list and
 * the log say which of them deliver without the user trying each one. Most sources are asked by the windows
 * anyway by then; what is left costs one small question each. Those that cost more, a start of the browser
 * or one of a few requests a day, are asked once a day.
 */
public final class SourceChecks implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger("com.aresstack.aitrader.sources");
    static final Duration AFTER_START = Duration.ofSeconds(60);
    static final Duration AFTER_LOGIN = Duration.ofSeconds(75);
    private static final Duration MOST = Duration.ofSeconds(100);
    private static final Duration FRESH = Duration.ofMinutes(20);
    private static final Duration FRESH_COSTLY = Duration.ofHours(20);
    /** Read with a browser of their own, so one after the other. */
    private static final List<String> BROWSER = List.of(SourceCatalog.INFORMER.id(), SourceCatalog.CUSTOMER.id());
    private static final Set<String> COSTLY = Set.of(SourceCatalog.INFORMER.id(), SourceCatalog.CUSTOMER.id(), SourceCatalog.MARKETAUX.id());

    private final DataSources sources;
    private final Clock clock;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "source-checks");
        thread.setDaemon(true);
        return thread;
    });

    public SourceChecks(DataSources sources, Clock clock) {
        this.sources = sources;
        this.clock = clock;
    }

    /** The program has just started. */
    public void started() {
        timer.schedule(this::run, AFTER_START.toSeconds(), TimeUnit.SECONDS);
    }

    /** The broker's login succeeded: what waited for it can be asked now. */
    public void connected() {
        timer.execute(sources::look);
        timer.schedule(this::run, AFTER_LOGIN.toSeconds(), TimeUnit.SECONDS);
    }

    /** The broker's session ended. */
    public void disconnected() {
        timer.execute(sources::look);
    }

    void run() {
        try {
            sources.look();
            List<String> due = due(sources.untried(), sources.all(), clock.instant());
            List<String> quick = due.stream().filter(id -> !BROWSER.contains(id)).toList();
            sources.check(quick, MOST);
            for (String id : BROWSER) if (due.contains(id)) sources.check(id);
            LOG.info(sources.summary());
        } catch (RuntimeException failure) {
            LOG.warning("Datenquellen konnten nicht geprüft werden: " + failure.getMessage());
        }
    }

    /** The user asks for all of them: everything that can answer is asked now, the browser's pages last. */
    public static void all(DataSources sources) {
        sources.look();
        List<String> ids = new ArrayList<>(sources.ids());
        ids.removeAll(BROWSER);
        sources.check(ids, MOST);
        BROWSER.forEach(sources::check);
    }

    static List<String> due(List<String> untried, List<SourceStatus> all, Instant now) {
        List<String> due = new ArrayList<>();
        for (SourceStatus status : all) {
            String id = status.source().id();
            if (!untried.contains(id)) continue;
            Duration fresh = COSTLY.contains(id) ? FRESH_COSTLY : FRESH;
            if (status.delivered() == null || status.delivered().plus(fresh).isBefore(now)) due.add(id);
        }
        return due;
    }

    @Override public void close() {
        timer.shutdownNow();
    }
}
