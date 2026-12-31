package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.present.Move;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.present.StepCard;
import demo.ui.fx.present.Walkthrough;
import demo.ui.fx.present.WalkthroughPlayer;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * One lesson being given, or an instruction or a term being shown. It plays the script through the program's windows,
 * helps with a task when it takes long, lets questions be answered, and puts everything back in the end. The methods
 * that steer it return at once and may be called from any thread.
 */
final class LessonRun implements Runnable {
    private static final System.Logger LOG = System.getLogger(LessonRun.class.getName());
    /** So long the user tries on their own before the hint comes, and before the right place is framed. */
    private static final Duration HINT = Duration.ofSeconds(20), FRAME = Duration.ofSeconds(40);
    /** What was shown to the user stands so long before the lesson goes on, in milliseconds. */
    private static final long LOOK = 2_500;

    /** The help the user has had with a task, each more than the one before. */
    enum Help { NONE, HINT, FRAME, SHOWN }

    /** One step while it runs; shown once more it begins anew. */
    static final class Turn {
        final LessonScript.Part part;
        private volatile Help help = Help.NONE;
        private volatile Narrator.Saying reason;
        private volatile SchoolReplay.View replay;

        private Turn(LessonScript.Part part) {
            this.part = part;
        }

        Help help() {
            return help;
        }

        /** What would help next; null when there is nothing more. */
        Help more() {
            if (!(part.from() instanceof LessonStep.Task task)) return null;
            if (help.compareTo(Help.HINT) < 0 && !task.hint().isEmpty()) return Help.HINT;
            if (help.compareTo(Help.FRAME) < 0 && task.place() != null) return Help.FRAME;
            return help.compareTo(Help.SHOWN) < 0 && (!task.shown().isEmpty() || task.goal() instanceof Goal.PracticeOrder) ? Help.SHOWN : null;
        }
    }

    /**
     * Where the lesson is.
     *
     * @param step   the step of the lesson, counted from 1
     * @param steps  how many there are
     * @param ready  it goes on when the user says so
     * @param first  there is nothing to go back to
     * @param ending everything is being put back
     */
    record Status(int step, int steps, boolean paused, boolean ready, boolean first, boolean ending) {
    }

    private final School school;
    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final Stagehand hands;
    private final LessonScript script;
    private final LessonStage stage;
    private final LessonVoice voice;
    private final List<LessonScript.Part> parts;
    private final LessonCard card;
    private final Consumer<Status> told;
    private final ExecutorService helper = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "school-help");
        thread.setDaemon(true);
        return thread;
    });
    private final ChangeListener<String> elsewhere = (observable, before, now) -> perspectiveChanged(now);
    private final ListChangeListener<FxPerspectives.Tab> closed = change -> tabsChanged();
    private final Object lock = new Object();
    /** Held while the advisor does something for the user, so that the next step does not begin in the middle of it. */
    private final Object acting = new Object();
    private boolean ended;
    /** Something else took the windows, e.g. an advisor who shows the answer to a question; the lesson waits. */
    private boolean cutOff;
    private volatile WalkthroughPlayer player;
    private volatile Turn turn;
    private volatile Status status;
    private volatile boolean leaving;
    private boolean paused;
    private boolean finished;
    /** Paused because the user went to another perspective; coming back goes on. */
    private boolean away;

    /** @param told hears every change, on any thread */
    LessonRun(School school, FxPerspectives perspectives, PerspectiveHost host, LessonScript script, LessonVoice voice, Consumer<Status> told) {
        this.school = school;
        this.perspectives = perspectives;
        this.host = host;
        this.script = script;
        this.voice = voice;
        this.told = told;
        hands = Stagehand.get();
        LessonGoals goals = new LessonGoals(school.context(), perspectives, hands);
        stage = new LessonStage(school.store(), perspectives, hands, goals, script.lesson() != null, script.steps());
        parts = script.parts(stage, goals, school.replay().isPresent());
        card = new LessonCard(this);
        status = new Status(1, script.count(), false, false, true, false);
    }

    LessonScript script() {
        return script;
    }

    Status status() {
        return status;
    }

    School school() {
        return school;
    }

    Turn turn() {
        return turn;
    }

    // ── Steering ───────────────────────────────────────────────

    void pause() {
        WalkthroughPlayer running = player;
        if (running != null) running.pause();
    }

    void resume() {
        steer(WalkthroughPlayer::resume);
    }

    void next() {
        steer(WalkthroughPlayer::next);
    }

    void back() {
        steer(WalkthroughPlayer::back);
    }

    /** Goes on in the lesson's own perspective, wherever the user has been meanwhile. */
    private void steer(Consumer<WalkthroughPlayer> how) {
        synchronized (lock) {
            if (cutOff) {
                cutOff = false;
                lock.notifyAll();
                return;
            }
        }
        help(() -> {
            if (leaving) return;
            stage.comeBack();
            WalkthroughPlayer running = player;
            if (running != null) how.accept(running);
        });
    }

    void end() {
        synchronized (lock) {
            ended = true;
            lock.notifyAll();
        }
        voice.hush();
        // Nobody needs the help any more that is just being given.
        helper.shutdownNow();
        WalkthroughPlayer running = player;
        if (running != null) running.end();
    }

    void aloud(boolean on) {
        voice.setOn(on);
    }

    // ── The run ────────────────────────────────────────────────

    @Override public void run() {
        try {
            synchronized (lock) {
                if (ended) return;
            }
            stage.enter();
            Fx.run(() -> {
                perspectives.activeIdProperty().addListener(elsewhere);
                perspectives.tabs().addListener(closed);
            });
            play();
        } catch (RuntimeException broken) {
            LOG.log(System.Logger.Level.WARNING, "Trading-Schule: „" + script.title() + "“ ließ sich nicht zeigen", broken);
        } finally {
            wayOut();
        }
    }

    private void play() {
        Walkthrough tour = LessonScript.tour(script.title(), parts);
        int from = 1;
        while (true) {
            WalkthroughPlayer now = new WalkthroughPlayer(tour, voice).onChange(this::changed);
            StepCard.showBeside(now, card::show, card::speaker);
            synchronized (lock) {
                if (ended) return;
                player = now;
            }
            now.start(from);
            WalkthroughPlayer.Report report = now.await(() -> false);
            for (Walkthrough.Problem problem : report.problems()) {
                LOG.log(System.Logger.Level.INFO, "Trading-Schule: " + script.title() + ", Schritt " + problem.id() + ": " + problem.text());
            }
            if (report.ending() != WalkthroughPlayer.Ending.STOPPED) return;
            from = report.step();
            synchronized (lock) {
                if (ended) return;
                cutOff = true;
                Status at = status;
                tell(new Status(at.step(), at.steps(), true, false, at.first(), false));
                while (cutOff && !ended) {
                    try {
                        lock.wait();
                    } catch (InterruptedException stopped) {
                        return;
                    }
                }
                if (ended) return;
            }
            stage.comeBack();
        }
    }

    private void wayOut() {
        leaving = true;
        Status at = status;
        tell(new Status(at.step(), at.steps(), false, false, at.first(), true));
        voice.hush();
        helper.shutdownNow();
        try {
            Fx.run(() -> {
                perspectives.activeIdProperty().removeListener(elsewhere);
                perspectives.tabs().removeListener(closed);
                closeReplay(turn);
            });
            stage.leave();
        } catch (RuntimeException gone) {
            LOG.log(System.Logger.Level.WARNING, "Trading-Schule: Die Fenster ließen sich nicht ganz zurückstellen", gone);
        }
        if (script.lesson() != null && !finished) school.schooling().broken(script.lesson());
        tell(null);
    }

    // ── What the tour tells, on its thread ─────────────────────

    private void changed(WalkthroughPlayer.Now now) {
        LessonScript.Part part = parts.get(now.step() - 1);
        boolean resumed = paused && turn != null && turn.part == part;
        paused = now.state() == WalkthroughPlayer.State.PAUSED;
        switch (now.state()) {
            case SHOWING -> {
                if (resumed) break;
                begin(part);
            }
            case WAITING -> waiting(turn, now.waited());
            case PAUSED -> voice.hush();
            case MET, DONE -> {
            }
        }
        if (now.state() == WalkthroughPlayer.State.DONE) return;
        boolean asks = part.from() instanceof LessonStep.Question && turn.reason == null || part.from() instanceof LessonStep.Replay;
        boolean ready = now.state() == WalkthroughPlayer.State.WAITING && !asks && part.watch() == null;
        tell(new Status(Math.max(1, part.number()), script.count(), paused, ready, now.step() == 1, false));
    }

    private void begin(LessonScript.Part part) {
        Turn before = turn;
        turn = new Turn(part);
        Turn begun = turn;
        if (part.watch() != null) part.watch().begin();
        synchronized (acting) {
            // Whatever the help was just doing for the step before is over now; it does not begin anything else for it.
        }
        if (!framed(part.step().moves())) hands.unpoint();
        if (part.step().moves().stream().noneMatch(LessonStage::searches)) stage.endSearch();
        stage.look();
        if (part.last() && script.lesson() != null && !finished) {
            finished = true;
            school.schooling().finished(script.lesson());
        }
        if (before != null && before.replay != null) Platform.runLater(() -> closeReplay(before));
        if (part.from() instanceof LessonStep.Replay exercise) Platform.runLater(() -> openReplay(begun, exercise));
    }

    /**
     * The frame belongs to the step that set it. Only when the next one frames something itself, in windows that are there,
     * it stays until then, so that it goes from one place to the other without being gone in between.
     */
    private boolean framed(List<Move> moves) {
        return moves.stream().anyMatch(move -> !(move instanceof Move.Open || move instanceof Move.Close || move instanceof Move.Run))
                && moves.stream().noneMatch(move -> move instanceof Move.Open open && !Stagehand.PROGRAM.equals(open.window()) && hands.window(open.window()).isEmpty());
    }

    private void waiting(Turn at, Duration waited) {
        if (at.part.from() instanceof LessonStep.Task) {
            Help more = at.more();
            if (more == Help.HINT && waited.compareTo(HINT) >= 0) help(at, Help.HINT);
            else if (more == Help.FRAME && waited.compareTo(FRAME) >= 0) help(at, Help.FRAME);
        }
        Narrator.Saying reason = at.reason;
        if (reason != null && reason.over()) player.next();
    }

    private void tell(Status now) {
        if (now != null) status = now;
        told.accept(now);
    }

    // ── Help with a task ───────────────────────────────────────

    /** The user asks for help before it comes by itself. */
    void help() {
        Turn at = turn;
        Help more = at == null ? null : at.more();
        if (more != null) help(() -> help(at, more));
    }

    private void help(Runnable work) {
        try {
            helper.execute(() -> {
                try {
                    work.run();
                } catch (CancellationException ending) {
                    // the lesson is over
                } catch (RuntimeException failed) {
                    LOG.log(System.Logger.Level.WARNING, "Trading-Schule: Die Hilfe ist gescheitert", failed);
                }
            });
        } catch (RejectedExecutionException over) {
            // the lesson is over
        }
    }

    private void help(Turn at, Help help) {
        synchronized (at) {
            if (at.help.compareTo(help) >= 0) return;
            at.help = help;
        }
        card.refresh();
        LessonStep.Task task = (LessonStep.Task) at.part.from();
        switch (help) {
            case HINT -> voice.say(task.hint());
            case FRAME -> {
                synchronized (acting) {
                    if (turn == at && !leaving) make(stage.place(task));
                }
            }
            case SHOWN -> show(at, task);
            case NONE -> {
            }
        }
    }

    /** The advisor does it. When that is not what the program waits for, e.g. because it cannot see it, the lesson goes on. */
    private void show(Turn at, LessonStep.Task task) {
        voice.hush();
        // An order is only filled in. The user sends it, and then the task is done.
        if (task.goal() instanceof Goal.PracticeOrder order && stage.fill(order)) return;
        for (Act act : task.shown()) {
            synchronized (acting) {
                if (turn != at || leaving) return;
                make(stage.move(act));
            }
            // The hits are to be seen before something else comes.
            if (act instanceof Act.Search && !still(at)) return;
        }
        if (still(at)) player.next();
    }

    /** Lets the user look at what was just shown. */
    private boolean still(Turn at) {
        long until = System.currentTimeMillis() + LOOK;
        while (turn == at && !leaving && System.currentTimeMillis() < until) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException over) {
                return false;
            }
        }
        return turn == at && !leaving;
    }

    private void make(Move move) {
        try {
            hands.make(move, true);
        } catch (CancellationException ending) {
            throw ending;
        } catch (IllegalArgumentException | IllegalStateException missing) {
            LOG.log(System.Logger.Level.INFO, "Trading-Schule: " + script.title() + ": " + missing.getMessage());
        }
    }

    // ── A question ─────────────────────────────────────────────

    /**
     * The user has answered.
     *
     * @param choice the answer chosen, as the lesson counts them
     */
    void answered(Turn at, int choice) {
        LessonStep.Question question = (LessonStep.Question) at.part.from();
        boolean right = choice == question.right();
        if (script.lesson() != null) school.schooling().answered(script.lesson(), question, right);
        String reason = question.because(choice);
        String other = question.because(question.right());
        at.reason = voice.say(right || other.equals(reason) ? reason : reason + " " + other);
    }

    /** Where the lesson is, in words for an advisor who is asked about it. */
    String describe() {
        Turn at = turn;
        Status now = status;
        StringBuilder text = new StringBuilder(script.lesson() == null ? "Anleitung der Trading-Schule" : "Lektion " + script.lesson().id() + " der Trading-Schule");
        text.append(", ").append(now.paused() ? "angehalten" : "läuft").append(" bei Schritt ").append(now.step()).append(" von ").append(now.steps()).append(".\n");
        if (at == null) return text.toString();
        int index = parts.indexOf(at.part);
        if (index > 0) text.append("Davor: ").append(parts.get(index - 1).step().say()).append('\n');
        text.append(switch (at.part.from()) {
            case LessonStep.Task task -> "Der Nutzer soll gerade selbst: ";
            case LessonStep.Question question -> "Der Nutzer wird gerade gefragt: ";
            case null, default -> "Gerade erklärt: ";
        }).append(at.part.step().say()).append('\n');
        if (at.part.from() instanceof LessonStep.Question question) {
            text.append("Zur Wahl: ").append(String.join(" / ", question.choices())).append(". ");
            text.append(at.reason == null ? "Er hat noch nicht geantwortet: hilf ihm beim Nachdenken, verrate die Antwort nicht.\n"
                    : "Er hat geantwortet. Richtig ist: " + question.choices().get(question.right()) + ". " + question.because(question.right()) + '\n');
        }
        return text.toString();
    }

    // ── Exercises on old prices ────────────────────────────────

    /** The exercise fills the desk; the lesson goes on when the user is through with it. */
    private void openReplay(Turn at, LessonStep.Replay exercise) {
        if (turn != at || leaving) return;
        SchoolReplay replay = school.replay().orElse(null);
        if (replay == null) return;
        // What the step before framed lies under the exercise now.
        Spotlight.get().clear();
        at.replay = replay.open(exercise.exercise(), exercise.cases(), school.context(), perspectives.active(), () -> {
            if (turn == at) next();
        });
        Node page = at.replay.node();
        host.getChildren().add(page);
        page.toFront();
    }

    private void closeReplay(Turn at) {
        SchoolReplay.View view = at == null ? null : at.replay;
        if (view == null) return;
        at.replay = null;
        host.getChildren().remove(view.node());
        view.close();
    }

    // ── The user goes elsewhere, on the JavaFX thread ──────────

    private void perspectiveChanged(String now) {
        if (leaving || stage.own() == null) return;
        if (!stage.own().equals(now)) {
            stage.away();
            away = !status.paused();
            pause();
            return;
        }
        stage.back();
        if (away) {
            away = false;
            resume();
        }
    }

    /** The user closed the lesson's tab. */
    private void tabsChanged() {
        if (leaving || stage.own() == null) return;
        if (perspectives.tabs().stream().noneMatch(tab -> tab.id().equals(stage.own()))) end();
    }
}
