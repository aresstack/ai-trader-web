package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.search.Words;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * What advisors can do with the trading school: find what fits a question, give a lesson in the program's own windows
 * and steer it, and look up terms and instructions, so that they explain a thing in the same words as the program does.
 */
public final class SchoolTools {
    private static final int LESSONS = 5, HOW_TOS = 3, TERMS = 6;
    /** So long a lesson may take to put away the one before it and to open its windows. */
    private static final long PATIENCE_MILLIS = 12_000;

    private final Supplier<Schooling> school;
    private final Supplier<Evidence> evidence;
    private final Supplier<SchoolStage> windows;

    private SchoolTools(Supplier<Schooling> school, Supplier<Evidence> evidence, Supplier<SchoolStage> windows) {
        this.school = school;
        this.evidence = evidence;
        this.windows = windows;
    }

    /**
     * @param school   asked with every call; it may wait until the lessons are read
     * @param evidence how often a pattern or a signal was right
     * @param stage    null from it while the program has no window to show anything in
     */
    public static void register(DeskToolbox toolbox, Supplier<Schooling> school, Supplier<Evidence> evidence, Supplier<SchoolStage> stage) {
        SchoolTools tools = new SchoolTools(school, evidence, stage);
        toolbox.topic(ToolTopic.of("school", "the trading school: what a term means, how something is done when trading or in this program, and "
                        + "lessons the user can take",
                "Fragt der Nutzer, was ein Begriff heißt oder wie etwas beim Handeln oder im Programm geht (etwa: Wie wähle ich einen "
                        + "Optionsschein aus?), sieh mit school_list nach, was die Trading-Schule dazu hat. Antworte in zwei Sätzen mit den "
                        + "Worten aus school_term oder school_howto und biete ihm die passende Lektion an; sagt er ja, beginnt sie mit "
                        + "school_start. Fragt er mitten in einer Lektion etwas, antworte kurz zu dem Schritt, bei dem sie steht, frag, ob es "
                        + "weitergehen soll, und setz sie dann mit school_control fort.",
                "was ist ein", "was ist der", "was ist die", "was ist das", "was sind", "was heißt", "was bedeutet", "was versteht man", "erklär", "wie geht",
                "wie ich", "wie * ich", "wie man", "wie * man", "funktionier", "worauf achte", "worauf muss", "lektion", "lerne", "beibring", "bring mir",
                "schule", "begriff", "anfänger", "grundlagen", "lexikon", "rundgang", "programm zeigen"));
        toolbox.register(new DeskTool("school_list",
                        "What the trading school offers. In a lesson of three to six minutes the program explains aloud, shows it in its real "
                                + "windows and lets the user do it themselves. With a question or a topic you get the lessons, instructions and terms "
                                + "that fit; without one, all courses, what the user has done and what comes next for them. Look here when the user "
                                + "asks how something in trading or in this program is done, or wants to learn something: answer in two sentences, "
                                + "then offer the lesson that fits.",
                        List.of(new DeskTool.Parameter("about", "The user's question or a topic, in German. Leave out for everything.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.list(text(arguments, "about")))))
                .register(new DeskTool("school_start",
                        "Give the user a lesson now, once they have said yes to it. From then on the program speaks and acts by itself; it takes "
                                + "its own windows and puts everything back in the end. Say no more than one short sentence after the call: the "
                                + "lesson waits until you have finished. The user can stop at any time.",
                        List.of(new DeskTool.Parameter("lesson", "Id of the lesson from school_list. Leave out for the one that comes next for the user.",
                                DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.start(text(arguments, "lesson")))))
                .register(new DeskTool("school_control",
                        "Steer the lesson that is running, when the user asks for it, and see where it is. When the user asks something in between, "
                                + "the lesson stands still: answer in a few sentences that fit the step, ask whether you may go on, and call this "
                                + "with \"fortsetzen\".",
                        List.of(new DeskTool.Parameter("action", Arrays.stream(SchoolStage.Steer.values()).map(SchoolStage.Steer::word).collect(Collectors.joining(", "))
                                + ". Leave out to see where the lesson is.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(tools.control(text(arguments, "action")))))
                .register(new DeskTool("school_term",
                        "What a technical term means, from the program's glossary: explanation, an example with numbers, what to look out for, and "
                                + "for a pattern or a signal how often it was right. Use its words when you explain a term. With show the user sees "
                                + "the place in the program where it stands.",
                        List.of(new DeskTool.Parameter("term", "The term, e.g. Omega or Basispreis.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("show", "true to show the user where it stands.", DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(tools.term(text(arguments, "term"), flag(arguments, "show")))))
                .register(new DeskTool("school_howto",
                        "How something is done in this program, step by step, for a question such as \"Wie setze ich einen Alarm?\". With show the "
                                + "program shows it to the user in their own windows.",
                        List.of(new DeskTool.Parameter("question", "The user's question, in German, or the id of an instruction.", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("show", "true to show it to the user.", DeskTool.Kind.FLAG, false)),
                        arguments -> DeskToolResult.text(tools.howTo(text(arguments, "question"), flag(arguments, "show")))));
    }

    private SchoolStage stage() {
        SchoolStage stage = windows.get();
        if (stage == null) throw new IllegalStateException("Die Trading-Schule ist gerade nicht erreichbar.");
        return stage;
    }

    // ── What there is ──────────────────────────────────────────

    private String list(String about) {
        Schooling schooling = school.get();
        SchoolLibrary library = schooling.library();
        if (library.isEmpty()) return "Die Trading-Schule hat gerade keine Lektionen.";
        StringBuilder text = new StringBuilder();
        if (about.isBlank()) {
            schooling.next().ifPresent(next -> text.append("Als Nächstes passt für den Nutzer: ").append(line(schooling, next)).append('\n'));
            for (Course course : schooling.courses()) {
                text.append("Kurs „").append(course.title()).append("“. ").append(course.audience()).append('\n');
                library.lessons(course).forEach(lesson -> text.append("  ").append(line(schooling, lesson)).append('\n'));
            }
            return text.append("Bei einer Frage nenn sie als about, dann siehst du nur, was dazu passt.").toString();
        }
        List<Lesson> lessons = best(schooling.search().lessons(about), LESSONS);
        List<HowTo> howTos = best(schooling.search().howTos(about), HOW_TOS);
        List<GlossaryTerm> terms = best(schooling.search().terms(about), TERMS);
        if (lessons.isEmpty() && howTos.isEmpty() && terms.isEmpty()) {
            return "Dazu hat die Trading-Schule nichts. Ohne about siehst du alle Kurse.";
        }
        if (!lessons.isEmpty()) text.append("Lektionen, die passendste zuerst (school_start gibt eine):\n");
        lessons.forEach(lesson -> text.append("  ").append(line(schooling, lesson)).append(". ").append(lesson.opening()).append('\n'));
        if (!howTos.isEmpty()) text.append("Anleitungen (school_howto liest oder zeigt sie):\n");
        howTos.forEach(howTo -> text.append("  ").append(howTo.id()).append(": ").append(howTo.question()).append('\n'));
        if (!terms.isEmpty()) text.append("Begriffe (school_term): ").append(terms.stream().map(GlossaryTerm::term).collect(Collectors.joining(", "))).append('\n');
        return text.toString().stripTrailing();
    }

    private static <T> List<T> best(List<T> found, int most) {
        return found.subList(0, Math.min(most, found.size()));
    }

    private static String line(Schooling schooling, Lesson lesson) {
        String standing = switch (schooling.standing(lesson)) {
            case OPEN -> "";
            case KNOWN -> ", kann er schon";
            case DONE -> ", schon gemacht";
        };
        return lesson.id() + ": " + lesson.title() + " (" + lesson.minutes() + " Minuten" + standing + ")";
    }

    // ── A lesson ───────────────────────────────────────────────

    private String start(String wanted) throws InterruptedException {
        Schooling schooling = school.get();
        Lesson lesson = wanted.isBlank()
                ? schooling.next().orElseThrow(() -> new IllegalArgumentException("Der Nutzer hat alle Lektionen gemacht. Nenn eine, die er wiederholen will."))
                : find(schooling, wanted);
        SchoolStage stage = stage();
        stage.lesson(lesson);
        String shown = "Lektion " + lesson.id() + " ";
        for (long waited = 0; waited < PATIENCE_MILLIS; waited += 100) {
            Optional<String> running = stage.running();
            if (running.isPresent() && running.get().startsWith(shown)) {
                return "„" + lesson.title() + "“ beginnt und dauert etwa " + lesson.minutes() + " Minuten. Ab jetzt erklärt die Schule selbst. "
                        + "Sag höchstens noch einen kurzen Satz, sie wartet so lange.";
            }
            Thread.sleep(100);
        }
        return "„" + lesson.title() + "“ beginnt gleich. Sieh mit school_control nach, ob sie läuft.";
    }

    private static Lesson find(Schooling schooling, String wanted) {
        SchoolLibrary library = schooling.library();
        return library.lesson(wanted).or(() -> library.lessons().stream().filter(lesson -> lesson.title().equalsIgnoreCase(wanted.strip())).findFirst())
                .orElseThrow(() -> {
                    List<Lesson> close = best(schooling.search().lessons(wanted), LESSONS);
                    return new IllegalArgumentException("Eine Lektion „" + wanted + "“ gibt es nicht. " + (close.isEmpty() ? "school_list nennt alle."
                            : "Meinst du eine davon? " + close.stream().map(lesson -> lesson.id() + " (" + lesson.title() + ")").collect(Collectors.joining(", "))));
                });
    }

    private String control(String action) throws InterruptedException {
        SchoolStage stage = stage();
        if (stage.running().isEmpty()) return "Gerade läuft keine Lektion.";
        if (!action.isBlank()) {
            SchoolStage.Steer how = SchoolStage.Steer.of(action).orElseThrow(() -> new IllegalArgumentException("„" + action + "“ geht nicht. Möglich sind: "
                    + Arrays.stream(SchoolStage.Steer.values()).map(SchoolStage.Steer::word).collect(Collectors.joining(", ")) + "."));
            stage.steer(how);
            // Long enough for the next step to be there.
            Thread.sleep(700);
            if (how == SchoolStage.Steer.END) return "Die Lektion ist beendet, die Fenster stehen wieder wie vorher.";
        }
        return stage.running().orElse("Die Lektion ist zu Ende.");
    }

    // ── Looking something up ───────────────────────────────────

    private String term(String wanted, boolean show) {
        Schooling schooling = school.get();
        GlossaryTerm term = schooling.library().term(wanted).or(() -> schooling.search().terms(wanted).stream().findFirst())
                .orElseThrow(() -> new IllegalArgumentException("„" + wanted + "“ steht nicht im Lexikon."));
        StringBuilder text = new StringBuilder(term.term());
        if (!term.also().isEmpty()) text.append(" (auch: ").append(String.join(", ", term.also())).append(')');
        text.append("\n").append(term.brief());
        if (!term.example().isEmpty()) text.append("\nBeispiel: ").append(term.example());
        if (!term.watch().isEmpty()) text.append("\nDarauf achten: ").append(term.watch());
        measured(term, text);
        if (!term.related().isEmpty()) text.append("\nGehört dazu: ").append(String.join(", ", term.related()));
        schooling.library().lesson(term.lesson()).ifPresent(lesson -> text.append("\nLektion dazu: ").append(line(schooling, lesson)));
        if (show && term.show() != null) {
            stage().term(term);
            text.append("\nDer Nutzer sieht jetzt, wo es im Programm steht.");
        } else if (show) {
            text.append("\nDafür gibt es im Programm keine eigene Stelle.");
        }
        return text.toString();
    }

    /** How often what the term stands for was right; that nothing is measured is said as well, before somebody invents a figure. */
    private void measured(GlossaryTerm term, StringBuilder text) {
        Evidence measured = evidence.get();
        for (String signal : term.evidence()) {
            text.append("\nGemessen, ").append(measured.subject(signal).map(EvidenceSubject::label).orElse(signal)).append(": ")
                    .append(measured.closest(signal, Situation.ANY).map(report -> EvidenceText.sentence(report) + " (" + EvidenceText.basis(report) + ")")
                            .orElse("noch keine Zahlen.")).append(" [").append(signal).append(']');
        }
        if (!term.evidence().isEmpty()) text.append("\nMehr dazu, auch für die Lage einer Aktie, sagt evidence_ask.");
    }

    private String howTo(String question, boolean show) {
        Schooling schooling = school.get();
        Optional<HowTo> known = schooling.library().howTo(question);
        List<HowTo> found = known.map(List::of).orElseGet(() -> schooling.search().howTos(question));
        List<String> missing = known.isPresent() || found.isEmpty() ? List.of() : schooling.search().missing(found.getFirst(), question);
        if (found.isEmpty() || missing.containsAll(Words.telling(question))) {
            return "Dazu gibt es keine Anleitung. Vielleicht passt eine Lektion: school_list mit der Frage als about. Einen Begriff erklärt school_term.";
        }
        HowTo howTo = found.getFirst();
        StringBuilder text = new StringBuilder(howTo.question()).append('\n').append(howTo.answer());
        schooling.library().lesson(howTo.lesson()).ifPresent(lesson -> text.append("\nLektion dazu: ").append(line(schooling, lesson)));
        if (!missing.isEmpty()) {
            text.append("\nDas ist die nächstliegende Anleitung; davon steht nichts darin: ").append(String.join(", ", missing))
                    .append(". Geht es um etwas anderes, sag das, oder nimm eine der anderen.");
        }
        if (found.size() > 1) {
            text.append("\nÄhnlich, mit der Id aufzurufen: ").append(best(found.subList(1, found.size()), HOW_TOS).stream()
                    .map(other -> other.id() + " (" + other.question() + ")").collect(Collectors.joining(", ")));
        }
        if (show && !howTo.steps().isEmpty()) {
            stage().howTo(howTo);
            text.append("\nDas Programm zeigt es dem Nutzer jetzt und erklärt es dabei selbst. Sag höchstens noch einen kurzen Satz, es wartet so lange.");
        } else if (show) {
            text.append("\nZu zeigen gibt es dabei nichts, erklär es in Worten.");
        }
        return text.toString();
    }

    // ── Arguments ──────────────────────────────────────────────

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static boolean flag(Map<String, Object> arguments, String name) {
        return Boolean.parseBoolean(text(arguments, name));
    }
}
