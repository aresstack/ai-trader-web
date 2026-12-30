package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.replay.ReplayBalance;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplaySession;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The table the user practises at. There is one for the application, so the window and the
 * advisors always talk about the same case. It deals the cases, remembers the results, and keeps
 * a case that is left in the middle until the user comes back to it.
 *
 * <p>All methods belong to one thread, the one of the user interface; listeners are called there.
 * Cases are drawn and results are written on the worker.
 */
public final class ReplayDesk implements AutoCloseable {
    /** Cases of a round. */
    public static final int ROUND = 10;
    /** So many cases of the past are not asked about again. */
    private static final int REMEMBERED = 600;
    /** Results kept; the oldest go first. */
    private static final int KEPT = 3_000;

    /**
     * What lies on the table.
     *
     * @param exercise   null while the user chooses one
     * @param round      number of the round, counted from 1
     * @param played     results of this round, oldest first; the case on the table is among them once it is over
     * @param snapshot   the case as it may be seen; null while the next one is being drawn
     * @param problem    why there is no case, in a sentence for the user; empty when there is none
     * @param experience how often such cases really went well; null until it is known
     * @param before     results of the round before this one, oldest first; empty in the first one
     */
    public record Table(ReplayExercise exercise, int round, List<ReplayRecord> played, ReplaySnapshot snapshot, String problem,
                        RoundMaker.Experience experience, List<ReplayRecord> before) {
        public Table {
            played = List.copyOf(played);
            before = List.copyOf(before);
            problem = problem == null ? "" : problem;
        }

        /** Whether the ten cases of the round are through. */
        public boolean roundOver() {
            return played.size() >= ROUND;
        }

        /** Position of the case on the table in its round, from 1. */
        public int number() {
            return Math.min(ROUND, played.size() + (snapshot != null && snapshot.over() ? 0 : 1));
        }
    }

    private final RoundMaker maker;
    private final ReplayLog log;
    private final Supplier<ReplayCosts> costs;
    private final Clock clock;
    private final Executor worker;
    private final Executor ui;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<ReplayRecord> records = new ArrayList<>();
    private final Map<ReplayExercise, ReplaySession> sessions = new EnumMap<>(ReplayExercise.class);
    private final Map<ReplayExercise, Integer> rounds = new EnumMap<>(ReplayExercise.class);
    private final Map<ReplayExercise, Deque<RoundMaker.Drawn>> prepared = new EnumMap<>(ReplayExercise.class);
    private final Map<ReplayExercise, RoundMaker.Experience> experiences = new EnumMap<>(ReplayExercise.class);
    private final Map<ReplayExercise, String> problems = new EnumMap<>(ReplayExercise.class);
    private final Set<ReplayExercise> drawing = EnumSet.noneOf(ReplayExercise.class);
    /** Cases drawn since the start of the program, whether played or not. */
    private final Set<String> dealt = new HashSet<>();
    private boolean loaded;
    private boolean loading;
    private ReplayExercise current;
    private boolean closed;

    /**
     * @param costs  asked anew for every case, so that a changed stake counts from the next one on
     * @param worker runs one task after the other
     * @param ui     hands over to the thread this desk belongs to
     */
    public ReplayDesk(RoundMaker maker, ReplayLog log, Supplier<ReplayCosts> costs, Clock clock, Executor worker, Executor ui) {
        this.maker = Objects.requireNonNull(maker, "maker");
        this.log = Objects.requireNonNull(log, "log");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.ui = Objects.requireNonNull(ui, "ui");
    }

    /** Called after every change until closed. */
    public Subscription listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    // ---- what there is to see

    public Table table() {
        if (current == null) return new Table(null, 0, List.of(), null, "", null, List.of());
        ReplaySession session = sessions.get(current);
        return new Table(current, round(current), round(current, round(current)), session == null ? null : session.snapshot(),
                problems.getOrDefault(current, ""), experiences.get(current), round(current, round(current) - 1));
    }

    /** The results of the user's newest round of an exercise, oldest first. */
    public List<ReplayRecord> latestRound(ReplayExercise exercise) {
        int latest = round(exercise);
        List<ReplayRecord> begun = round(exercise, latest);
        // What the last ten said stays until there is something new to tell.
        return begun.isEmpty() && latest > 1 ? round(exercise, latest - 1) : begun;
    }

    /** Whether a case of this exercise was left in the middle. */
    public boolean interrupted(ReplayExercise exercise) {
        ReplaySession session = sessions.get(exercise);
        return session != null && !session.over();
    }

    /** All results, oldest first. */
    public List<ReplayRecord> records() {
        return List.copyOf(records);
    }

    public ReplayBalance balance() {
        return ReplayBalance.of(records);
    }

    /** False until the earlier results are read. */
    public boolean loaded() {
        return loaded;
    }

    // ---- what the user does

    /** Reads the earlier results; the first call counts. */
    public void load() {
        if (loaded || loading) return;
        loading = true;
        worker.execute(() -> {
            List<ReplayRecord> found = log.load();
            ui.execute(() -> {
                records.addAll(0, found);
                loaded = true;
                loading = false;
                for (ReplayRecord record : found) rounds.merge(record.exercise(), record.round(), Math::max);
                if (current != null && sessions.get(current) == null) next();
                changed();
            });
        });
    }

    /** Puts this exercise on the table: the case that was left in the middle, otherwise the next one. Null clears it. */
    public void open(ReplayExercise exercise) {
        load();
        current = exercise;
        next();
        changed();
    }

    /** Deals the next case once the one on the table is over. */
    public void next() {
        ReplayExercise exercise = current;
        if (exercise == null || !loaded || interrupted(exercise)) return;
        problems.remove(exercise);
        Deque<RoundMaker.Drawn> ready = prepared.computeIfAbsent(exercise, key -> new ArrayDeque<>());
        RoundMaker.Drawn drawn = ready.poll();
        if (drawn == null) {
            sessions.remove(exercise);
            draw(exercise);
            changed();
            return;
        }
        // Ten cases make a round; the eleventh begins the next.
        if (round(exercise, round(exercise)).size() >= ROUND) rounds.put(exercise, round(exercise) + 1);
        sessions.put(exercise, new ReplaySession(drawn.given(), costs.get(), drawn.market()));
        if (ready.isEmpty()) draw(exercise);
        changed();
    }

    public void buy() {
        act(ReplaySession::buy);
    }

    public void skip() {
        act(ReplaySession::skip);
    }

    public void answer(String choiceId) {
        act(session -> session.answer(choiceId));
    }

    public void sell() {
        act(ReplaySession::sell);
    }

    /** Lets a day pass. Returns false when none is left. */
    public boolean day() {
        boolean[] passed = new boolean[1];
        act(session -> passed[0] = session.next());
        return passed[0];
    }

    /** Moves the stop to this price, converted as in the chart. */
    public void stop(double price) {
        act(session -> session.moveStop(price));
    }

    public void target(double price) {
        act(session -> session.moveTarget(price));
    }

    private void act(Consumer<ReplaySession> action) {
        ReplaySession session = current == null ? null : sessions.get(current);
        if (session == null || session.over()) return;
        action.accept(session);
        if (session.over()) keep(session.snapshot());
        changed();
    }

    private void keep(ReplaySnapshot played) {
        records.add(ReplayRecord.of(round(played.exercise()), clock.instant(), played));
        if (records.size() > KEPT) records.subList(0, records.size() - KEPT).clear();
        List<ReplayRecord> all = List.copyOf(records);
        worker.execute(() -> log.save(all));
    }

    /** Forgets every result; the cases on the table stay. */
    public void forget() {
        records.clear();
        rounds.clear();
        worker.execute(() -> log.save(List.of()));
        changed();
    }

    private int round(ReplayExercise exercise) {
        return Math.max(1, rounds.getOrDefault(exercise, 1));
    }

    private List<ReplayRecord> round(ReplayExercise exercise, int round) {
        return records.stream().filter(record -> record.exercise() == exercise && record.round() == round).toList();
    }

    // ---- drawing cases

    private void draw(ReplayExercise exercise) {
        if (!drawing.add(exercise)) return;
        int played = round(exercise, round(exercise)).size();
        // What the round still needs, the case on the table aside; a complete round makes room for the next.
        int missing = ROUND - played % ROUND - (interrupted(exercise) ? 1 : 0);
        int count = missing <= 0 ? ROUND : missing;
        Set<String> known = new HashSet<>(dealt);
        for (ReplayRecord record : records.subList(Math.max(0, records.size() - REMEMBERED), records.size())) known.add(record.key());
        worker.execute(() -> {
            RoundMaker.Round round = null;
            RuntimeException failure = null;
            try {
                round = maker.draw(exercise, count, known);
            } catch (RuntimeException failed) {
                failure = failed;
                System.getLogger(ReplayDesk.class.getName()).log(System.Logger.Level.WARNING, "Übungsfälle nicht gefunden", failed);
            }
            RoundMaker.Round found = round;
            boolean failed = failure != null;
            ui.execute(() -> drawn(exercise, found, failed));
        });
    }

    private void drawn(ReplayExercise exercise, RoundMaker.Round round, boolean failed) {
        drawing.remove(exercise);
        if (closed) return;
        if (failed || round.cases().isEmpty()) {
            if (sessions.get(exercise) == null) {
                problems.put(exercise, "Für diese Übung fand sich gerade kein passender Kursverlauf. Versuch es noch einmal oder nimm eine andere.");
                changed();
            }
            return;
        }
        prepared.computeIfAbsent(exercise, key -> new ArrayDeque<>()).addAll(round.cases());
        for (RoundMaker.Drawn each : round.cases()) dealt.add(each.given().key());
        experiences.put(exercise, round.experience());
        if (exercise == current && sessions.get(exercise) == null) next();
        else changed();
    }

    private void changed() {
        if (closed) return;
        for (Runnable listener : listeners) listener.run();
    }

    @Override public void close() {
        closed = true;
        listeners.clear();
    }
}
