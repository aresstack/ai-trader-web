package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.school.PathQuestion;
import com.aresstack.aitrader.domain.school.WindowHelp;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Looks through the school's files for what does not fit together: a lesson that leads to one that does not exist, a
 * word that is explained twice, a sentence a voice cannot read. It needs no running program; whether the windows still
 * have what the lessons point at is checked by a rehearsal in the running program.
 */
public final class SchoolContentCheck {
    public static final int LONGEST_TITLE = 60, LONGEST_BRIEF = 220, MOST_CHOICES = 4;
    private static final int MOST_SENTENCES = 2;
    private static final Set<String> ADVISORS = Set.of("handel", "politik", "forschung");
    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    /**
     * Something to put right.
     *
     * @param where the file and, in a lesson, the step
     * @param what  what is wrong, in German like the files themselves
     * @param open  only not written yet: a reference to a lesson, term or instruction that may still come
     */
    public record Problem(String where, String what, boolean open) {
        @Override public String toString() {
            return where + ": " + what;
        }
    }

    private final SchoolContent content;
    private final Predicate<String> knownWindow;
    private final Predicate<String> knownIndicator;
    private final Predicate<String> knownSignal;
    private final List<Problem> problems = new ArrayList<>();
    private final Set<String> lessonIds = new HashSet<>();
    private final Set<String> howToIds = new HashSet<>();
    private final SchoolLibrary library;

    /**
     * @param knownWindow    whether the program has a window of this kind
     * @param knownIndicator whether the chart has an indicator of this name
     * @param knownSignal    whether the hit rate of a signal of this id is measured
     */
    public SchoolContentCheck(SchoolContent content, Predicate<String> knownWindow, Predicate<String> knownIndicator, Predicate<String> knownSignal) {
        this.content = content;
        this.knownWindow = knownWindow;
        this.knownIndicator = knownIndicator;
        this.knownSignal = knownSignal;
        this.library = content.library();
        content.lessons().forEach(lesson -> lessonIds.add(lesson.id()));
        content.howTos().forEach(howTo -> howToIds.add(howTo.id()));
    }

    public List<Problem> problems() {
        problems.clear();
        courses();
        content.lessons().forEach(this::lesson);
        terms();
        howTos();
        windows();
        path();
        return List.copyOf(problems);
    }

    private void courses() {
        Set<String> seen = new HashSet<>();
        Map<String, String> taughtIn = new HashMap<>();
        for (Course course : content.courses()) {
            String where = "courses.json, Kurs " + course.id();
            if (!NAME.matcher(course.id()).matches()) wrong(where, "Die Kennung darf nur aus a–z, 0–9 und Bindestrichen bestehen.");
            if (!seen.add(course.id())) wrong(where, "Diesen Kurs gibt es zweimal.");
            if (course.audience().isBlank()) wrong(where, "„for“ fehlt: ein Satz, wem der Kurs hilft.");
            for (String lesson : course.lessons()) {
                if (!lesson.startsWith(course.id() + "/")) wrong(where, "Die Lektion „" + lesson + "“ gehört nicht zu diesem Kurs.");
                String before = taughtIn.put(lesson, course.id());
                if (before != null) wrong(where, "Die Lektion „" + lesson + "“ steht zweimal in den Kursen.");
            }
        }
    }

    private void path() {
        Set<String> courses = new HashSet<>();
        content.courses().forEach(course -> courses.add(course.id()));
        for (int index = 0; index < content.path().size(); index++) {
            String where = "path.json, Frage " + (index + 1);
            PathQuestion question = content.path().get(index);
            for (PathQuestion.Choice choice : question.choices()) {
                for (String course : choice.courses()) if (!courses.contains(course)) wrong(where, "Einen Kurs „" + course + "“ gibt es nicht.");
                Set<String> known = switch (question.about()) {
                    case GOAL -> Set.of();
                    case EXPERIENCE -> names(TraderProfile.Experience.values());
                    case PRODUCTS -> names(TraderProfile.Product.values());
                };
                if (question.about() != PathQuestion.About.GOAL && choice.means().isEmpty()) wrong(where, "Zur Antwort „" + choice.text() + "“ fehlt „means“.");
                for (String means : choice.means()) if (!known.contains(means)) wrong(where, "„means“ kennt „" + means + "“ nicht. Zur Wahl: " + String.join(", ", new java.util.TreeSet<>(known)) + ".");
            }
        }
    }

    private static Set<String> names(Enum<?>[] values) {
        Set<String> names = new HashSet<>();
        for (Enum<?> value : values) names.add(value.name());
        return names;
    }

    private void lesson(Lesson lesson) {
        String where = "lessons/" + lesson.id() + ".json";
        if (lesson.title().length() > LONGEST_TITLE) {
            wrong(where, "Der Titel ist mit " + lesson.title().length() + " Zeichen zu lang, höchstens " + LONGEST_TITLE + ".");
        }
        if (lesson.minutes() < 1 || lesson.minutes() > 10) wrong(where, "„minutes“ liegt zwischen 1 und 10.");
        if (!ADVISORS.contains(lesson.advisor())) wrong(where, "Einen Berater „" + lesson.advisor() + "“ gibt es nicht. Zur Wahl: handel, politik, forschung.");
        if (lesson.steps().isEmpty()) wrong(where, "Die Lektion hat keinen Schritt.");
        spoken(where + ", opening", lesson.opening());
        spoken(where + ", remember", lesson.remember());
        for (String id : lesson.needs()) lessonThere(where + ", needs", id);
        for (String id : lesson.next()) lessonThere(where + ", next", id);
        if (lesson.needs().contains(lesson.id()) || lesson.next().contains(lesson.id())) wrong(where, "Die Lektion verweist auf sich selbst.");
        for (String term : lesson.terms()) termThere(where + ", terms", term);
        steps(where, lesson.steps(), false);
    }

    private void steps(String where, List<LessonStep> steps, boolean onlyShown) {
        for (int index = 0; index < steps.size(); index++) {
            String at = where + ", Schritt " + (index + 1);
            switch (steps.get(index)) {
                case LessonStep.Say say -> {
                    spoken(at, say.say());
                    if (!say.picture().isEmpty() && !content.pictures().contains(say.picture())) {
                        wrong(at, "Das Bild „" + say.picture() + "“ gibt es nicht unter pictures/.");
                    }
                    acts(at, say.acts());
                }
                case LessonStep.Task task -> {
                    if (onlyShown) wrong(at, "Eine Anleitung zeigt nur; Aufgaben gehören in eine Lektion.");
                    spoken(at, task.task());
                    if (task.goal() != null && task.hint().isEmpty()) wrong(at, "Zu einer Aufgabe mit „until“ gehört ein „hint“.");
                    if (!task.hint().isEmpty()) spoken(at + ", hint", task.hint());
                    acts(at, task.show());
                    goal(at, task.goal());
                }
                case LessonStep.Question question -> {
                    if (onlyShown) wrong(at, "Eine Anleitung zeigt nur; Fragen gehören in eine Lektion.");
                    spoken(at, question.ask());
                    if (question.choices().size() > MOST_CHOICES) wrong(at, "Höchstens " + MOST_CHOICES + " Antworten.");
                    if (new HashSet<>(question.choices()).size() != question.choices().size()) wrong(at, "Eine Antwort steht zweimal da.");
                }
                case LessonStep.Replay replay -> {
                    if (onlyShown) wrong(at, "Eine Anleitung zeigt nur; Übungen gehören in eine Lektion.");
                    if (!replay.say().isEmpty()) spoken(at, replay.say());
                    if (!NAME.matcher(replay.exercise()).matches()) wrong(at, "„" + replay.exercise() + "“ ist keine Kennung einer Übung.");
                }
            }
        }
    }

    private void acts(String where, List<Act> acts) {
        for (Act act : acts) {
            if (act.window().equals(Act.MAIN)) {
                if (!(act instanceof Act.Point || act instanceof Act.Search)) wrong(where, "Im Hauptfenster kann ein Berater nur zeigen und suchen.");
            } else {
                windowThere(where, act.window());
            }
            if (act instanceof Act.Indicator indicator && !knownIndicator.test(indicator.name())) {
                wrong(where, "Einen Indikator „" + indicator.name() + "“ kennt der Chart nicht.");
            }
            if ((act instanceof Act.Draw || act instanceof Act.Indicator) && !act.window().equals("chart")) {
                wrong(where, "Zeichnen und Indikatoren gibt es nur im Chart.");
            }
            if (act instanceof Act.Press && act.window().equals("order")) wrong(where, "In der Ordermaske drückt nur der Nutzer.");
            if (act instanceof Act.Draw draw && draw.text().length() > 40) wrong(where, "Der Text in der Zeichnung hat mehr als 40 Zeichen.");
        }
    }

    private void goal(String where, Goal goal) {
        switch (goal) {
            case Goal.Opened opened -> windowThere(where, opened.window());
            case Goal.Setting setting -> windowThere(where, setting.window());
            case Goal.Selected selected -> windowThere(where, selected.window());
            case Goal.IndicatorShown indicator -> {
                if (!knownIndicator.test(indicator.name())) wrong(where, "Einen Indikator „" + indicator.name() + "“ kennt der Chart nicht.");
            }
            case null, default -> { }
        }
    }

    private void terms() {
        Map<String, String> names = new HashMap<>();
        for (GlossaryTerm term : content.terms()) {
            String where = "terms, „" + term.term() + "“";
            name(names, where, term.term(), term.term());
            for (String also : term.also()) name(names, where, also, term.term());
            if (term.brief().isBlank()) wrong(where, "„short“ fehlt.");
            if (term.brief().length() > LONGEST_BRIEF) {
                wrong(where, "„short“ ist zugleich der Tooltip und mit " + term.brief().length() + " Zeichen zu lang, höchstens " + LONGEST_BRIEF + ".");
            }
            if (term.example().isBlank()) wrong(where, "„example“ fehlt.");
            for (String signal : term.evidence()) {
                if (!knownSignal.test(signal)) wrong(where + ", evidence", "Ein gemessenes Signal „" + signal + "“ gibt es nicht.");
            }
            for (String related : term.related()) termThere(where + ", related", related);
            if (!term.lesson().isEmpty()) lessonThere(where + ", lesson", term.lesson());
            if (term.show() != null && !term.show().window().equals(Act.MAIN)) windowThere(where + ", show", term.show().window());
        }
    }

    private void name(Map<String, String> names, String where, String name, String owner) {
        String before = names.putIfAbsent(name.strip().toLowerCase(Locale.GERMAN), owner);
        if (before != null) wrong(where, "Der Name „" + name + "“ steht schon bei „" + before + "“.");
    }

    private void howTos() {
        Set<String> seen = new HashSet<>();
        for (HowTo howTo : content.howTos()) {
            String where = "howto, „" + howTo.id() + "“";
            if (!NAME.matcher(howTo.id()).matches()) wrong(where, "Die Kennung darf nur aus a–z, 0–9 und Bindestrichen bestehen.");
            if (!seen.add(howTo.id())) wrong(where, "Diese Anleitung gibt es zweimal.");
            if (!howTo.question().endsWith("?")) wrong(where, "„question“ ist eine Frage und endet mit einem Fragezeichen.");
            if (howTo.answer().isBlank()) wrong(where, "„answer“ fehlt.");
            if (!howTo.window().isEmpty() && !howTo.window().equals(Act.MAIN)) windowThere(where, howTo.window());
            if (!howTo.lesson().isEmpty()) lessonThere(where + ", lesson", howTo.lesson());
            steps(where, howTo.steps(), true);
        }
    }

    private void windows() {
        Set<String> seen = new HashSet<>();
        for (WindowHelp help : content.windows()) {
            String where = "windows.json, " + help.window();
            windowThere(where, help.window());
            if (!seen.add(help.window())) wrong(where, "Dieses Fenster steht zweimal da.");
            if (help.purpose().isBlank()) wrong(where, "„purpose“ fehlt: ein Satz, wozu das Fenster da ist.");
            if (help.howTos().isEmpty()) wrong(where, "Mindestens eine Anleitung gehört dazu.");
            for (String id : help.howTos()) {
                if (!howToIds.contains(id)) open(where, "Die Anleitung „" + id + "“ gibt es noch nicht.");
            }
            if (!help.lesson().isEmpty()) lessonThere(where, help.lesson());
            for (String term : help.terms()) termThere(where, term);
        }
    }

    private void spoken(String where, String text) {
        if (text == null || text.isBlank()) {
            wrong(where, "Der Text fehlt.");
            return;
        }
        for (String stumble : SpokenText.stumbles(text)) wrong(where, "Das wird vorgelesen, darin steht " + stumble + ".");
        int sentences = SpokenText.sentences(text);
        if (sentences > MOST_SENTENCES) wrong(where, "Das sind " + sentences + " Sätze am Stück, höchstens " + MOST_SENTENCES + "; teil den Schritt.");
    }

    private void lessonThere(String where, String id) {
        if (!lessonIds.contains(id)) open(where, "Die Lektion „" + id + "“ gibt es noch nicht.");
    }

    private void termThere(String where, String name) {
        if (library.term(name).isEmpty()) open(where, "Der Begriff „" + name + "“ steht noch nicht im Lexikon.");
    }

    private void windowThere(String where, String window) {
        if (!knownWindow.test(window)) wrong(where, "Eine Fensterart „" + window + "“ gibt es nicht.");
    }

    private void wrong(String where, String what) {
        problems.add(new Problem(where, what, false));
    }

    private void open(String where, String what) {
        problems.add(new Problem(where, what, true));
    }
}
