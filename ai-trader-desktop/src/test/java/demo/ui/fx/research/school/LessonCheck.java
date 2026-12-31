package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.present.Move;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.scene.control.ListView;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Goes through a lesson or an instruction in the running program, without a voice and as fast as the windows allow: does
 * everything the advisor would do, and does every task the way "show me" does. Whatever the program no longer has is
 * named with its step.
 */
final class LessonCheck {
    /** So long the program may take until a setting stands or a task is noticed, in milliseconds. */
    private static final long PATIENCE = 4_000;
    /**
     * So long something may take to appear in a window that has just opened, in milliseconds. Some windows work their
     * rows out first, and on a busy machine that takes longer than any user waits.
     */
    private static final long COMES = 15_000;
    private static final Set<String> SWITCHED = Set.of("an", "aus");
    /** So many share a perspective one after the other. With more of them the many open windows slow each other down. */
    private static final int TOGETHER = 8;

    private final DesktopContext context;
    private final SchoolStore store;
    private final FxPerspectives perspectives;
    private final Set<String> exercises;
    private final boolean together;
    private final List<String> framed = new ArrayList<>();
    private final Set<String> coming = new TreeSet<>();
    private final List<String> times = new ArrayList<>();
    private String shared;
    private int played;

    /**
     * @param exercises the series of the exercises on old prices
     * @param together  whether several share a perspective, which saves opening every window each time; otherwise each
     *                  one gets its own, as the user gets it
     */
    LessonCheck(DesktopContext context, SchoolStore store, FxPerspectives perspectives, Set<String> exercises, boolean together) {
        this.context = context;
        this.store = store;
        this.perspectives = perspectives;
        this.exercises = exercises;
        this.together = together;
    }

    /** What was framed for which words, to see whether it is what was meant; only noted in new perspectives. */
    List<String> framed() {
        return framed;
    }

    /** How long the windows took that were looked at for all that is meant to be in them. */
    List<String> times() {
        return times;
    }

    /** What is about windows the program does not have yet. It is left out and counts as soon as there is the window. */
    Set<String> coming() {
        return coming;
    }

    /** @return what does not work, ready to be read by whoever writes the lessons; empty when all of it does */
    List<String> problems(LessonScript script) {
        if (!together) return problems(script, null);
        if (played++ % TOGETHER == 0) renew();
        // Among the windows of other lessons something may have no room. What counts is what the user gets.
        return problems(script, shared).isEmpty() ? List.of() : problems(script, null);
    }

    /**
     * Whether everything these show is there, without playing each of them: a window is opened once for all that is
     * looked for in it. Only what is missing then, or has to be done, is played as the user gets it.
     */
    List<String> problems(Collection<LessonScript> scripts) {
        Map<Act.Open, Map<Act, Set<LessonScript>>> places = new TreeMap<>(Comparator.comparing(open -> open.window() + " " + open.example()));
        Set<LessonScript> toPlay = new LinkedHashSet<>();
        for (LessonScript script : scripts) {
            Map<String, Act.Open> opened = new HashMap<>();
            for (LessonStep step : script.steps()) {
                if (!(step instanceof LessonStep.Say say)) {
                    toPlay.add(script);
                    continue;
                }
                for (Act act : say.acts()) {
                    if (act instanceof Act.Open open) opened.put(open.window(), open);
                    if (act instanceof Act.Draw || act instanceof Act.Indicator || act instanceof Act.Press) toPlay.add(script);
                    places.computeIfAbsent(opened.getOrDefault(act.window(), new Act.Open(act.window(), null)), window -> new LinkedHashMap<>())
                            .computeIfAbsent(act, some -> new LinkedHashSet<>()).add(script);
                }
            }
        }
        List<String> problems = new ArrayList<>();
        for (LessonScript script : toPlay) problems.addAll(problems(script, null));
        places.forEach((open, acts) -> {
            long begun = System.nanoTime();
            if (!Stagehand.get().offers(open.window())) {
                acts.values().forEach(some -> some.forEach(script -> coming(open.window(), script.title())));
                return;
            }
            if (played++ % TOGETHER == 0) renew();
            Map<Act, String> missing = missing(open, acts.keySet());
            if (!missing.isEmpty()) {
                // Among the windows of others something may have no room. What counts is what the user gets.
                renew();
                missing = missing(open, missing.keySet());
            }
            missing.forEach((act, reason) -> {
                // Where something is set before, the place may come only with that.
                List<LessonScript> without = acts.get(act).stream().filter(script -> !toPlay.contains(script))
                        .filter(script -> plain(script) || !problems(script, null).isEmpty()).toList();
                if (without.isEmpty()) return;
                LessonScript first = without.getFirst();
                int step = 1;
                while (step < first.steps().size() && !(first.steps().get(step - 1) instanceof LessonStep.Say say && say.acts().contains(act))) step++;
                String others = without.stream().skip(1).map(LessonScript::title).collect(Collectors.joining(", "));
                problems.add(first.title() + ", Schritt " + step + ": " + reason + (others.isEmpty() ? "" : " Ebenso: " + others + "."));
            });
            times.add((System.nanoTime() - begun) / 1_000_000 + " ms " + open.window() + ", " + acts.size() + " Stellen");
        });
        return problems;
    }

    /** Whether it only opens windows and points at something in them. */
    private static boolean plain(LessonScript script) {
        return script.steps().stream().allMatch(step -> step instanceof LessonStep.Say say
                && say.acts().stream().allMatch(act -> act instanceof Act.Open || act instanceof Act.Point));
    }

    /** What this window does not have of all that is looked for in it, each with the reason in words. */
    private Map<Act, String> missing(Act.Open open, Collection<Act> acts) {
        Stagehand hands = Stagehand.get();
        LessonStage stage = new LessonStage(store, perspectives, hands, new LessonGoals(context, perspectives, hands), false,
                List.of(new LessonStep.Say(open.window(), List.of(open), "")));
        stage.enter(shared);
        Map<Act, String> left = new LinkedHashMap<>();
        acts.forEach(act -> left.put(act, ""));
        try {
            hands.make(stage.move(open), false);
        } catch (RuntimeException broken) {
            left.replaceAll((act, none) -> words(stage.move(open), broken.getMessage()));
            return left;
        }
        soon(COMES, () -> {
            for (Act act : List.copyOf(left.keySet())) {
                Move move = stage.move(act);
                hands.missing(move).ifPresentOrElse(reason -> left.put(act, words(move, reason)), () -> left.remove(act));
            }
            return left.isEmpty();
        });
        return left;
    }

    private void coming(String window, String title) {
        coming.add(name(window) + " (" + window + "): " + title);
    }

    private static String name(String window) {
        return window.equals(Act.MAIN) ? "AiTrader" : LessonStage.kind(window).map(PanelKind::label).orElse(window);
    }

    private void renew() {
        String old = shared;
        shared = execute(new WorkspaceCommand.CreatePerspective("Prüfung", null));
        soon(() -> Fx.call(perspectives::activeId).equals(shared));
        if (old != null) execute(new WorkspaceCommand.ClosePerspective(old));
    }

    private String execute(WorkspaceCommand command) {
        try {
            return Fx.call(() -> perspectives.execute(command)).get(60, TimeUnit.SECONDS).reference();
        } catch (InterruptedException | ExecutionException | TimeoutException failed) {
            throw new IllegalStateException(failed);
        }
    }

    private List<String> problems(LessonScript script, String perspective) {
        List<String> problems = new ArrayList<>();
        Stagehand hands = Stagehand.get();
        LessonGoals goals = new LessonGoals(context, perspectives, hands);
        LessonStage stage = new LessonStage(store, perspectives, hands, goals, true, script.steps());
        if (perspective == null) stage.enter();
        else stage.enter(perspective);
        try {
            for (LessonScript.Part part : script.parts(stage, goals, true)) {
                Step step = new Step(hands, script.title() + ", Schritt " + part.number() + ": ", problems, perspective == null);
                part.step().moves().forEach(step::make);
                if (part.from() instanceof LessonStep.Task task) task(step, stage, task, part.watch());
                if (part.from() instanceof LessonStep.Replay exercise && !exercises.contains(exercise.exercise())) {
                    step.report("Die Übung „" + exercise.exercise() + "“ gibt es nicht.");
                }
            }
        } catch (RuntimeException broken) {
            problems.add(script.title() + ": " + broken);
        } finally {
            stage.leave();
        }
        return problems;
    }

    private void task(Step step, LessonStage stage, LessonStep.Task task, LessonGoals.Watch watch) {
        if (task.goal() instanceof Goal.Opened opened && !Stagehand.get().offers(opened.window())) return;
        Move place = stage.place(task);
        if (place != null) step.make(place);
        for (Act act : task.shown()) step.make(stage.move(act));
        if (watch == null || task.shown().isEmpty()) return;
        if (task.goal() instanceof Goal.Setting setting && setting.anyChange()) return;
        if (!soon(watch)) step.report("Wer es so macht, wie „Zeig es mir“ es vormacht, hat die Aufgabe nicht geschafft. Verlangt ist: " + task.goal() + ".");
    }

    /** Whether the search at the top lists something for what was typed. */
    private static boolean found() {
        return Fx.call(() -> Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing())
                .anyMatch(popup -> popup.getScene().getRoot().lookup(".search-popup .list-view") instanceof ListView<?> hits && !hits.getItems().isEmpty()));
    }

    private static boolean soon(BooleanSupplier condition) {
        return soon(PATIENCE, condition);
    }

    private static boolean soon(long most, BooleanSupplier condition) {
        long until = System.currentTimeMillis() + most;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > until) return false;
            try {
                Thread.sleep(60);
            } catch (InterruptedException stopped) {
                throw new IllegalStateException(stopped);
            }
        }
        return true;
    }

    private final class Step {
        private final Stagehand hands;
        private final String where;
        private final List<String> problems;
        private final boolean noting;

        Step(Stagehand hands, String where, List<String> problems, boolean noting) {
            this.hands = hands;
            this.where = where;
            this.problems = problems;
            this.noting = noting;
        }

        void report(String text) {
            problems.add(where + text);
        }

        void make(Move move) {
            String about = switch (move) {
                case Move.Open open -> open.window();
                case Move.Set set -> set.window();
                case Move.Point point -> point.window();
                case Move.Select select -> select.window();
                case Move.Press press -> press.window();
                default -> "";
            };
            if (!about.isEmpty() && !hands.offers(about)) {
                coming(about, where.replaceFirst(", Schritt \\d+: $", ""));
                return;
            }
            try {
                if (move instanceof Move.Point || move instanceof Move.Select || move instanceof Move.Press) soon(COMES, () -> hands.missing(move).isEmpty());
                hands.make(move, false);
                if (move instanceof Move.Point point && noting) {
                    String window = hands.window(point.window()).orElse(point.window());
                    framed.add(where + "„" + point.target() + "“ in " + name(point.window()) + ": " + hands.point(window, point.target(), point.table()).replace('\n', ' '));
                }
                if (LessonStage.searches(move) && !soon(COMES, LessonCheck::found)) report("Die Suche oben findet zu „" + ((Move.Set) move).value() + "“ nichts.");
                if (move instanceof Move.Set set) {
                    String window = hands.window(set.window()).orElse(set.window());
                    // What is typed may be written another way afterwards; a choice or a switch stands on what was chosen.
                    boolean chosen = SWITCHED.contains(set.value()) || !hands.options(window, set.setting()).isEmpty();
                    if (chosen && !soon(() -> stands(window, set))) {
                        report("„" + set.setting() + "“ steht danach auf „" + hands.value(window, set.setting()).orElse("") + "“ statt auf „" + set.value() + "“.");
                    }
                }
            } catch (RuntimeException missing) {
                report(words(move, missing.getMessage() == null ? missing.toString() : missing.getMessage()));
            }
        }

        private boolean stands(String window, Move.Set set) {
            String now = hands.value(window, set.setting()).orElse("");
            return LessonGoals.same(now, set.value()) || List.of(now.split(", ")).contains(set.value()) || hands.stands(window, set.setting(), set.value());
        }
    }

    /** What is wrong with this move, as one says it to whoever writes the lessons. */
    private static String words(Move move, String because) {
        Stagehand hands = Stagehand.get();
        return switch (move) {
            case Move.Open open -> "Das Fenster „" + name(open.window()) + "“ geht nicht auf. " + because;
            case Move.Set set -> hands.window(set.window()).flatMap(id -> hands.missingSetting(id, set.setting(), null)).isPresent()
                    ? gone(set.window(), set.setting()) + because
                    : "Im Fenster „" + name(set.window()) + "“ lässt sich „" + set.setting() + "“ nicht auf „" + set.value() + "“ stellen. " + because;
            case Move.Point point -> gone(point.window(), point.target()) + because;
            case Move.Select select -> gone(select.window(), "Zeile " + select.row()) + because;
            case Move.Press press -> gone(press.window(), press.button()) + because;
            case Move.Close close -> "Das Fenster „" + name(close.window()) + "“ geht nicht zu. " + because;
            case Move.Tool tool -> tool.name() + ": " + because;
            case Move.Run run -> run.what() + ": " + because;
        };
    }

    private static String gone(String window, String target) {
        return "Im Fenster „" + name(window) + "“ gibt es „" + target + "“ nicht mehr. ";
    }
}
