package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.MarketIndex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Keeps the index data usable without the user knowing how it is collected: the index list is
 * fetched when there is none and refreshed in the background when it is old; members are fetched
 * when an index is looked at and has none or old ones. Collections run one after another on the
 * executor, the newest request for a shown index goes first, and a failed item is not retried
 * automatically until {@link Freshness#retryAfterFailure()} has passed.
 *
 * <p>Screener, sectors and index watchlists use the members of indexes nobody looks at. Whoever has a clock calls
 * {@link #renewOne} now and then, so that these lists do not grow old either; that goes on without a word on the screen.
 *
 * <p>Status messages are written for the user: what is loaded, how far it is, and what went wrong
 * in plain words. Stored data stays visible throughout.
 */
public final class IndexAutoUpdate {
    /** When stored data counts as old. */
    public record Freshness(Duration catalog, Duration members, Duration retryAfterFailure) {
        public static final Freshness DEFAULT = new Freshness(Duration.ofDays(7), Duration.ofDays(7), Duration.ofMinutes(15));
    }

    /** Between two indexes that are renewed without anybody waiting for them, and until old ones are looked for again. */
    private static final Duration NEXT_INDEX = Duration.ofMinutes(1), LOOK_AGAIN = Duration.ofHours(1);
    /** An index the provider could not show is tried again on the next day, one without any list much later. */
    private static final Duration AFTER_ERROR = Duration.ofDays(1), WITHOUT_LIST = Duration.ofDays(30);
    private static final Duration LONGEST_BREAK = Duration.ofHours(4);

    public enum Phase { IDLE, LOADING, FAILED }

    /**
     * What the user should see. {@code step}/{@code total} are 0 when the progress is unknown.
     *
     * @param firstLoad true while the very first index list is loaded and nothing can be shown yet
     */
    public record Status(Phase phase, String message, int step, int total, boolean firstLoad) {
        public static final Status IDLE = new Status(Phase.IDLE, "", 0, 0, false);

        public boolean loading() {
            return phase == Phase.LOADING;
        }

        /** 0..1, or -1 when the progress is unknown. */
        public double progress() {
            return total <= 0 ? -1 : Math.min(1.0, (double) step / total);
        }
    }

    /** Somebody waits for it, somebody has asked for it whatever its age, or nobody knows of it. */
    private enum Wish { WAITED_FOR, FORCED, QUIET }

    private sealed interface Task {
        Wish wish();

        record Catalog(Wish wish) implements Task { }

        record Members(String isin, Wish wish) implements Task { }

        default boolean quiet() {
            return wish() == Wish.QUIET;
        }
    }

    private final IndexDirectory directory;
    private final Executor executor;
    private final Clock clock;
    private final Freshness freshness;
    private final List<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
    private final Deque<Task> queue = new ArrayDeque<>();
    private final Map<String, Instant> failures = new HashMap<>();
    private Task running;
    private int batchDone;
    /** Quiet readings that failed one after the other, and whether the last one's break is still to be taken. */
    private int quietFailures;
    private boolean breakDue;
    private volatile Status status = Status.IDLE;

    public IndexAutoUpdate(IndexDirectory directory, Executor executor) {
        this(directory, executor, Clock.systemUTC(), Freshness.DEFAULT);
    }

    public IndexAutoUpdate(IndexDirectory directory, Executor executor, Clock clock, Freshness freshness) {
        this.directory = Objects.requireNonNull(directory, "directory");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.freshness = Objects.requireNonNull(freshness, "freshness");
        directory.observe(this::onDirectoryEvent);
    }

    public IndexDirectory directory() {
        return directory;
    }

    public Status status() {
        return status;
    }

    /** The listener gets the current status at once and every change afterwards, on the collecting thread. */
    public Subscription observe(Consumer<Status> listener) {
        listeners.add(listener);
        listener.accept(status);
        return () -> listeners.remove(listener);
    }

    /** Load the index list if there is none, refresh it in the background if it is old. */
    public void ensureCatalog() {
        IndexCatalog catalog = directory.catalog();
        if (catalog.isEmpty() || age(catalog.collectedAt()).compareTo(freshness.catalog()) > 0) {
            if (!recentlyFailed("catalog")) enqueue(new Task.Catalog(Wish.WAITED_FOR), true);
        }
    }

    /** Members of an index the user is looking at: fetched first when missing or old. */
    public void ensureMembers(String isin) {
        if (needsMembers(isin) && !recentlyFailed(isin)) enqueue(new Task.Members(isin, Wish.WAITED_FOR), true);
    }

    /** Members of several indexes, behind anything the user is looking at. */
    public void ensureMembers(List<String> isins) {
        for (String isin : isins) {
            if (needsMembers(isin) && !recentlyFailed(isin)) enqueue(new Task.Members(isin, Wish.WAITED_FOR), false);
        }
    }

    /** Manual refresh: the index list and, if given, the members of the shown index, regardless of age. */
    public void refreshNow(String shownIsin) {
        synchronized (this) {
            failures.clear();
        }
        if (shownIsin != null) enqueue(new Task.Members(shownIsin, Wish.FORCED), true);
        enqueue(new Task.Catalog(Wish.FORCED), true);
    }

    /**
     * Renews one old list in the background: the index list itself, else the members of an index, those of {@code first}
     * before all others and the oldest before the newer ones. Nothing happens while something is being read already.
     *
     * @return when to call again; longer and longer while the provider does not answer
     */
    public Duration renewOne(Collection<String> first) {
        synchronized (this) {
            if (running != null) return NEXT_INDEX;
            if (breakDue) {
                breakDue = false;
                Duration pause = freshness.retryAfterFailure().multipliedBy(1L << Math.min(quietFailures - 1, 8));
                return pause.compareTo(LONGEST_BREAK) > 0 ? LONGEST_BREAK : pause;
            }
        }
        IndexCatalog catalog = directory.catalog();
        if (catalog.isEmpty() || age(catalog.collectedAt()).compareTo(freshness.catalog()) > 0) {
            if (!recentlyFailed("catalog")) {
                enqueue(new Task.Catalog(Wish.QUIET), false);
                return NEXT_INDEX;
            }
        }
        Map<String, Instant> old = new HashMap<>();
        for (MarketIndex index : catalog.indexes()) {
            Optional<IndexComposition> last = directory.lastReading(index.isin());
            if (last.map(reading -> age(reading.collectedAt()).compareTo(patience(reading.status())) > 0).orElse(true) && !recentlyFailed(index.isin())) {
                old.put(index.isin(), last.map(IndexComposition::collectedAt).orElse(Instant.EPOCH));
            }
        }
        Optional<String> next = old.keySet().stream()
                .min(Comparator.comparing((String isin) -> !first.contains(isin)).thenComparing(old::get).thenComparing(Comparator.naturalOrder()));
        next.ifPresent(isin -> enqueue(new Task.Members(isin, Wish.QUIET), false));
        return next.isPresent() ? NEXT_INDEX : LOOK_AGAIN;
    }

    private Duration patience(IndexComposition.Status status) {
        return switch (status) {
            case COMPLETE, PARTIAL -> freshness.members();
            case ERROR -> AFTER_ERROR;
            case UNAVAILABLE -> WITHOUT_LIST;
        };
    }

    /** True when the index has no members yet, they are old, or the last attempt failed long enough ago. */
    public boolean needsMembers(String isin) {
        Optional<IndexComposition> latest = directory.lastReading(isin);
        if (latest.isEmpty()) return true;
        Duration limit = latest.get().status() == IndexComposition.Status.ERROR ? freshness.retryAfterFailure() : freshness.members();
        return age(latest.get().collectedAt()).compareTo(limit) > 0;
    }

    /** True while the given index's members are being fetched or waiting to be. */
    public synchronized boolean pending(String isin) {
        if (running instanceof Task.Members members && members.isin().equalsIgnoreCase(isin)) return true;
        return queue.stream().anyMatch(task -> task instanceof Task.Members members && members.isin().equalsIgnoreCase(isin));
    }

    private void enqueue(Task task, boolean front) {
        boolean start;
        synchronized (this) {
            if (same(task, running) && task.wish() != Wish.FORCED) return;
            queue.removeIf(queued -> same(queued, task));
            if (front) queue.addFirst(task);
            else queue.addLast(task);
            start = running == null;
            if (start) {
                running = queue.pollFirst();
                batchDone = 0;
            }
        }
        if (start) executor.execute(this::drain);
    }

    private static boolean same(Task a, Task b) {
        if (a instanceof Task.Catalog && b instanceof Task.Catalog) return true;
        return a instanceof Task.Members first && b instanceof Task.Members second && first.isin().equalsIgnoreCase(second.isin());
    }

    private void drain() {
        String lastFailure = null;
        boolean spoken = false;
        while (true) {
            Task task;
            synchronized (this) {
                task = running;
            }
            if (task == null) break;
            String failure = run(task);
            if (task.quiet()) {
                synchronized (this) {
                    quietFailures = failure == null ? 0 : quietFailures + 1;
                    breakDue = failure != null;
                }
            } else {
                spoken = true;
                if (failure != null) lastFailure = failure;
            }
            synchronized (this) {
                if (!task.quiet()) batchDone++;
                running = queue.pollFirst();
                if (running == null) {
                    batchDone = 0;
                    break;
                }
            }
        }
        if (spoken) publish(lastFailure == null ? Status.IDLE
                : new Status(Phase.FAILED, lastFailure + (directory.catalog().isEmpty() ? "" : " Angezeigt wird der gespeicherte Stand."), 0, 0, false));
    }

    /** Runs one task; returns the user-facing failure text or null. */
    private String run(Task task) {
        try {
            switch (task) {
                case Task.Catalog catalog -> {
                    boolean first = directory.catalog().isEmpty();
                    if (!catalog.quiet()) publish(new Status(Phase.LOADING, first ? "Indizes werden erstmals von Comdirect geladen …"
                            : "Indexliste wird im Hintergrund aktualisiert …", 0, 0, first));
                    directory.refreshCatalog();
                    clearFailure("catalog");
                }
                case Task.Members members -> {
                    String name = directory.catalog().byIsin(members.isin()).map(MarketIndex::name).orElse(members.isin());
                    int total;
                    synchronized (this) {
                        total = batchDone + 1 + queue.size();
                    }
                    if (!members.quiet()) publish(new Status(Phase.LOADING, "Mitglieder werden geladen: " + name, total > 1 ? batchDone + 1 : 0,
                            total > 1 ? total : 0, false));
                    IndexComposition composition = directory.refreshComposition(members.isin());
                    if (composition.status() == IndexComposition.Status.ERROR) {
                        markFailure(members.isin());
                        return name + ": " + describe(composition.error());
                    }
                    clearFailure(members.isin());
                }
            }
            return null;
        } catch (RuntimeException failure) {
            markFailure(task instanceof Task.Members members ? members.isin() : "catalog");
            String prefix = task instanceof Task.Members members
                    ? directory.catalog().byIsin(members.isin()).map(MarketIndex::name).orElse(members.isin()) + ": " : "";
            return prefix + describe(failure.getMessage());
        }
    }

    private void onDirectoryEvent(IndexDirectory.Event event) {
        if (!(event instanceof IndexDirectory.Event.Progress progress)) return;
        Task task;
        synchronized (this) {
            task = running;
        }
        if (!(task instanceof Task.Catalog) || task.quiet()) return;
        boolean first = status.firstLoad();
        String label = progress.label();
        publish(new Status(Phase.LOADING, (first ? "Indizes werden erstmals von Comdirect geladen · " : "Indexliste wird aktualisiert · ")
                + label, progress.step(), progress.total(), first));
    }

    private synchronized boolean recentlyFailed(String key) {
        Instant at = failures.get(key.toUpperCase(Locale.ROOT));
        return at != null && age(at).compareTo(freshness.retryAfterFailure()) < 0;
    }

    private synchronized void markFailure(String key) {
        failures.put(key.toUpperCase(Locale.ROOT), clock.instant());
    }

    private synchronized void clearFailure(String key) {
        failures.remove(key.toUpperCase(Locale.ROOT));
    }

    private Duration age(Instant at) {
        return Duration.between(at, clock.instant());
    }

    private void publish(Status next) {
        status = next;
        for (Consumer<Status> listener : listeners) listener.accept(next);
    }

    /** A collector failure in plain words; technical details only where nothing better is known. */
    public static String describe(String technical) {
        String text = technical == null ? "" : technical.strip();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("chromium distribution") || lower.contains("executable doesn't exist") || lower.contains("browsertype.launch")) {
            return "Für das Laden der Comdirect-Daten wird Microsoft Edge oder Google Chrome benötigt; der Browser konnte nicht gestartet werden.";
        }
        if (lower.contains("net::err") || lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("unknownhost") || lower.contains("connection")) {
            return "Comdirect ist gerade nicht erreichbar (Netzwerk oder Zeitüberschreitung). Später erneut versuchen.";
        }
        if (lower.contains("python")) {
            return "Die Datenerhebung konnte nicht gestartet werden.";
        }
        if (lower.contains("index entries were found") || lower.contains("no index overview table")
                || lower.contains("table")) {
            return "Comdirect hat die Seite nicht wie erwartet geliefert; möglicherweise hat sich die Seite geändert.";
        }
        if (text.isEmpty()) return "Die Comdirect-Daten konnten nicht gelesen werden.";
        String firstLine = text.lines().findFirst().orElse(text);
        return "Die Comdirect-Daten konnten nicht gelesen werden ("
                + (firstLine.length() > 140 ? firstLine.substring(0, 140) + " …" : firstLine) + ").";
    }
}
