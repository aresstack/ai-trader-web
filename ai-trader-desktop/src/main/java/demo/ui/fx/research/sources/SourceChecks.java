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
import java.util.function.Consumer;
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
    /** Give only a few answers a day: one that has just delivered is not asked together with all others. */
    private static final Set<String> SCARCE = Set.of(SourceCatalog.MARKETAUX.id());

    private final DataSources sources;
    private final Clock clock;
    /** The last line about all of them, so that two checks in a row do not write the same one twice. */
    private String told = "";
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

    /** The user has opened the list: whatever nobody has asked yet is asked now. */
    public void opened() {
        timer.execute(() -> look(false));
    }

    /** The broker's session ended. */
    public void disconnected() {
        timer.execute(sources::look);
    }

    void run() {
        look(true);
    }

    /** @param anyway writes the state of all of them to the log also when nothing had to be asked */
    private void look(boolean anyway) {
        try {
            sources.look();
            List<String> due = due(sources.untried(), sources.all(), clock.instant());
            if (due.isEmpty() && !anyway) return;
            ask(sources, due, id -> { });
            String summary = sources.summary();
            if (!summary.equals(told)) LOG.info(summary);
            told = summary;
        } catch (RuntimeException failure) {
            LOG.warning("Datenquellen konnten nicht geprüft werden: " + failure.getMessage());
        }
    }

    /**
     * Asks these sources side by side, those read with a browser one after the other, and waits for their answers.
     *
     * @param through told of each source once it has answered or failed, on some worker
     */
    public static void ask(DataSources sources, List<String> ids, Consumer<String> through) {
        List<Thread> asking = new ArrayList<>();
        for (String id : ids) {
            if (!BROWSER.contains(id)) asking.add(Thread.ofVirtual().name("source-check-" + id).start(() -> one(sources, id, through)));
        }
        for (String id : BROWSER) if (ids.contains(id)) one(sources, id, through);
        long end = System.nanoTime() + MOST.toNanos();
        try {
            // One that never answers must not hold up the others for good; its row tells once it does.
            for (Thread thread : asking) thread.join(Duration.ofNanos(Math.max(1, end - System.nanoTime())));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void one(DataSources sources, String id, Consumer<String> through) {
        try {
            sources.check(id);
        } finally {
            through.accept(id);
        }
    }

    /** What is asked when the user wants to know about all of them. */
    static List<String> all(DataSources sources, Instant now) {
        return sources.all().stream().filter(status -> !SCARCE.contains(status.source().id()) || status.state() != SourceStatus.State.DELIVERS
                || status.delivered() == null || status.delivered().plus(FRESH).isBefore(now)).map(status -> status.source().id()).toList();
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
