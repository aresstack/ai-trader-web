package com.aresstack.aitrader.application.news.story;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Tells what is new to the user: what came in after the end of the last time the news were in front of them. While
 * they stay in front of the user the mark stands still, so a story does not lose it before it was read; what was opened
 * loses it at once.
 */
public final class NewsLook {
    /** After a pause of this length the next look is a new one. */
    static final Duration PAUSE = Duration.ofMinutes(30);
    /** A report may reach the program some hours after it was published; older ones are no news even when they come in now. */
    private static final Duration LATE = Duration.ofHours(6);

    /**
     * What is remembered between two starts of the program.
     *
     * @param before when the look before this one ended; null when there was none
     * @param last   when the news were last in front of the user; null when never
     * @param opened ids of the reports opened since {@code before}
     */
    public record State(Instant before, Instant last, Set<String> opened) {
        public State {
            opened = opened == null ? Set.of() : Set.copyOf(opened);
        }

        public static State none() {
            return new State(null, null, Set.of());
        }
    }

    public interface Store {
        Optional<State> load();

        void save(State state);

        /** Remembers for this run only, starting from a given state. */
        static Store inMemory(State state) {
            return new Store() {
                private State kept = state;

                @Override public Optional<State> load() {
                    return Optional.ofNullable(kept);
                }

                @Override public void save(State now) {
                    kept = now;
                }
            };
        }
    }

    private final Store store;
    private State state;
    private Instant saved;

    public NewsLook(Store store) {
        this.store = store;
        this.state = store.load().orElseGet(State::none);
    }

    /**
     * The news are in front of the user right now.
     *
     * @return true when a new look begins and other stories count as new from now on
     */
    public synchronized boolean look(Instant now) {
        boolean begins = state.last() != null && Duration.between(state.last(), now).compareTo(PAUSE) > 0;
        state = begins ? new State(state.last(), now, Set.of()) : new State(state.before(), now, state.opened());
        if (begins || saved == null || Duration.between(saved, now).compareTo(Duration.ofMinutes(1)) >= 0) {
            saved = now;
            store.save(state);
        }
        return begins;
    }

    /** The user opened a story; it is not new any more. */
    public synchronized void opened(Collection<String> reportIds) {
        if (state.opened().containsAll(reportIds)) return;
        Set<String> opened = new LinkedHashSet<>(state.opened());
        opened.addAll(reportIds);
        state = new State(state.before(), state.last(), opened);
        store.save(state);
    }

    /** What came in after this moment is new; empty on the very first look, when everything would be. */
    public synchronized Optional<Instant> since() {
        return Optional.ofNullable(state.before());
    }

    /** Whether a story came in after the last look, also when it was opened since. */
    public synchronized boolean arrived(NewsStory story) {
        Instant before = state.before();
        return before != null && story.seen().isAfter(before) && !story.time().isBefore(before.minus(LATE));
    }

    /** Whether a story came in after the last look and was not opened yet. */
    public synchronized boolean isNew(NewsStory story) {
        return arrived(story) && story.reports().stream().noneMatch(report -> state.opened().contains(report.id()));
    }
}
