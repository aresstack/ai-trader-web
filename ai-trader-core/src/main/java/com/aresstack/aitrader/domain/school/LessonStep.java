package com.aresstack.aitrader.domain.school;

import java.util.List;
import java.util.Objects;

/** One step of a lesson: the advisor shows something, the user does something, or a question is asked. */
public sealed interface LessonStep {

    /**
     * The advisor says something and shows it at the same time.
     *
     * @param acts    what is done in the program while the words are spoken, in this order
     * @param picture file name of an explaining picture, or empty
     */
    record Say(String say, List<Act> acts, String picture) implements LessonStep {
        public Say {
            say = required(say, "say");
            acts = acts == null ? List.of() : List.copyOf(acts);
            picture = Objects.requireNonNullElse(picture, "").strip();
        }
    }

    /**
     * The user does it.
     *
     * @param goal how the program notices that it is done; null when the user says so
     * @param hint the first help in words when it takes a while
     * @param show what the advisor does on "show me"; empty when it follows from the goal
     */
    record Task(String task, Goal goal, String hint, List<Act> show) implements LessonStep {
        public Task {
            task = required(task, "task");
            hint = Objects.requireNonNullElse(hint, "").strip();
            show = show == null ? List.of() : List.copyOf(show);
        }

        /** What shows the task: the lesson's own acts, or the one act that reaches the goal; empty when neither is known. */
        public List<Act> shown() {
            if (!show.isEmpty() || goal == null) return show;
            return switch (goal) {
                case Goal.Opened opened -> List.of(new Act.Open(opened.window(), null));
                case Goal.Setting setting -> setting.anyChange()
                        ? List.of(new Act.Point(setting.window(), setting.setting(), ""))
                        : List.of(new Act.Put(setting.window(), setting.setting(), setting.value()),
                                new Act.Point(setting.window(), setting.setting(), ""));
                case Goal.Selected selected -> List.of(new Act.Select(selected.window(),
                        selected.row().isEmpty() ? "1" : selected.row(), selected.table()));
                case Goal.IndicatorShown indicator -> List.of(new Act.Indicator("chart", indicator.name(), true));
                default -> List.of();
            };
        }

        /** The place the task is about, framed as the second help; null when the task names none. */
        public Act.Point place() {
            for (Act act : show) if (act instanceof Act.Point point) return point;
            return switch (goal) {
                case Goal.Setting setting -> new Act.Point(setting.window(), setting.setting(), "");
                case Goal.Selected selected when !selected.row().isEmpty() ->
                        new Act.Point(selected.window(), selected.row(), selected.table());
                case null, default -> null;
            };
        }
    }

    /**
     * @param right   index of the right answer in {@link #choices}
     * @param because the reason for each answer; one entry when the same reason fits all
     */
    record Question(String ask, List<String> choices, int right, List<String> because) implements LessonStep {
        public Question {
            ask = required(ask, "ask");
            choices = List.copyOf(choices);
            because = List.copyOf(because);
            if (choices.size() < 2) throw new IllegalArgumentException("choices braucht mindestens zwei Antworten");
            if (right < 0 || right >= choices.size()) throw new IllegalArgumentException("right zeigt auf keine der Antworten");
            if (because.isEmpty() || because.size() != 1 && because.size() != choices.size()) {
                throw new IllegalArgumentException("because ist ein Satz oder eine Begründung je Antwort");
            }
        }

        public String because(int choice) {
            return because.size() == 1 ? because.get(0) : because.get(choice);
        }
    }

    /**
     * An exercise on old prices.
     *
     * @param exercise its identifier
     * @param cases    how many cases are played within the lesson
     * @param say      what the advisor says before it, or empty
     */
    record Replay(String exercise, int cases, String say) implements LessonStep {
        /** So many cases a lesson plays when it does not say; a whole round would be long. */
        public static final int USUAL_CASES = 3;

        public Replay {
            exercise = required(exercise, "replay");
            if (cases < 1) throw new IllegalArgumentException("cases muss mindestens 1 sein");
            say = Objects.requireNonNullElse(say, "").strip();
        }
    }

    private static String required(String text, String name) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException(name + " fehlt");
        return text.strip();
    }
}
