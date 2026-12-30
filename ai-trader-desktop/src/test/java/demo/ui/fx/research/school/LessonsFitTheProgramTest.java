package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Move;
import demo.ui.fx.present.Stagehand;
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
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every lesson, every instruction and the place of every term still fit the program: all of them are played through in
 * demo mode, without a voice. What a window no longer has is named with title and step, so that a renamed setting is
 * noticed here and not by whoever wants to learn.
 *
 * <p>Usually those about the same windows share a perspective, so that a window opens only once.
 * {@code -Daitrader.school.only=<ids>} plays these alone and {@code -Daitrader.school.fresh=true} all of them as the user
 * gets them, each in a new perspective; then {@code build/school-check/} also tells what was framed.</p>
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LessonsFitTheProgramTest {
    /** Parts of what is to be played, e.g. {@code 2/3}, to spread it over several runs. */
    private static final String PART = System.getProperty("aitrader.school.part", "1/1"), ONLY = System.getProperty("aitrader.school.only", "");
    private static final boolean FRESH = !ONLY.isEmpty() || Boolean.getBoolean("aitrader.school.fresh");
    /** The search for products is being rebuilt. Until then its columns are there only after somebody has searched. */
    private static final Set<String> BEING_REBUILT = Set.of("warrants", "certificates");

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
        all("howto", school.schooling().library().howTos().stream().filter(howTo -> !howTo.steps().isEmpty()).toList(), HowTo::id, LessonScript::of);
    }

    @Test void thePlaceOfEveryTerm() throws Exception {
        Map<String, List<GlossaryTerm>> places = new TreeMap<>();
        for (GlossaryTerm term : school.schooling().library().terms()) {
            if (term.show() != null && !BEING_REBUILT.contains(term.show().window())) places.computeIfAbsent(term.show().window(), window -> new ArrayList<>()).add(term);
        }
        Stagehand hands = Stagehand.get();
        List<String> problems = new ArrayList<>();
        int number = 0;
        for (Map.Entry<String, List<GlossaryTerm>> place : places.entrySet()) {
            if (!mine(number++, places.size(), place.getKey())) continue;
            String window = place.getKey();
            // The window is there once for all of its terms; only what is missing then is looked for as the user gets it.
            problems.addAll(check.problems(new LessonScript(window, "handel", null, "", List.of(new LessonStep.Say("Auf.", List.of(new Act.Open(window, null)), "")))));
            if (!hands.offers(window)) continue;
            for (GlossaryTerm term : place.getValue()) {
                if (hands.missing(Move.point(window, term.show().target(), term.show().table())).isPresent()) problems.addAll(check.problems(LessonScript.of(term)));
            }
        }
        report("terms", problems, List.of());
    }

    /** Whether this run is to play it. */
    private static boolean mine(int number, int all, String id) {
        String[] part = PART.split("/");
        return ONLY.isEmpty() ? number * Integer.parseInt(part[1]) / all == Integer.parseInt(part[0]) - 1 : List.of(ONLY.split(",")).contains(id);
    }

    private static <T> void all(String name, List<T> things, Function<T, String> id, Function<T, LessonScript> script) throws Exception {
        // Those about the same window follow each other and find it open.
        Map<String, LessonScript> scripts = things.stream().sorted(Comparator.comparing(thing -> window(script.apply(thing))))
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

    /** The first window it needs. */
    private static String window(LessonScript script) {
        return script.steps().stream().flatMap(step -> step instanceof LessonStep.Say say ? say.acts().stream() : step instanceof LessonStep.Task task ? task.shown().stream() : Stream.empty())
                .map(act -> act instanceof Act.Open open ? open.window() : "").filter(window -> !window.isEmpty()).findFirst().orElse("");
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
