package com.aresstack.aitrader.application.python;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The laboratory of the research advisor: runs scripts in the {@link PythonRoom} and keeps what they brought out,
 * the last {@value #KEPT} of them. The window and the advisors' tools use the same one.
 */
public final class Calculations implements AutoCloseable {
    public static final int KEPT = 100;

    /** What is being calculated right now. */
    public record Running(String title, Instant since) {
    }

    private final PythonRoom room;
    private final CalculationStore store;
    private final Clock clock;
    private final Supplier<PythonLook> look;
    private final TreeMap<Integer, Calculation> kept = new TreeMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** One after the other, so that {@link #running} and {@link #stop} always speak of the same script. */
    private final ReentrantLock turn = new ReentrantLock(true);
    private volatile Running running;
    private boolean loaded;

    /** @param clock the program's present, with the user's time zone */
    public Calculations(PythonRoom room, CalculationStore store, Clock clock, Supplier<PythonLook> look) {
        this.room = room;
        this.store = store;
        this.clock = clock;
        this.look = look;
    }

    /**
     * Runs a new script and keeps the result; waits until it ended. An attempt that failed makes room for the next one
     * of the same author, so that the way to a working script does not fill the list.
     */
    public Calculation run(String title, String code, String by) {
        PythonReport report = calculate(title, code);
        Calculation calculation;
        synchronized (this) {
            load();
            Calculation last = kept.isEmpty() ? null : kept.lastEntry().getValue();
            boolean replaces = last != null && !last.report().ok() && last.by().equals(by == null ? "" : by.strip());
            int number = last == null ? 1 : replaces ? last.number() : last.number() + 1;
            calculation = new Calculation(number, title, code, by, clock.instant(), report);
        }
        keep(calculation);
        return calculation;
    }

    /** Runs a kept script again on the data of now; the new result takes the place of the old one. */
    public Optional<Calculation> again(int number) {
        Optional<Calculation> before = find(number);
        if (before.isEmpty()) return before;
        Calculation old = before.get();
        PythonReport report = calculate(old.title(), old.code());
        Calculation now = new Calculation(number, old.title(), old.code(), old.by(), clock.instant(), report);
        keep(now);
        return Optional.of(now);
    }

    /**
     * Answers a ready question. Asked again about the same, the new result takes the place of the one before, so that
     * looking every morning does not fill the list.
     *
     * @param key  finds the security or the list without doubt
     * @param name how it is called
     */
    public Calculation answer(ReadyQuestion question, String key, String name, String by) {
        return answered(question, key, name).flatMap(last -> again(last.number()))
                .orElseGet(() -> run(question.title(name), question.script(key, name), by));
    }

    /** The answer to a ready question that is kept already; it may be from an earlier day. */
    public Optional<Calculation> answered(ReadyQuestion question, String key, String name) {
        String code = question.script(key, name);
        return list().stream().filter(one -> one.code().equals(code)).findFirst();
    }

    private PythonReport calculate(String title, String code) {
        PythonReport report = null;
        turn.lock();
        try {
            running = new Running(title == null || title.isBlank() ? "Auswertung" : title.strip(), Instant.now());
            changed();
            report = room.run(new PythonScript(code, clock.instant().atZone(clock.getZone()).toLocalDateTime(), look.get()));
            return report;
        } finally {
            running = null;
            turn.unlock();
            // With a report the listeners hear of the end once it is kept, so nobody sees a moment with neither.
            if (report == null) changed();
        }
    }

    private void keep(Calculation calculation) {
        List<Integer> dropped = new ArrayList<>();
        synchronized (this) {
            load();
            kept.put(calculation.number(), calculation);
            while (kept.size() > KEPT) dropped.add(kept.pollFirstEntry().getKey());
        }
        quietly(() -> store.save(calculation));
        for (int number : dropped) quietly(() -> store.delete(number));
        changed();
    }

    /** Everything that is kept, the newest first. */
    public synchronized List<Calculation> list() {
        load();
        List<Calculation> list = new ArrayList<>(kept.values());
        list.sort(Comparator.comparing(Calculation::number).reversed());
        return list;
    }

    public synchronized Optional<Calculation> find(int number) {
        load();
        return Optional.ofNullable(kept.get(number));
    }

    public void delete(int number) {
        synchronized (this) {
            load();
            if (kept.remove(number) == null) return;
        }
        quietly(() -> store.delete(number));
        changed();
    }

    /** What is being calculated right now. */
    public Optional<Running> running() {
        return Optional.ofNullable(running);
    }

    /** Ends the script that is running. */
    public void stop() {
        room.stop();
    }

    /** Gets Python ready in the background. */
    public void warmUp() {
        room.warmUp();
    }

    /** Why Python cannot run on this computer; empty when it can. */
    public Optional<String> obstacle() {
        return room.obstacle();
    }

    /** Called on any thread after a result came, went or changed, and when a script starts or ends. */
    public void listen(Runnable listener) {
        listeners.add(listener);
    }

    public void unlisten(Runnable listener) {
        listeners.remove(listener);
    }

    private void changed() {
        for (Runnable listener : listeners) quietly(listener);
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        quietly(() -> store.load().forEach(calculation -> kept.put(calculation.number(), calculation)));
    }

    /** What is on screen counts more than what is on disk: a store that fails costs the next start, not this one. */
    private static void quietly(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            System.getLogger(Calculations.class.getName()).log(System.Logger.Level.WARNING, failure.toString());
        }
    }

    @Override public void close() {
        room.close();
    }
}
