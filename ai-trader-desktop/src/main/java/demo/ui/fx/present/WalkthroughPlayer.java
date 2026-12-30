package demo.ui.fx.present;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Plays a {@link Walkthrough} in the windows: opens what a step needs, says its sentence, does its moves meanwhile and
 * goes on when the sentence is over or the user has done what was asked. One tour runs at a time; starting another ends
 * the one before.
 *
 * <p>Everything happens on a thread of its own. The methods that steer it return at once and may be called from any
 * thread, also from the JavaFX thread and from a listener.</p>
 */
public final class WalkthroughPlayer {
    public enum State {
        /** A step is being said and shown. */
        SHOWING,
        /** Everything is said, and it is the user's turn: to do something, or to go on. */
        WAITING,
        /** The user did what the step asked for; the next one follows in a moment. */
        MET,
        PAUSED,
        /** The tour is over, however it ended. */
        DONE
    }

    /**
     * Where the tour is.
     *
     * @param step   the running step, counted from 1
     * @param steps  how many there are
     * @param waited for how long it has been the user's turn; told every second, so a hint can come when it takes long
     */
    public record Now(int step, int steps, Step what, State state, Duration waited) {
    }

    public enum Ending {
        /** All steps were shown. */
        COMPLETE,
        /** The user or the program ended it. */
        STOPPED,
        /** A step could not be shown, see {@link #stopAtProblem}. */
        PROBLEM,
        /** The user did not do what was asked, see {@link #patience}. */
        NOBODY
    }

    /**
     * How a tour ended.
     *
     * @param step     the step that ran last, counted from 1
     * @param problems what could not be done
     * @param skipped  the steps the user went on from without doing what was asked
     */
    public record Report(Ending ending, int step, List<Walkthrough.Problem> problems, List<Integer> skipped) {
    }

    private enum Wish { NEXT, BACK, END }

    private enum Left { NEXT, BACK, STOPPED, PROBLEM, NOBODY }

    /** Between two moves, so the eye can follow; after a sentence, as one breathes; after the user has done something. */
    private static final long BEAT = 450, BREATH = 500, PRAISE = 700;
    private static final long LOOK = 250, DRAWN = 80;
    private static final AtomicReference<WalkthroughPlayer> RUNNING = new AtomicReference<>();

    private final Walkthrough tour;
    private final Narrator narrator;
    private final List<Consumer<Now>> listeners = new CopyOnWriteArrayList<>();
    private final CountDownLatch over = new CountDownLatch(1);
    private final List<Walkthrough.Problem> problems = new CopyOnWriteArrayList<>();
    private final List<Integer> skipped = new CopyOnWriteArrayList<>();
    /** The steps that were said before: shown again, their sentence is only repeated. */
    private final Set<Integer> spoken = new HashSet<>();
    /** What is done once only, also when the user goes back. */
    private final Set<Move> done = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Object lock = new Object();
    /** Whether a step was shown already; only then is there a frame the next words must not stand beside. */
    private boolean begun;
    private Thread worker;
    private Wish wish;
    private boolean paused;
    private volatile boolean stopAtProblem;
    private volatile Duration patience;
    private volatile Now now;
    private volatile Report report;

    public WalkthroughPlayer(Walkthrough tour, Narrator narrator) {
        this.tour = tour;
        this.narrator = narrator == null ? Narrator.silent() : narrator;
        this.now = new Now(1, tour.steps().size(), tour.steps().get(0), State.SHOWING, Duration.ZERO);
    }

    /** The tour that is running; empty while there is none. */
    public static Optional<WalkthroughPlayer> running() {
        return Optional.ofNullable(RUNNING.get());
    }

    public Walkthrough tour() {
        return tour;
    }

    /** Whether the tour ends where something cannot be shown. Otherwise it goes on without that one thing. */
    public WalkthroughPlayer stopAtProblem(boolean on) {
        stopAtProblem = on;
        return this;
    }

    /** So long the user has for what a step asks for; without it the tour waits as long as it takes. */
    public WalkthroughPlayer patience(Duration time) {
        patience = time;
        return this;
    }

    /** Told every change, on the tour's thread; the listener switches to the JavaFX thread itself. */
    public WalkthroughPlayer onChange(Consumer<Now> listener) {
        listeners.add(listener);
        return this;
    }

    public Now now() {
        return now;
    }

    /** What could not be done so far. */
    public List<Walkthrough.Problem> problems() {
        return List.copyOf(problems);
    }

    // ── Steering ───────────────────────────────────────────────

    public void start() {
        start(1);
    }

    /** @param step the step to begin with, counted from 1 */
    public void start(int step) {
        synchronized (lock) {
            if (worker != null) throw new IllegalStateException("Dieser Ablauf ist schon gestartet.");
            WalkthroughPlayer before = RUNNING.getAndSet(this);
            worker = new Thread(() -> play(Math.max(0, Math.min(step, tour.steps().size()) - 1), before), "walkthrough");
            worker.setDaemon(true);
            worker.start();
        }
    }

    /** Goes on with the next step, whatever this one is waiting for. */
    public void next() {
        wish(Wish.NEXT);
    }

    /** Shows the step before once more; the first one from its beginning. */
    public void back() {
        wish(Wish.BACK);
    }

    public void pause() {
        synchronized (lock) {
            paused = true;
            lock.notifyAll();
        }
    }

    public void resume() {
        synchronized (lock) {
            paused = false;
            lock.notifyAll();
        }
    }

    public void end() {
        synchronized (lock) {
            wish = Wish.END;
            paused = false;
            lock.notifyAll();
            // Whatever it is waiting for in the windows ends here as well.
            if (worker != null) worker.interrupt();
        }
    }

    private void wish(Wish what) {
        synchronized (lock) {
            if (wish == Wish.END) return;
            wish = what;
            paused = false;
            lock.notifyAll();
        }
    }

    /**
     * Waits until the tour is over. Not on the JavaFX thread.
     *
     * @param cancelled asked several times a second; ends the tour once it is true
     */
    public Report await(BooleanSupplier cancelled) {
        try {
            while (!over.await(100, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) end();
            }
        } catch (InterruptedException stopped) {
            end();
            Thread.currentThread().interrupt();
        }
        Report ended = report;
        return ended != null ? ended : new Report(Ending.STOPPED, now.step(), List.copyOf(problems), List.copyOf(skipped));
    }

    // ── Playing, on the tour's thread ──────────────────────────

    private void play(int first, WalkthroughPlayer before) {
        int at = first;
        Ending ending = Ending.COMPLETE;
        try {
            if (before != null) {
                before.end();
                before.over.await(5, TimeUnit.SECONDS);
            }
            TourWindows windows = new TourWindows(Stagehand.get());
            // What was framed before has nothing to do with the first sentence.
            Stagehand.get().unpoint();
            hold(true);
            while (at < tour.steps().size()) {
                Left left = show(windows, at);
                if (left == Left.NEXT) at++;
                else if (left == Left.BACK) at = Math.max(0, at - 1);
                else {
                    ending = left == Left.PROBLEM ? Ending.PROBLEM : left == Left.NOBODY ? Ending.NOBODY : Ending.STOPPED;
                    break;
                }
            }
        } catch (InterruptedException | CancellationException ended) {
            ending = Ending.STOPPED;
        } catch (RuntimeException broken) {
            problem(at, broken);
            ending = Ending.PROBLEM;
        } finally {
            // The windows are left without an interruption hanging over what is still to be put away.
            Thread.interrupted();
            int last = Math.min(at, tour.steps().size() - 1);
            if (RUNNING.compareAndSet(this, null)) {
                try {
                    hold(false);
                    Stagehand.get().unpoint();
                } catch (RuntimeException closing) {
                    // the program is ending
                }
            }
            report = new Report(ending, last + 1, List.copyOf(problems), List.copyOf(skipped));
            tell(last, State.DONE, 0);
            over.countDown();
        }
    }

    private static void veil(boolean on) {
        Stagehand.onFx(() -> {
            Spotlight.get().veil(on);
            return null;
        });
    }

    private static void hold(boolean on) {
        Stagehand.onFx(() -> {
            Spotlight.get().hold(on);
            return null;
        });
    }

    private Left show(TourWindows windows, int at) throws InterruptedException {
        Step step = tour.steps().get(at);
        List<Move> moves = new ArrayList<>(step.moves());
        // A window takes a moment to open: meanwhile the words can be read, and what the step before framed is over.
        boolean told = !begun || windows.opens(moves);
        if (told) {
            if (begun) Stagehand.get().unpoint();
            tell(at, State.SHOWING, 0);
            // The words are drawn before the new window keeps the program busy.
            if (begun) Stagehand.pause(DRAWN);
        }
        begun = true;
        // The windows come first: what follows is looked for in them. A tour that ends where something is missing has to
        // know what is there before it says a word.
        boolean worked = stopAtProblem || moves.stream().anyMatch(move -> !(move instanceof Move.Open || move instanceof Move.Point));
        while (!moves.isEmpty() && moves.get(0) instanceof Move.Open open) {
            moves.remove(0);
            if (!attempt(at, open, () -> windows.open(open, worked)) && stopAtProblem) return Left.PROBLEM;
        }
        // Better no sentence than one about something that is not there. Later moves may need the ones before them.
        if (stopAtProblem && !moves.isEmpty()) {
            Optional<String> missing = windows.missing(moves.get(0));
            // Nor one that asks for a choice there is not.
            if (missing.isEmpty() && moves.get(0) instanceof Move.Point && step.until() instanceof Until.Stands stands) missing = windows.unreachable(stands);
            if (missing.isPresent()) {
                problems.add(new Walkthrough.Problem(at + 1, step.id(), missing.get()));
                return Left.PROBLEM;
            }
        }
        try (Awaited awaited = new Awaited(windows, step.until())) {
            // The frame comes with the words. Beside the thing of the step before they would be about something else.
            veil(!told);
            try {
                boolean framed = !moves.isEmpty() && windows.frame(moves.get(0));
                if (framed && moves.get(0) instanceof Move.Point) moves.remove(0);
                if (!told) {
                    if (!framed && moves.stream().anyMatch(move -> TourWindows.frames(move) != null)) Stagehand.get().unpoint();
                    tell(at, State.SHOWING, 0);
                }
            } finally {
                veil(false);
            }
            Telling telling = new Telling(at, step);
            boolean hurry = false;
            for (Move move : moves) {
                // Whoever goes on early still gets what the later steps build on, only faster.
                if (hurry && move instanceof Move.Point) continue;
                if (!hurry) {
                    Wish wanted = telling.rest(BEAT);
                    if (wanted == Wish.NEXT) hurry = true;
                    else if (wanted != null) return left(wanted);
                }
                if (!make(windows, at, move, !hurry) && stopAtProblem) {
                    telling.stop();
                    return Left.PROBLEM;
                }
            }
            if (hurry) {
                telling.stop();
                return Left.NEXT;
            }
            return telling.wait(windows, awaited);
        }
    }

    /** @return false when it could not be done */
    private boolean make(TourWindows windows, int at, Move move, boolean seen) {
        boolean once = move instanceof Move.Tool || move instanceof Move.Run;
        if (once && done.contains(move)) return true;
        if (!attempt(at, move, () -> windows.make(move, seen))) return false;
        if (once) done.add(move);
        return true;
    }

    private boolean attempt(int at, Move move, Runnable what) {
        try {
            what.run();
            return true;
        } catch (CancellationException ended) {
            throw ended;
        } catch (RuntimeException failed) {
            // The sentence goes on without the thing it is about; a frame around another one would mislead.
            if (move instanceof Move.Point) Stagehand.get().unpoint();
            problem(at, failed);
            return false;
        }
    }

    private void problem(int at, RuntimeException failed) {
        String text = failed.getMessage() == null || failed.getMessage().isBlank() ? failed.getClass().getSimpleName() : failed.getMessage();
        problems.add(new Walkthrough.Problem(at + 1, tour.steps().get(at).id(), text));
    }

    private static Left left(Wish wish) {
        return switch (wish) {
            case NEXT -> Left.NEXT;
            case BACK -> Left.BACK;
            case END -> Left.STOPPED;
        };
    }

    private void tell(int at, State state, long waited) {
        Now changed = new Now(at + 1, tour.steps().size(), tour.steps().get(at), state, Duration.ofMillis(waited));
        now = changed;
        for (Consumer<Now> listener : listeners) {
            try {
                listener.accept(changed);
            } catch (RuntimeException listenersOwn) {
                System.getLogger(WalkthroughPlayer.class.getName()).log(System.Logger.Level.WARNING, "Ein Zuhörer des Ablaufs ist gescheitert.", listenersOwn);
            }
        }
    }

    /** What the user wants, once; null while nothing. */
    private Wish wanted() {
        synchronized (lock) {
            Wish wanted = wish;
            // The end stays wanted, whoever asks.
            if (wanted != Wish.END) wish = null;
            return wanted;
        }
    }

    private boolean paused() {
        synchronized (lock) {
            return paused;
        }
    }

    private void sleep(long millis) throws InterruptedException {
        synchronized (lock) {
            if (wish == null && !paused) lock.wait(millis);
        }
    }

    /** One step being told: its sentence, the pauses in it, and whose turn it is. */
    private final class Telling {
        private final int at;
        private final Step step;
        private Narrator.Saying saying;

        Telling(int at, Step step) {
            this.at = at;
            this.step = step;
            this.saying = spoken.add(at) ? narrator.say(step.say()) : narrator.again(step.say());
        }

        void stop() {
            saying.stop();
        }

        /** Lets time pass; a pause of the user's lasts as long as they want. */
        Wish rest(long millis) throws InterruptedException {
            long until = System.nanoTime() + millis * 1_000_000;
            while (true) {
                Wish wanted = wanted();
                if (wanted != null) {
                    saying.stop();
                    return wanted;
                }
                if (paused()) standStill(null, State.SHOWING, 0);
                long left = (until - System.nanoTime()) / 1_000_000;
                if (left <= 0) return null;
                sleep(left);
            }
        }

        /** The voice is silent until the user goes on; then it says the sentence it was cut off in once more. */
        private void standStill(TourWindows windows, State then, long waited) throws InterruptedException {
            boolean heard = saying.over();
            saying.stop();
            tell(at, State.PAUSED, waited);
            synchronized (lock) {
                while (paused && wish == null) lock.wait();
                if (wish != null) return;
            }
            // The frame may have gone with a menu the user closed meanwhile.
            if (windows != null) {
                for (Move move : step.moves()) {
                    if (move instanceof Move.Point) make(windows, at, move, true);
                }
            }
            if (!heard) saying = narrator.again(step.say());
            tell(at, then, waited);
        }

        Left wait(TourWindows windows, Awaited awaited) throws InterruptedException {
            State state = State.SHOWING;
            long since = 0, told = 0;
            while (true) {
                Wish wanted = wanted();
                if (wanted != null) {
                    saying.stop();
                    if (wanted == Wish.NEXT && step.until().task() && !awaited.met()) skipped.add(at + 1);
                    return left(wanted);
                }
                if (paused()) {
                    long before = state == State.WAITING ? (System.nanoTime() - since) / 1_000_000 : 0;
                    standStill(windows, state, before);
                    // Time that stood still was not spent waiting.
                    since = System.nanoTime() - before * 1_000_000;
                    continue;
                }
                if (step.until().task() && awaited.met()) {
                    // Done, also when the sentence asking for it is not at its end yet.
                    saying.stop();
                    tell(at, State.MET, 0);
                    Wish meanwhile = rest(PRAISE);
                    return meanwhile == null ? Left.NEXT : left(meanwhile);
                }
                if (awaited.gone()) {
                    // The button they were asked to press, e.g. "Speichern", closes its window itself.
                    if (step.until().task() && awaited.met()) continue;
                    // They are done with it, one way or another: nothing is left to wait for.
                    saying.stop();
                    skipped.add(at + 1);
                    return Left.NEXT;
                }
                boolean said = saying.over();
                if (said && step.until() instanceof Until.Said) {
                    Wish meanwhile = step.say().isEmpty() ? null : rest(BREATH);
                    return meanwhile == null ? Left.NEXT : left(meanwhile);
                }
                if (said && state != State.WAITING) {
                    state = State.WAITING;
                    since = System.nanoTime();
                    told = 0;
                    tell(at, state, 0);
                }
                if (state == State.WAITING) {
                    long waited = (System.nanoTime() - since) / 1_000_000;
                    if (waited / 1000 > told) {
                        told = waited / 1000;
                        tell(at, state, waited);
                    }
                    Duration most = patience;
                    if (most != null && waited > most.toMillis()) return Left.NOBODY;
                }
                sleep(state == State.WAITING || step.until().task() ? LOOK : 60);
            }
        }
    }

    /** Whether the user has done what a step waits for; remembers how it was before. */
    private static final class Awaited implements AutoCloseable {
        private final TourWindows windows;
        private final Until until;
        private String before;
        private volatile boolean pressed;
        private AutoCloseable listening;

        Awaited(TourWindows windows, Until until) {
            this.windows = windows;
            this.until = until;
            if (until instanceof Until.Stands stands) before = windows.value(stands.window(), stands.setting()).orElse(null);
            if (until instanceof Until.Selected selected) before = windows.selected(selected.window()).orElse(null);
            // Somebody quick presses it before it is even framed.
            if (until instanceof Until.Pressed button) pressed(button);
        }

        /** Whether the user closed the window this was to be done in; only of one that opens for the steps, e.g. the settings. */
        boolean gone() {
            return switch (until) {
                case Until.Stands stands -> windows.left(stands.window());
                case Until.Pressed button -> windows.left(button.window());
                default -> false;
            };
        }

        boolean met() {
            return switch (until) {
                case Until.Opened opened -> windows.onScreen(opened.window());
                case Until.Stands stands -> stands.value() != null ? windows.stands(stands)
                        : windows.value(stands.window(), stands.setting()).filter(value -> !value.equals(before)).isPresent();
                case Until.Selected selected -> windows.selected(selected.window()).map(row -> selected.words().isEmpty() ? !row.equals(before)
                        : row.toLowerCase(java.util.Locale.ROOT).contains(selected.words().toLowerCase(java.util.Locale.ROOT))).orElse(false);
                case Until.Pressed button -> pressed(button);
                case Until.When when -> when.met().getAsBoolean();
                case Until.Said said -> false;
                case Until.Click click -> false;
                case Until.Told told -> false;
            };
        }

        /** The button may appear only with the step's moves, so it is looked for until it is there. */
        private boolean pressed(Until.Pressed button) {
            if (listening == null) {
                try {
                    listening = windows.onPressed(button.window(), button.button(), () -> pressed = true);
                } catch (IllegalArgumentException notThereYet) {
                    return false;
                }
            }
            return pressed;
        }

        @Override public void close() {
            try {
                if (listening != null) listening.close();
            } catch (Exception gone) {
                // the window is closed, and its button with it
            }
        }
    }
}
