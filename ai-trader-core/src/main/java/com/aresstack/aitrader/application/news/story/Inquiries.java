package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.SecurityNews.Effort;
import com.aresstack.aitrader.domain.Instrument;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * What the desk asks about single securities. However many want to know about one, each group of sources is asked about it
 * once and then left alone for a while.
 *
 * <p>Nothing slow holds up what is quick: what the user looks at has queues of its own beside what the program wants to know
 * for a list, and so have the sources that let everybody wait. A question from a list whose turn has not come yet is
 * brought forward as soon as the user looks at the same security.
 */
final class Inquiries implements AutoCloseable {
    /** Whom a question goes to. */
    enum Part {
        /** The broker, for its own list on the security. */
        BROKER,
        /** The other sources that answer any number of questions. */
        FREE,
        /** Those that allow few questions or let the next one wait. */
        SCARCE,
        /** The broker's public pages. */
        PAGES
    }

    private static final System.Logger LOG = System.getLogger(Inquiries.class.getName());

    private record Key(String security, Part part) {
    }

    /** One question; it may stand in two queues, and the first one that comes to it asks it. */
    final class Errand {
        private final Key key;
        private final Instrument instrument;
        private final Instant at;
        private final CompletableFuture<Void> over = new CompletableFuture<>();
        private volatile boolean urgent;
        private volatile List<String> silent = List.of();
        private boolean queued, begun;

        private Errand(Key key, Instrument instrument) {
            this.key = key;
            this.instrument = instrument;
            this.at = clock.instant();
        }

        Instrument instrument() {
            return instrument;
        }

        /** Whether the user looks at the security right now. */
        boolean urgent() {
            return urgent;
        }

        /** The board has what came of it. */
        void answered() {
            over.complete(null);
        }

        /** Why sources had no answer to it, each with its name. */
        void silent(List<String> reasons) {
            silent = reasons;
        }

        /** Nobody could be asked: that is no answer that holds for a while. */
        void unasked() {
            errands.remove(key, this);
            over.complete(null);
        }

        private boolean serves(Duration enough) {
            return !over.isDone() || Duration.between(at, clock.instant()).compareTo(enough) < 0;
        }

        /** @param now whether the user looks at the security: a question that is on its way already then comes to the board at once */
        private synchronized void queue(boolean now) {
            boolean forward = now && !urgent;
            urgent |= now;
            if (begun || queued && !forward) return;
            queued = true;
            try {
                queues(key.part(), urgent).execute(this::ask);
            } catch (RejectedExecutionException closed) {
                over.complete(null);
            }
        }

        private void ask() {
            synchronized (this) {
                if (begun) return;
                begun = true;
            }
            try {
                asks.get(key.part()).accept(this);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Nachrichten zu einem einzelnen Wert nicht gelesen", failure);
                over.complete(null);
            }
        }
    }

    private final Clock clock;
    private final Map<Part, Consumer<Errand>> asks;
    private final Executor pages;
    private final ExecutorService shown = NewsDesk.queue("news-shown"), listed = NewsDesk.queue("news-listed"),
            shownScarce = NewsDesk.queue("news-shown-scarce"), listedScarce = NewsDesk.queue("news-listed-scarce");
    private final Map<Key, Errand> errands = new ConcurrentHashMap<>();

    /**
     * @param asks  asks a group of sources, on the thread it is called on, and says so to the errand
     * @param pages where the public pages are read one after the other
     */
    Inquiries(Clock clock, Map<Part, Consumer<Errand>> asks, Executor pages) {
        this.clock = clock;
        this.asks = Map.copyOf(asks);
        this.pages = pages;
    }

    /**
     * @param enough how long ago the last question may be
     * @return done once the board has what came of it
     */
    CompletableFuture<Void> about(Instrument instrument, Effort effort, Duration enough) {
        List<CompletableFuture<Void>> all = new ArrayList<>();
        for (Part part : parts(effort)) {
            Errand errand = errands.compute(new Key(instrument.id(), part), (key, last) -> last != null && last.serves(enough) ? last : new Errand(key, instrument));
            errand.queue(effort == Effort.FULL);
            all.add(errand.over);
        }
        return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new));
    }

    /** When a security was last asked about; empty when it never was. */
    Optional<Instant> at(String security) {
        return Optional.ofNullable(errands.get(new Key(security, Part.FREE))).map(errand -> errand.at);
    }

    /** Why sources had nothing new about a security the last time they were asked with this effort. */
    List<String> silent(String security, Effort effort) {
        return parts(effort).stream().map(part -> errands.get(new Key(security, part))).filter(Objects::nonNull).flatMap(errand -> errand.silent.stream()).distinct().toList();
    }

    private static Set<Part> parts(Effort effort) {
        return switch (effort) {
            case NONE -> Set.of();
            case FREE -> EnumSet.of(Part.FREE);
            case SCARCE -> EnumSet.of(Part.FREE, Part.SCARCE);
            case FULL -> EnumSet.allOf(Part.class);
        };
    }

    private Executor queues(Part part, boolean urgent) {
        return switch (part) {
            case BROKER, FREE -> urgent ? shown : listed;
            case SCARCE -> urgent ? shownScarce : listedScarce;
            case PAGES -> pages;
        };
    }

    /** Lets a question on its way go through; who still waits for one is told that nothing comes any more. */
    @Override public void close() {
        List.of(shown, listed, shownScarce, listedScarce).forEach(ExecutorService::shutdown);
        errands.values().forEach(Errand::answered);
    }
}
