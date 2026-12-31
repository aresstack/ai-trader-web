package com.aresstack.aitrader.application.sources;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.SourceStatus.Part;
import com.aresstack.aitrader.application.sources.SourceStatus.State;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Which providers of outside data deliver right now, and why the others do not. Every request the program
 * makes anyway tells this register how it went, so the answer comes from real use and costs no request of its
 * own. A check asks a provider one small question, for those that were not needed yet.
 *
 * <p>Each change of a provider's state is written to the log once, with the reason in the words the window
 * shows. Reasons name providers and circumstances, never an address, a key or an account.
 */
public final class DataSources {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.sources");
    private static final Duration REMEMBER_AGAIN = Duration.ofMinutes(5);

    /** When each provider last delivered, kept beyond the end of the program. */
    public interface History {
        Map<String, Instant> load();

        void save(Map<String, Instant> delivered);

        static History none() {
            return new History() {
                @Override public Map<String, Instant> load() {
                    return Map.of();
                }

                @Override public void save(Map<String, Instant> delivered) {
                }
            };
        }
    }

    private static final class Entry {
        private final DataSource source;
        private final Supplier<SourceNeed> need;
        private final Runnable check;
        private final Map<String, Part> parts = new LinkedHashMap<>();
        private SourceNeed waiting = SourceNeed.NOTHING;
        private String told = "";
        private boolean checking;
        /** Above zero while several reports about this provider belong together. */
        private int gathering;

        private Entry(DataSource source, Supplier<SourceNeed> need, Runnable check) {
            this.source = source;
            this.need = need == null ? () -> SourceNeed.NOTHING : need;
            this.check = check;
        }
    }

    private record Early(String id, String part, Runnable report) {
    }

    private final Clock clock;
    private volatile History history = History.none();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** What was told of providers that are not known yet, the last word on each part. */
    private final List<Early> early = new ArrayList<>();
    /** What a check of a provider asks besides its own question. */
    private final Map<String, List<Runnable>> more = new LinkedHashMap<>();
    private final Map<String, Instant> delivered = new LinkedHashMap<>();
    private final List<Consumer<SourceStatus>> listeners = new CopyOnWriteArrayList<>();
    private Instant saved = Instant.EPOCH;
    private volatile boolean silent;

    public DataSources(Clock clock) {
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /** Where the last deliveries are kept from now on; what earlier runs left there is taken over. */
    public synchronized void remember(History kept) {
        history = kept == null ? History.none() : kept;
        try {
            history.load().forEach((id, at) -> delivered.merge(id, at, (known, earlier) -> known.isAfter(earlier) ? known : earlier));
        } catch (RuntimeException unreadable) {
            // Then nothing is known of earlier runs; the next delivery starts a new list.
        }
    }

    /**
     * Makes a provider known. A second one with the same id replaces the first. What a reader told of it before is
     * taken over: some begin while the program is still being put together.
     *
     * @param need  what is missing before it can be asked, looked up on a worker; may ask KeePass
     * @param check one small request through the ports the program uses anyway, null when there is none
     */
    public void add(DataSource source, Supplier<SourceNeed> need, Runnable check) {
        List<Early> told;
        synchronized (this) {
            entries.put(source.id(), new Entry(source, need, check));
            told = early.stream().filter(report -> report.id().equals(source.id())).toList();
            early.removeAll(told);
        }
        told.forEach(report -> report.report().run());
    }

    /**
     * Something a check of a provider asks besides its small question: a reader with a schedule of its own whose last
     * attempt failed tries again then. The provider may be made known later.
     */
    public synchronized void alsoCheck(String id, Runnable again) {
        more.computeIfAbsent(id, key -> new ArrayList<>()).add(again);
    }

    /** Whether a check has a question for this provider; one that is only asked for something particular has none. */
    public synchronized boolean canCheck(String id) {
        Entry entry = entries.get(id);
        return entry != null && entry.check != null;
    }

    private void early(String id, String part, Runnable report) {
        early.removeIf(before -> before.id().equals(id) && before.part().equals(part));
        early.add(new Early(id, part, report));
    }

    /** All providers with their state, in the order of their groups. Never blocks. */
    public synchronized List<SourceStatus> all() {
        List<SourceStatus> result = new ArrayList<>();
        for (DataSource.Group group : DataSource.Group.values()) {
            for (Entry entry : entries.values()) if (entry.source.group() == group) result.add(status(entry));
        }
        return result;
    }

    public synchronized Optional<SourceStatus> of(String id) {
        return Optional.ofNullable(entries.get(id)).map(this::status);
    }

    /** Called with the new state of a provider after every change, on the thread that caused it. */
    public Subscription observe(Consumer<SourceStatus> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /**
     * Makes one request of a provider and remembers how it went. Answer and failure go to the caller unchanged.
     *
     * @param part  what is asked for, in the user's words, e.g. "Nachrichten"
     * @param items how much an answer holds
     */
    public <T> T watch(String id, String part, Supplier<T> request, ToIntFunction<T> items) {
        Instant asked = clock.instant();
        long start = System.nanoTime();
        Part before = begin(id, part, asked);
        try {
            T answer = request.get();
            answered(id, part, answer == null ? 0 : items.applyAsInt(answer), Duration.ofNanos(System.nanoTime() - start));
            return answer;
        } catch (NotCovered question) {
            restore(id, part, before);
            throw question;
        } catch (ExternalNewsPort.SwitchedOff off) {
            restore(id, part, before);
            throw off;
        } catch (SourceTrouble trouble) {
            if (trouble.asked()) failed(id, part, trouble.getMessage(), trouble.help(), Duration.ofNanos(System.nanoTime() - start));
            else {
                restore(id, part, before);
                waiting(id, new SourceNeed(trouble.help(), trouble.getMessage()));
            }
            throw trouble;
        } catch (RuntimeException | LinkageError failure) {
            failed(id, part, message(failure), SourceNeed.Kind.NOTHING, Duration.ofNanos(System.nanoTime() - start));
            throw failure;
        }
    }

    private Part begin(String id, String part, Instant asked) {
        Part before;
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) return null;
            before = entry.parts.get(part);
            // Only the first question shows as pending; later ones keep the state until their answer is there.
            if (before != null) return before;
            entry.parts.put(part, new Part(part, State.ASKING, "", null, 0, asked, null, null));
            now = status(entry);
        }
        tell(now);
        return null;
    }

    private void restore(String id, String part, Part before) {
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) return;
            if (before == null) entry.parts.remove(part);
            else entry.parts.put(part, before);
            now = status(entry);
        }
        tell(now);
    }

    /** A part of a provider answered; {@code items} zero means that it had nothing to give. */
    public void answered(String id, String part, int items, Duration took) {
        SourceStatus now;
        Map<String, Instant> keep = null;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) {
                early(id, part, () -> answered(id, part, items, took));
                return;
            }
            Instant at = clock.instant();
            Part before = entry.parts.get(part);
            Instant last = before == null || before.delivered() == null ? delivered.get(id) : before.delivered();
            // An empty answer after a full one, also of an earlier run, is a quiet hour, not a source without data.
            State state = items > 0 || last != null ? State.DELIVERS : State.EMPTY;
            int held = items > 0 || before == null ? items : before.items();
            entry.parts.put(part, new Part(part, state, "", null, held, at, items > 0 ? at : last, took));
            // Nothing is missing then; one the user has just switched off may still answer its last request.
            if (entry.waiting.kind() != SourceNeed.Kind.SWITCHED_OFF) entry.waiting = SourceNeed.NOTHING;
            if (items > 0) {
                boolean first = !delivered.containsKey(id);
                delivered.put(id, at);
                if (first || saved.plus(REMEMBER_AGAIN).isBefore(at)) {
                    saved = at;
                    keep = Map.copyOf(delivered);
                }
            }
            now = status(entry);
        }
        if (keep != null) save(keep);
        tell(now);
    }

    /** A part of a provider gave nothing, with the reason. */
    public void failed(String id, String part, String reason, SourceNeed.Kind help, Duration took) {
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) {
                early(id, part, () -> failed(id, part, reason, help, took));
                return;
            }
            Part before = entry.parts.get(part);
            entry.parts.put(part, new Part(part, State.FAILED, reason, help, before == null ? 0 : before.items(), clock.instant(),
                    before == null ? null : before.delivered(), took));
            now = status(entry);
        }
        tell(now);
    }

    /**
     * Everything known about a provider that reads several addresses on its own schedule, e.g. the user's
     * subscriptions: each address is a part. Replaces what was known before, so a cancelled one is gone.
     */
    public void parts(String id, List<Part> parts) {
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) return;
            entry.parts.clear();
            for (Part part : parts) {
                entry.parts.put(part.name(), part);
                if (part.delivered() != null) delivered.merge(id, part.delivered(), (known, other) -> known.isAfter(other) ? known : other);
            }
            now = status(entry);
        }
        tell(now);
    }

    /** Several reports about one provider that belong together, e.g. one per feed: they are passed on as one change. */
    public void together(String id, Runnable reports) {
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry != null) entry.gathering++;
        }
        SourceStatus now = null;
        try {
            reports.run();
        } finally {
            synchronized (this) {
                Entry entry = entries.get(id);
                if (entry != null && entry.gathering > 0 && --entry.gathering == 0) now = status(entry);
            }
        }
        if (now != null) tell(now);
    }

    /** A provider delivered at some time before this run, as another part of the program remembers. */
    public synchronized void deliveredBefore(String id, Instant at) {
        if (at != null) delivered.merge(id, at, (known, other) -> known.isAfter(other) ? known : other);
    }

    /** What a provider did so far says nothing any more, e.g. after the user changed its selection or its key. */
    public void forget(String id) {
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null || entry.parts.isEmpty()) return;
            entry.parts.clear();
            now = status(entry);
        }
        tell(now);
    }

    /** The provider cannot be asked because something is missing, or {@link SourceNeed#NOTHING} once it is there. */
    public void waiting(String id, SourceNeed need) {
        SourceStatus now;
        synchronized (this) {
            Entry entry = entries.get(id);
            if (entry == null) return;
            SourceNeed next = need == null ? SourceNeed.NOTHING : need;
            if (entry.waiting.equals(next)) return;
            entry.waiting = next;
            now = status(entry);
        }
        tell(now);
    }

    /** Looks up again what each provider waits for, e.g. after the login or a change of the settings. Call from a worker. */
    public void look() {
        List<Entry> known;
        synchronized (this) {
            known = List.copyOf(entries.values());
        }
        for (Entry entry : known) waiting(entry.source.id(), needOf(entry));
    }

    /** Looks up again what one provider waits for. Only for those that know it at once; the others belong on a worker. */
    public void look(String id) {
        Entry entry;
        synchronized (this) {
            entry = entries.get(id);
        }
        if (entry != null) waiting(id, needOf(entry));
    }

    private static SourceNeed needOf(Entry entry) {
        try {
            SourceNeed need = entry.need.get();
            return need == null ? SourceNeed.NOTHING : need;
        } catch (RuntimeException unknown) {
            return SourceNeed.NOTHING;
        }
    }

    /**
     * Asks one provider a small question and returns how it went. Call from a worker; an answer may take a minute.
     * A provider that waits for the user is not asked, and one that is being checked is not asked twice.
     */
    public Optional<SourceStatus> check(String id) {
        Entry entry;
        synchronized (this) {
            entry = entries.get(id);
        }
        if (entry == null) return Optional.empty();
        SourceNeed need = needOf(entry);
        waiting(id, need);
        if (need.missing() || entry.check == null) return of(id);
        synchronized (this) {
            if (entry.checking) return of(id);
            entry.checking = true;
        }
        List<Runnable> questions = new ArrayList<>(List.of(entry.check));
        synchronized (this) {
            questions.addAll(more.getOrDefault(id, List.of()));
        }
        try {
            for (Runnable question : questions) {
                try {
                    question.run();
                } catch (RuntimeException | LinkageError known) {
                    // The request itself has told the register why it failed.
                }
            }
        } finally {
            synchronized (this) {
                entry.checking = false;
            }
        }
        return of(id);
    }

    /**
     * Checks several providers side by side and waits for their answers, at most the given time. Call from a worker.
     * What is still pending then goes on and shows its result when it is there.
     */
    public void check(List<String> ids, Duration most) {
        List<Thread> running = ids.stream().map(id -> Thread.ofVirtual().name("source-check-" + id).start(() -> check(id))).toList();
        long end = System.nanoTime() + most.toNanos();
        try {
            for (Thread thread : running) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) return;
                thread.join(left);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Every provider's id in the order of the list. */
    public synchronized List<String> ids() {
        return all().stream().map(status -> status.source().id()).toList();
    }

    /** Invented states, e.g. of the demo, have no place in the log. */
    public void keepOutOfLog() {
        silent = true;
    }

    /** Forgets every provider and whoever listens, e.g. when the program ends its data sources. */
    public synchronized void clear() {
        silent = false;
        listeners.clear();
        entries.clear();
        early.clear();
        more.clear();
        delivered.clear();
        history = History.none();
    }

    /** The providers that were not asked in this run although nothing is missing: those a check should ask. */
    public synchronized List<String> untried() {
        return entries.values().stream().filter(entry -> entry.check != null && entry.parts.isEmpty() && !entry.waiting.missing())
                .map(entry -> entry.source.id()).toList();
    }

    /** One line for the log: how many deliver, and which do not and why. */
    public String summary() {
        List<SourceStatus> all = all();
        long delivering = all.stream().filter(status -> status.state() == State.DELIVERS || status.state() == State.PARTLY).count();
        List<String> others = all.stream().filter(status -> status.state() != State.DELIVERS)
                .map(status -> status.source().name() + " " + status.text()).toList();
        return delivering + " von " + all.size() + " Datenquellen liefern" + (others.isEmpty() ? "." : ". " + String.join(" | ", others));
    }

    private SourceStatus status(Entry entry) {
        List<Part> parts = List.copyOf(entry.parts.values());
        return new SourceStatus(entry.source, state(entry.waiting, parts), entry.waiting, parts, delivered.get(entry.source.id()));
    }

    private static State state(SourceNeed waiting, List<Part> parts) {
        if (waiting.kind() == SourceNeed.Kind.SWITCHED_OFF) return State.OFF;
        if (waiting.missing()) return State.WAITS;
        if (parts.isEmpty()) return State.UNTRIED;
        long delivering = parts.stream().filter(part -> part.state() == State.DELIVERS).count();
        long failing = parts.stream().filter(part -> part.state() == State.FAILED).count();
        if (delivering > 0) return failing > 0 ? State.PARTLY : State.DELIVERS;
        if (parts.stream().anyMatch(part -> part.state() == State.ASKING)) return State.ASKING;
        return failing > 0 ? State.FAILED : State.EMPTY;
    }

    private void tell(SourceStatus status) {
        synchronized (this) {
            Entry entry = entries.get(status.source().id());
            if (entry != null && entry.gathering > 0) return;
        }
        log(status);
        for (Consumer<SourceStatus> listener : listeners) {
            try {
                listener.accept(status);
            } catch (RuntimeException ignored) {
                // One failing listener must not keep the others from learning about the change.
            }
        }
    }

    /** Says a state once, not with every request that confirms it. */
    private void log(SourceStatus status) {
        if (silent || status.state() == State.ASKING || status.state() == State.UNTRIED) return;
        String text = status.text();
        synchronized (this) {
            Entry entry = entries.get(status.source().id());
            if (entry == null || entry.told.equals(text)) return;
            entry.told = text;
        }
        StringBuilder line = new StringBuilder("Datenquelle ").append(status.source().name()).append(": ").append(text);
        // What a provider gave before says nothing while it waits for the user.
        boolean asked = status.state() != State.WAITS && status.state() != State.OFF;
        List<String> parts = status.parts().stream().filter(part -> asked && part.state() == State.DELIVERS)
                .map(part -> part.text() + (part.took().toMillis() < 50 ? "" : " in " + seconds(part.took()) + " s")).toList();
        if (!parts.isEmpty()) line.append(" (").append(String.join(", ", parts)).append(')');
        LOG.log(status.state() == State.FAILED || status.state() == State.PARTLY ? System.Logger.Level.WARNING : System.Logger.Level.INFO, line.toString());
    }

    private static String seconds(Duration took) {
        return String.format(java.util.Locale.GERMANY, "%.1f", took.toMillis() / 1000.0);
    }

    private void save(Map<String, Instant> keep) {
        try {
            history.save(keep);
        } catch (RuntimeException unwritable) {
            LOG.log(System.Logger.Level.DEBUG, "Letzte Lieferungen der Datenquellen nicht gespeichert.");
        }
    }

    static String message(Throwable failure) {
        String text = failure.getMessage();
        return text == null || text.isBlank() ? "Abruf fehlgeschlagen (" + failure.getClass().getSimpleName() + ")" : text;
    }
}
