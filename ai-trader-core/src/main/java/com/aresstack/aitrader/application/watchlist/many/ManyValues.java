package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * The values somebody has pasted, on their way to a watchlist: the broker is asked for each of them, some at a time, and the user
 * decides which of them join. A security that stands on the list already, or further up among the pasted ones, stays out by itself.
 *
 * <p>Lives on the thread of its window; only the questions to the broker are asked elsewhere.
 */
public final class ManyValues implements AutoCloseable {
    /** The broker, asked off the thread of the window. Whatever cannot be asked ends in a {@link RuntimeException}. */
    public interface Broker {
        ValueLookup.Answer find(WrittenValue value);

        /** What a security is called on a list, on the venue the user prefers for it; empty when it is traded nowhere. */
        Optional<WatchlistEntry> entry(Instrument instrument);
    }

    public enum State {
        /** Not answered yet. */
        SEARCHING,
        /** Found, or chosen by the user. */
        FOUND,
        /** The most likely one was taken; the user should have a look. */
        DOUBTFUL,
        /** Nothing fits what was written. */
        UNKNOWN,
        /** The security is known, but traded nowhere. */
        UNTRADED,
        /** The question could not be asked, e.g. without a connection. */
        FAILED
    }

    /** Why a security that was found does not join all the same. */
    public enum Standing { NEW, ON_THE_LIST, FURTHER_UP }

    /**
     * @param searching how many are not answered yet
     * @param found     how many were found, whether they join or not
     * @param doubtful  how many of those the user should have a look at
     * @param failed    how many could not be asked for
     * @param joining   how many go on the list
     */
    public record Count(int all, int searching, int found, int doubtful, int failed, int joining) {
    }

    /** One of them. */
    public final class Value {
        private final WrittenValue written;
        private State state = State.SEARCHING;
        private Standing standing = Standing.NEW;
        private List<Instrument> hits = List.of();
        private Instrument chosen;
        private WatchlistEntry entry;
        private RuntimeException trouble;
        private boolean wanted = true;
        /** Counts what was asked about it, so that the answer to an older question is dropped. */
        private int asked;

        private Value(WrittenValue written) {
            this.written = written;
        }

        public WrittenValue written() {
            return written;
        }

        public State state() {
            return state;
        }

        public Standing standing() {
            return standing;
        }

        /** What may be meant, the most likely first. */
        public List<Instrument> hits() {
            return hits;
        }

        /** The security it stands for; empty until one is found. */
        public Optional<Instrument> chosen() {
            return Optional.ofNullable(chosen);
        }

        /** As it goes on the list; empty until its venue is known. */
        public Optional<WatchlistEntry> entry() {
            return Optional.ofNullable(entry);
        }

        /** What went wrong where the broker could not be asked. */
        public Optional<RuntimeException> trouble() {
            return Optional.ofNullable(trouble);
        }

        /** Whether it can join at all, so that the user has a choice. */
        public boolean possible() {
            return entry != null && standing == Standing.NEW;
        }

        public boolean joins() {
            return possible() && wanted;
        }
    }

    /** More questions at once would only wait for each other at the broker's. */
    private static final int AT_ONCE = 3;

    private final Broker broker;
    private final Executor worker;
    private final Executor window;
    private final Runnable changed;
    private final Deque<Runnable> questions = new ArrayDeque<>();
    private List<Value> values = List.of();
    private int beyond;
    private Watchlist target;
    private int running;
    private boolean closed;

    /**
     * @param worker  asks the broker
     * @param window  the thread this lives on
     * @param changed told there after every change
     */
    public ManyValues(Broker broker, Executor worker, Executor window, Runnable changed) {
        this.broker = Objects.requireNonNull(broker, "broker");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.window = Objects.requireNonNull(window, "window");
        this.changed = Objects.requireNonNull(changed, "changed");
    }

    public List<Value> values() {
        return Collections.unmodifiableList(values);
    }

    /** How many more there were than can be taken at once. */
    public int beyond() {
        return beyond;
    }

    /** The groups the text names, in its order. */
    public List<String> groups() {
        return values.stream().map(value -> value.written().group()).filter(group -> !group.isEmpty()).distinct().toList();
    }

    public Count count() {
        int searching = 0, found = 0, doubtful = 0, failed = 0, joining = 0;
        for (Value value : values) {
            if (value.state == State.SEARCHING) searching++;
            if (value.state == State.FOUND || value.state == State.DOUBTFUL) found++;
            if (value.state == State.DOUBTFUL && value.joins()) doubtful++;
            if (value.state == State.FAILED) failed++;
            if (value.joins()) joining++;
        }
        return new Count(values.size(), searching, found, doubtful, failed, joining);
    }

    /** What goes on the list, in the order of the text. @param group the group for all of them, "" for none; null as it was written */
    public List<WatchlistEntry> joining(String group) {
        return values.stream().filter(Value::joins).map(value -> value.entry.withGroup(group == null ? value.written().group() : group)).toList();
    }

    // ── What the user does ─────────────────────────────────────

    /** Look these up; they take the place of what was there. */
    public void read(ValueText.Content content) {
        questions.clear();
        values = new ArrayList<>(content.values().stream().map(Value::new).toList());
        beyond = content.beyond();
        values.forEach(this::ask);
        settle();
    }

    /** @param list where they are to go; null for a list that is made for them */
    public void onto(Watchlist list) {
        target = list;
        settle();
    }

    /** Take a value along or leave it out. */
    public void want(Value value, boolean wanted) {
        value.wanted = wanted;
        settle();
    }

    /** The user says which security is meant. */
    public void choose(Value value, Instrument instrument) {
        value.chosen = instrument;
        value.entry = null;
        value.wanted = true;
        if (!value.hits.contains(instrument)) value.hits = List.of(instrument);
        List<Instrument> hits = value.hits;
        value.state = State.SEARCHING;
        int question = ++value.asked;
        // He waits for this one, the others go on afterwards.
        questions.addFirst(() -> answer(value, question, () -> new Found(hits, instrument, broker.entry(instrument).orElse(null), true)));
        settle();
    }

    /** Ask once more about everything that could not be asked. */
    public void again() {
        for (Value value : values) if (value.state == State.FAILED) ask(value);
        settle();
    }

    @Override public void close() {
        closed = true;
        questions.clear();
    }

    // ── What the broker says ───────────────────────────────────

    /** @param entry null when it is traded nowhere */
    private record Found(List<Instrument> hits, Instrument chosen, WatchlistEntry entry, boolean sure) {
    }

    private interface Question {
        Found ask();
    }

    private void ask(Value value) {
        value.state = State.SEARCHING;
        value.trouble = null;
        int question = ++value.asked;
        Instrument known = value.chosen;
        List<Instrument> hits = value.hits;
        questions.addLast(() -> answer(value, question, () -> {
            if (known != null) return new Found(hits, known, broker.entry(known).orElse(null), true);
            ValueLookup.Answer answer = broker.find(value.written());
            Instrument best = answer.best().orElse(null);
            return new Found(answer.hits(), best, best == null ? null : broker.entry(best).orElse(null), answer.sure());
        }));
    }

    private void answer(Value value, int question, Question asked) {
        running++;
        worker.execute(() -> {
            Found found = null;
            RuntimeException failure = null;
            try {
                found = asked.ask();
            } catch (RuntimeException unreachable) {
                failure = unreachable;
            }
            Found answer = found;
            RuntimeException trouble = failure;
            window.execute(() -> {
                running--;
                if (closed) return;
                if (question == value.asked) take(value, answer, trouble);
                settle();
            });
        });
    }

    private void take(Value value, Found found, RuntimeException trouble) {
        if (found == null) {
            value.state = State.FAILED;
            value.trouble = trouble;
            return;
        }
        value.hits = found.hits();
        value.chosen = found.chosen();
        value.entry = found.entry();
        value.state = found.chosen() == null ? State.UNKNOWN : found.entry() == null ? State.UNTRADED : found.sure() ? State.FOUND : State.DOUBTFUL;
    }

    /** What follows from the last change: which of them stand somewhere already, and which question comes next. */
    private void settle() {
        if (closed) return;
        List<WatchlistEntry> above = new ArrayList<>();
        for (Value value : values) {
            value.standing = Standing.NEW;
            if (value.entry == null) continue;
            WatchlistEntry entry = value.entry;
            if (target != null && !target.entriesOf(entry.listing().instrumentId(), entry.isin()).isEmpty()) value.standing = Standing.ON_THE_LIST;
            else if (above.stream().anyMatch(other -> same(other, entry))) value.standing = Standing.FURTHER_UP;
            else if (value.wanted) above.add(entry);
        }
        while (running < AT_ONCE && !questions.isEmpty()) questions.poll().run();
        changed.run();
    }

    private static boolean same(WatchlistEntry one, WatchlistEntry other) {
        return one.listing().instrumentId().equals(other.listing().instrumentId()) || !one.isin().isEmpty() && one.isin().equalsIgnoreCase(other.isin());
    }
}
