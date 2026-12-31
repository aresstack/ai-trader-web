package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Part;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Gathers the facts of the pages somebody looks at. Every part of a page has a source of its own: what is
 * kept on this computer appears at once, then all sources are asked side by side, the important ones first.
 * A page two windows show is read once, and what was read stays for the next look.
 *
 * <p>May be used from any thread. Watchers hear of a change on the thread that read it, one change after
 * the other; they must not wait for anything.
 */
public final class StockBriefings implements AutoCloseable {
    /** Reads one part of a page. */
    public interface Source<T> {
        /** What is kept on this computer. Quick; null when there is nothing. */
        T stored(Subject subject);

        /**
         * Asks for the current state. Blocking.
         *
         * @throws RuntimeException with a sentence for the user when nothing could be read
         */
        void read(Subject subject, Answer<T> answer);
    }

    /** Takes what a source has read. */
    public interface Answer<T> {
        /** The value, or a more complete one than before; null says the source knows nothing about the security. */
        void found(T value);

        /** False once nobody looks at the page any more; a long reading stops then. */
        boolean wanted();

        /** Whether a window shows it, and not only somebody who goes through a whole list of securities needs it. */
        boolean shown();
    }

    /** Hears about the changes of one page. The subject may change once: when a derivative's underlying becomes known. */
    public interface Watcher {
        void changed(Subject subject, BriefingFacts facts);
    }

    public record Known(Subject subject, BriefingFacts facts) {
    }

    /** Ranks of the sources: a lower one is asked first. */
    public static final int FIRST = 1, SOON = 2, LATER = 3, LAST = 4;

    private static final int READERS = 4;
    private static final int KEPT_PAGES = 40;

    private record Step<T>(Part<T> part, int rank, Duration reuse, Set<SecurityForm> forms, Source<T> source) {
    }

    /**
     * @param parts  what the watcher shows; null for everything
     * @param window whether the user sees it
     */
    private record Look(Watcher watcher, Set<Part<?>> parts, boolean window) {
        private boolean at(Part<?> part) {
            return parts == null || parts.contains(part);
        }
    }

    private static final class Page {
        private Subject subject;
        private BriefingFacts facts = BriefingFacts.none();
        private final Set<Part<?>> opened = new HashSet<>();
        private final Set<Part<?>> running = new HashSet<>();
        private final Map<Part<?>, Instant> asked = new HashMap<>();
        private final List<Look> looks = new CopyOnWriteArrayList<>();

        private Page(Subject subject) {
            this.subject = subject;
        }

        private void tell() {
            for (Look look : looks) look.watcher().changed(subject, facts);
        }

        /** Whether somebody looks at this part. The product's data are always needed: they name the underlying. */
        private boolean wants(Part<?> part) {
            return !looks.isEmpty() && (part == BriefingFacts.PRODUCT || looks.stream().anyMatch(look -> look.at(part)));
        }

        private boolean shows(Part<?> part) {
            return looks.stream().anyMatch(look -> look.window() && look.at(part));
        }
    }

    private final Clock clock;
    private final Executor workers;
    private final Supplier<MarketMap> map;
    private final List<Step<?>> steps = new CopyOnWriteArrayList<>();
    private final Map<String, Page> pages = new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Page> eldest) {
            return size() > KEPT_PAGES && eldest.getValue().looks.isEmpty();
        }
    };

    /** @param map the collected index members, to find the home market of a derivative's underlying */
    public StockBriefings(Clock clock, Supplier<MarketMap> map) {
        this(clock, map, new Readers());
    }

    StockBriefings(Clock clock, Supplier<MarketMap> map, Executor workers) {
        this.clock = clock;
        this.map = map;
        this.workers = workers;
    }

    /**
     * Adds a source; a later one for the same part replaces the earlier one.
     *
     * @param reuse how long an answer is good while the page is looked at
     * @param forms the kinds of security that have this part
     */
    public synchronized <T> void source(Part<T> part, int rank, Duration reuse, Set<SecurityForm> forms, Source<T> source) {
        steps.removeIf(step -> step.part() == part);
        steps.add(new Step<>(part, rank, reuse, EnumSet.copyOf(forms), source));
    }

    /** Tells the watcher at once what is known and what is being asked, then about every change, until the subscription ends. */
    public Subscription watch(Subject subject, Watcher watcher) {
        return watch(subject, null, watcher);
    }

    /**
     * For a window that shows only some parts of a page: nothing else is read for it. It is told about every change
     * all the same, because another window may look at the same page.
     *
     * @param parts what is shown; null for everything
     */
    public Subscription watch(Subject subject, Set<Part<?>> parts, Watcher watcher) {
        return look(subject, new Look(watcher, parts == null ? null : Set.copyOf(parts), true));
    }

    private Subscription look(Subject subject, Look look) {
        Page page = page(subject);
        page.looks.add(look);
        if (!load(page, false)) {
            synchronized (page) {
                look.watcher().changed(page.subject, page.facts);
            }
        }
        return () -> page.looks.remove(look);
    }

    /** What is known about a security without asking anyone. */
    public Known known(Subject subject) {
        Page page = page(subject);
        synchronized (page) {
            return new Known(page.subject, page.facts);
        }
    }

    /** What is known about the pages somebody looks at right now. */
    public List<Known> watched() {
        List<Known> watched = new ArrayList<>();
        for (Page page : all()) {
            synchronized (page) {
                if (!page.looks.isEmpty()) watched.add(new Known(page.subject, page.facts));
            }
        }
        return watched;
    }

    /**
     * Everything about a security at once, for a caller without a window. Blocking.
     *
     * @param patience after this time whatever is known has to do
     */
    public Known complete(Subject subject, Duration patience) {
        Page page = page(subject);
        // Waits on the page itself: a second lock would stand crosswise to the reader, who tells the watchers while it holds the page.
        Watcher waiting = (changed, facts) -> {
            synchronized (page) {
                page.notifyAll();
            }
        };
        long end = System.nanoTime() + patience.toNanos();
        try (Subscription ignored = look(subject, new Look(waiting, null, false))) {
            synchronized (page) {
                while (!settled(page)) {
                    long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
                    if (left <= 0) break;
                    page.wait(Math.min(left, 250));
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        return known(subject);
    }

    /** Whether everything but the comparison with other companies has been read. */
    private boolean settled(Page page) {
        synchronized (page) {
            for (Step<?> step : steps) if (step.rank() < LAST && page.running.contains(step.part())) return false;
            return true;
        }
    }

    /** Asks again for whatever is too old on the pages somebody looks at; called now and then. */
    public void tick() {
        for (Page page : all()) if (!page.looks.isEmpty()) load(page, false);
    }

    /** Asks again for everything somebody looks at about this security. */
    public void refresh(Subject subject) {
        load(page(subject), true);
    }

    /** Asks again for what is missing: a connection, a login or a key has arrived. */
    public void retry() {
        for (Page page : all()) {
            synchronized (page) {
                page.asked.keySet().removeIf(part -> !page.facts.fact(part).known() || !page.facts.fact(part).problem().isEmpty());
            }
            if (!page.looks.isEmpty()) load(page, false);
        }
    }

    /** What is kept about a part has changed, e.g. because another window read it: the pages concerned take it over. */
    public void changed(Part<?> part, Predicate<Subject> concerned) {
        for (Step<?> step : steps) {
            if (step.part() != part) continue;
            for (Page page : all()) {
                boolean affected;
                synchronized (page) {
                    affected = page.opened.contains(part) && concerned.test(page.subject);
                }
                if (affected) submit(0, () -> takeStored(page, step, true));
            }
        }
    }

    private Page page(Subject subject) {
        synchronized (pages) {
            String key = subject.key() + "|" + subject.home().id();
            Page page = pages.computeIfAbsent(key, unknown -> new Page(subject));
            synchronized (page) {
                Instrument known = page.subject.company(), named = subject.company();
                boolean product = subject.form() == SecurityForm.DERIVATIVE;
                if (product && known != null && named != null && !known.id().equals(named.id())) {
                    // The user has said that another underlying is meant: everything read so far was about the wrong one.
                    page = new Page(subject);
                    pages.put(key, page);
                } else if (!product || named != null) {
                    // The venue the user looks at may have changed; it is no reason to read the page again.
                    page.subject = subject;
                }
            }
            return page;
        }
    }

    private List<Page> all() {
        synchronized (pages) {
            return List.copyOf(pages.values());
        }
    }

    /** @return whether something is asked now and the watchers were told so */
    private boolean load(Page page, boolean force) {
        List<Runnable> jobs = new ArrayList<>();
        synchronized (page) {
            Instant now = clock.instant();
            for (Step<?> step : steps) {
                if (!step.forms().contains(page.subject.form()) || !page.wants(step.part())) continue;
                // A derivative's page tells the story of its underlying; until that is known there is nothing else to ask.
                if (step.part() != BriefingFacts.PRODUCT && page.subject.company() == null) continue;
                if (page.opened.add(step.part())) jobs.add(() -> submit(0, () -> takeStored(page, step, false)));
                if (page.running.contains(step.part())) continue;
                Instant asked = page.asked.get(step.part());
                if (!force && asked != null && asked.plus(step.reuse()).isAfter(now)) continue;
                page.asked.put(step.part(), now);
                page.running.add(step.part());
                page.facts = page.facts.loading(step.part());
                jobs.add(() -> submit(step.rank(), () -> read(page, step)));
            }
            if (!jobs.isEmpty()) page.tell();
        }
        jobs.forEach(Runnable::run);
        return !jobs.isEmpty();
    }

    private <T> void takeStored(Page page, Step<T> step, boolean changed) {
        Subject subject;
        synchronized (page) {
            subject = page.subject;
        }
        T value;
        try {
            value = step.source().stored(subject);
        } catch (RuntimeException unreadable) {
            return; // A damaged file is no reason to stop; the source is asked anyway.
        }
        if (value == null) return;
        synchronized (page) {
            // The source may have been faster than the disk.
            if (!changed && page.facts.fact(step.part()).known()) return;
            if (!value.equals(page.facts.fact(step.part()).value())) take(page, step, value);
        }
        followCompany(page, step, value);
    }

    private static <T> void take(Page page, Step<T> step, T value) {
        page.facts = page.facts.partly(step.part(), value, null);
        page.tell();
    }

    private <T> void read(Page page, Step<T> step) {
        Subject subject;
        synchronized (page) {
            subject = page.subject;
            if (!page.wants(step.part())) {
                // Nobody waited for it; the next look asks again.
                page.running.remove(step.part());
                page.asked.remove(step.part());
                page.facts = page.facts.finished(step.part());
                return;
            }
        }
        String problem = "";
        try {
            step.source().read(subject, new Answer<>() {
                @Override public void found(T value) {
                    synchronized (page) {
                        page.facts = page.facts.partly(step.part(), value, clock.instant());
                        page.tell();
                    }
                    followCompany(page, step, value);
                }

                @Override public boolean wanted() {
                    return page.wants(step.part());
                }

                @Override public boolean shown() {
                    return page.shows(step.part());
                }
            });
        } catch (RuntimeException failure) {
            problem = failure.getMessage() == null || failure.getMessage().isBlank() ? step.part().label() + " konnten nicht geladen werden." : failure.getMessage();
        }
        synchronized (page) {
            page.running.remove(step.part());
            page.facts = problem.isEmpty() ? page.facts.finished(step.part()) : page.facts.failed(step.part(), problem);
            page.tell();
        }
    }

    /** With the product's data its underlying is known, and the rest of the page can be read. */
    private void followCompany(Page page, Step<?> step, Object value) {
        if (step.part() != BriefingFacts.PRODUCT || !(value instanceof ProductState state) || state.underlying() == null) return;
        synchronized (page) {
            if (page.subject.company() != null) return;
            page.subject = page.subject.withCompany(state.underlying(), map.get());
        }
        load(page, false);
    }

    private void submit(int rank, Runnable work) {
        try {
            if (workers instanceof Readers readers) readers.execute(rank, work);
            else workers.execute(work);
        } catch (RejectedExecutionException closing) {
            // The application is shutting down.
        }
    }

    @Override public void close() {
        if (workers instanceof Readers readers) readers.shutdownNow();
    }

    /** A few threads that take the most important job first. */
    private static final class Readers extends ThreadPoolExecutor {
        private record Job(int rank, long number, Runnable work) implements Runnable, Comparable<Job> {
            @Override public void run() {
                work.run();
            }

            @Override public int compareTo(Job other) {
                return rank != other.rank ? Integer.compare(rank, other.rank) : Long.compare(number, other.number);
            }
        }

        private final AtomicLong numbers = new AtomicLong();

        private Readers() {
            super(READERS, READERS, 30, TimeUnit.SECONDS, new PriorityBlockingQueue<>(), work -> {
                Thread thread = new Thread(work, "Aktienüberblick");
                thread.setDaemon(true);
                return thread;
            });
            allowCoreThreadTimeOut(true);
        }

        private void execute(int rank, Runnable work) {
            execute(new Job(rank, numbers.incrementAndGet(), work));
        }
    }

    /** For callers that only need a page when somebody already looks at it. */
    public Optional<Known> watched(String key) {
        return watched().stream().filter(known -> known.subject().key().equals(key)).findFirst();
    }
}
