package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.present.Move;
import demo.ui.fx.present.Step;
import demo.ui.fx.present.Until;
import demo.ui.fx.present.Walkthrough;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * What is going to be shown, step by step: a lesson from its first sentence to the one to remember, an instruction, or
 * the place of a term.
 *
 * @param title   as it stands in the bar
 * @param advisor who explains it
 * @param lesson  the lesson; null for an instruction or a term
 * @param deeper  id of the lesson that goes deeper than an instruction or a term, or empty
 * @param steps   what happens; a lesson has an opening and an end around them
 */
record LessonScript(String title, String advisor, Lesson lesson, String deeper, List<LessonStep> steps) {

    static LessonScript of(Lesson lesson) {
        return new LessonScript(lesson.title(), lesson.advisor(), lesson, "", lesson.steps());
    }

    static LessonScript of(HowTo howTo) {
        return new LessonScript(howTo.question(), Advisor.TRADE, null, howTo.lesson(), howTo.steps());
    }

    static LessonScript of(GlossaryTerm term) {
        List<Act> acts = term.show() == null ? List.of()
                : Stream.<Act>of(new Act.Open(term.show().window(), term.showFor()), term.showWith(), term.show()).filter(Objects::nonNull).toList();
        return new LessonScript(term.term(), Advisor.TRADE, null, term.lesson(), List.of(new LessonStep.Say(term.brief(), acts, "")));
    }

    /**
     * One step of the tour.
     *
     * @param step   what is said and done
     * @param from   the step of the lesson it shows; null for the opening and the end
     * @param number which one that is, counted from 1 as in its file; 0 for the opening
     * @param watch  notices that the user has done what they were asked to; null when there is nothing to notice
     * @param last   nothing follows: the step stays until the user has read it
     */
    record Part(Step step, LessonStep from, int number, LessonGoals.Watch watch, boolean last) {
    }

    /** @param replay whether the program has exercises on old prices; without them those steps are left out */
    List<Part> parts(LessonStage stage, LessonGoals goals, boolean replay) {
        List<Part> parts = new ArrayList<>();
        if (lesson != null) parts.add(new Part(new Step("opening", lesson.opening(), List.of(), Until.said()), null, 0, null, false));
        int number = 0;
        for (LessonStep step : steps) {
            number++;
            boolean last = lesson == null && number == steps.size();
            String id = Integer.toString(number);
            switch (step) {
                case LessonStep.Say say -> {
                    List<Move> moves = new ArrayList<>(say.acts().stream().map(stage::move).toList());
                    prepare(moves, stage);
                    parts.add(new Part(new Step(id, say.say(), moves, last ? Until.click() : Until.said()), step, number, null, last));
                }
                case LessonStep.Task task -> {
                    LessonGoals.Watch watch = goals.visible(task.goal()) ? goals.watch(task.goal(), task.task()) : null;
                    parts.add(new Part(new Step(id, task.task(), ready(task.goal(), stage, watch),
                            Until.when(task.hint(), watch == null ? () -> false : watch)), step, number, watch, last));
                }
                case LessonStep.Question question ->
                        parts.add(new Part(new Step(id, question.ask(), List.of(), Until.told()), step, number, null, last));
                case LessonStep.Replay exercise -> {
                    if (replay) parts.add(new Part(new Step(id, exercise.say(), List.of(), Until.told()), step, number, null, last));
                }
            }
        }
        if (lesson != null) {
            parts.add(new Part(new Step("remember", "Zum Merken: " + lesson.remember(), List.of(), Until.click()), null, number + 1, null, true));
        }
        return parts;
    }

    /** How many steps the user is told there are. */
    int count() {
        return lesson == null ? steps.size() : steps.size() + 1;
    }

    static Walkthrough tour(String title, List<Part> parts) {
        return new Walkthrough(title, parts.stream().map(Part::step).toList());
    }

    /** Looks how the windows are set that a step has just opened, before anything is changed in them. */
    private static void prepare(List<Move> moves, LessonStage stage) {
        int opened = 0;
        while (opened < moves.size() && moves.get(opened) instanceof Move.Open) opened++;
        if (opened == 0 || moves.stream().skip(opened).allMatch(Move.Point.class::isInstance)) return;
        moves.add(opened, Move.run("Die Fenster vorbereiten", () -> {
            stage.look();
            return null;
        }));
    }

    /** The window a task is about comes to the front, and there is something left to do in it. */
    private static List<Move> ready(Goal goal, LessonStage stage, LessonGoals.Watch watch) {
        List<Move> moves = new ArrayList<>();
        String window = switch (goal) {
            case Goal.Setting setting -> setting.window();
            case Goal.Selected selected -> selected.window();
            case Goal.IndicatorShown indicator -> "chart";
            case Goal.Drawn drawn -> "chart";
            case null, default -> "";
        };
        if (!window.isEmpty()) moves.add(Move.open(window));
        moves.add(Move.run("Die Aufgabe vorbereiten", () -> {
            if (!window.isEmpty()) stage.look();
            stage.prepare(goal);
            if (watch != null) watch.look();
            return null;
        }));
        return moves;
    }
}
