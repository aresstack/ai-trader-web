package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.DemoDesk;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every lesson, every instruction and the place of every term still fit the program: they are played through in demo
 * mode, without a voice. What a window no longer has is named with title and step, so that a renamed setting is noticed
 * here and not by whoever wants to learn.
 *
 * <p>To be quick, lessons about the same windows share a perspective, and of what instructions and terms point at it is
 * only looked whether it is there. Whoever has changed a window plays only what is about it: with
 * {@code AITRADER_SCHOOL_WINDOW=<window kinds>} in the environment. With {@code AITRADER_SCHOOL_ONLY=<ids>} only these are
 * played, and with {@code AITRADER_SCHOOL_FRESH=1} all of them, just as the user gets them; then
 * {@code build/school-check/} also tells what was framed.</p>
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LessonsFitTheProgramTest {
    /** Parts of what is to be played, e.g. {@code 2/3}, to spread it over several runs. */
    private static final String PART = wish("PART", "1/1"), ONLY = wish("ONLY", ""), WINDOW = wish("WINDOW", "");
    private static final boolean FRESH = !ONLY.isEmpty() || wish("FRESH", "").equals("1");

    @TempDir static Path home;
    private static DemoDesk desk;
    private static School school;
    private static LessonCheck check;

    @BeforeAll static void open() throws Exception {
        desk = DemoDesk.open(home);
        DemoDesk.await("the school is open for lessons", () -> SchoolHelp.desk().isPresent() && DemoDesk.onFx(() -> ((School) SchoolHelp.desk().get()).player().get()) != null);
        school = (School) SchoolHelp.desk().orElseThrow();
        check = new LessonCheck(school.context(), school.store(), ((LessonPlayer) school.player().get()).perspectives(),
                school.replay().map(replay -> replay.exercises().stream().map(SchoolReplay.Exercise::id).collect(Collectors.toSet())).orElseThrow(), !FRESH);
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void everyLesson() throws Exception {
        all("lessons", school.schooling().library().lessons(), Lesson::id, LessonScript::of);
    }

    @Test void everyInstruction() throws Exception {
        looked("howto", school.schooling().library().howTos().stream().filter(howTo -> !howTo.steps().isEmpty()).toList(), HowTo::id, LessonScript::of);
    }

    @Test void thePlaceOfEveryTerm() throws Exception {
        looked("terms", school.schooling().library().terms().stream().filter(term -> term.show() != null).toList(),
                GlossaryTerm::term, LessonScript::of);
    }

    private static String wish(String name, String usual) {
        return System.getenv().getOrDefault("AITRADER_SCHOOL_" + name, usual);
    }

    /** What only shows something need not be played one by one, unless that is wanted. */
    private static <T> void looked(String name, List<T> things, Function<T, String> id, Function<T, LessonScript> script) throws Exception {
        if (FRESH) all(name, things, id, script);
        else report(name, check.problems(things.stream().map(script).filter(LessonsFitTheProgramTest::wanted).toList()), check.times());
    }

    /** Whether this run is to play it. */
    private static boolean mine(int number, int all, String id) {
        String[] part = PART.split("/");
        return ONLY.isEmpty() ? number * Integer.parseInt(part[1]) / all == Integer.parseInt(part[0]) - 1 : List.of(ONLY.split(",")).contains(id);
    }

    private static <T> void all(String name, List<T> things, Function<T, String> id, Function<T, LessonScript> script) throws Exception {
        // Those about the same window follow each other and find it open.
        Map<String, LessonScript> scripts = things.stream().filter(thing -> wanted(script.apply(thing))).sorted(Comparator.comparing(thing -> window(script.apply(thing))))
                .collect(Collectors.toMap(id, script, (one, other) -> one, LinkedHashMap::new));
        List<String> problems = new ArrayList<>(), times = new ArrayList<>();
        int number = 0;
        for (Map.Entry<String, LessonScript> one : scripts.entrySet()) {
            if (!mine(number++, scripts.size(), one.getKey())) continue;
            long begun = System.nanoTime();
            for (String problem : check.problems(one.getValue())) problems.add(one.getKey() + ": " + problem);
            times.add((System.nanoTime() - begun) / 1_000_000 + " ms " + one.getKey());
            note(name, problems, times);
        }
        report(name, problems, times);
    }

    /** Whether it is about one of the windows this run is for. */
    private static boolean wanted(LessonScript script) {
        return WINDOW.isEmpty() || Stream.concat(acts(script).map(Act::window), script.steps().stream().map(LessonsFitTheProgramTest::goal))
                .anyMatch(List.of(WINDOW.split(","))::contains);
    }

    /** The window a task is done in; empty when it is about none. */
    private static String goal(LessonStep step) {
        if (!(step instanceof LessonStep.Task task)) return "";
        return switch (task.goal()) {
            case Goal.Setting setting -> setting.window();
            case Goal.Opened opened -> opened.window();
            case Goal.Selected selected -> selected.window();
            case null, default -> "";
        };
    }

    private static Stream<Act> acts(LessonScript script) {
        return script.steps().stream().flatMap(step -> step instanceof LessonStep.Say say ? say.acts().stream()
                : step instanceof LessonStep.Task task ? task.shown().stream() : Stream.empty());
    }

    /** The first window it needs. */
    private static String window(LessonScript script) {
        return acts(script).map(act -> act instanceof Act.Open open ? open.window() : "").filter(window -> !window.isEmpty()).findFirst().orElse("");
    }

    private static void note(String name, List<String> problems, List<String> times) throws IOException {
        Path report = Path.of("build", "school-check", name + "-" + PART.replace('/', '-') + ".txt");
        Files.createDirectories(report.getParent());
        Files.writeString(report, String.join("\n", problems) + "\n\nFenster, die es noch nicht gibt:\n" + String.join("\n", check.coming())
                + "\n\nGezeigt wurde:\n" + String.join("\n", check.framed()) + "\n\nDauer:\n" + String.join("\n", times) + "\n");
    }

    private static void report(String name, List<String> problems, List<String> times) throws IOException {
        note(name, problems, times);
        assertEquals(List.of(), problems, () -> problems.size() + " Stellen passen nicht mehr zum Programm:\n" + String.join("\n", problems) + "\n");
    }
}
