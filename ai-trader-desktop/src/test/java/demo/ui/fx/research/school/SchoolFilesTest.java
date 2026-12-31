package demo.ui.fx.research.school;

import com.aresstack.aitrader.analysis.evidence.SignalCatalog;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.school.SchoolContentCheck;
import com.aresstack.aitrader.application.school.SchoolLibrary;
import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.SvgReader;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.LessonStep;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The school's files as they are in the program: readable, complete and free of contradictions. Whoever writes a
 * lesson runs this test; its messages name the file, the step and what to change.
 */
class SchoolFilesTest {
    /** Every lesson is written, so a reference to one that does not exist is a mistake as well. */
    private static final boolean COMPLETE = true;
    private static final Path FILES = Path.of("src/main/resources/school");
    private static final SignalCatalog MEASURED = SignalCatalog.standard();

    @Test void everyFileCanBeRead() {
        assertEquals(List.of(), SchoolFiles.bundled().problems());
    }

    @Test void nothingContradictsAnything() {
        List<String> wrong = new ArrayList<>(), open = new ArrayList<>();
        for (SchoolContentCheck.Problem problem : new SchoolContentCheck(SchoolFiles.bundled().content(), SchoolFilesTest::window,
                SchoolFilesTest::indicator, id -> MEASURED.subject(id).isPresent()).problems()) {
            (problem.open() ? open : wrong).add(problem.toString());
        }
        if (!open.isEmpty()) System.out.println("Noch nicht geschrieben (" + open.size() + "):\n  " + String.join("\n  ", open));
        assertEquals("", String.join("\n", wrong));
        if (COMPLETE) assertEquals("", String.join("\n", open));
    }

    /** The chart's lists and menus explain by these names; one that nobody explains would open an empty search. */
    @Test void everyPatternAndIndicatorOfTheChartIsExplained() {
        SchoolLibrary library = SchoolFiles.bundled().content().library();
        List<String> unknown = new ArrayList<>();
        for (PatternKind kind : PatternKind.values()) if (library.term(kind.label()).isEmpty()) unknown.add(kind.label());
        for (IndicatorType type : IndicatorType.values()) if (library.term(type.label()).isEmpty()) unknown.add(type.label());
        assertEquals(List.of(), unknown, "names that belong into \"also\" of a term");
    }

    /** A folder inside the program's jar cannot be listed, so what is not named in an index is not there for the program. */
    @Test void everyFileInTheFoldersIsListed() throws IOException {
        for (String folder : List.of("terms", "howto", "pictures")) {
            assertEquals(new TreeSet<>(names(FILES.resolve(folder))), new TreeSet<>(index(folder)), "school/" + folder + "/index.json");
        }
        TreeSet<String> lessons = new TreeSet<>();
        try (Stream<Path> all = Files.walk(FILES.resolve("lessons"))) {
            all.filter(path -> path.toString().endsWith(".json") && !path.endsWith("index.json"))
                    .forEach(path -> lessons.add(FILES.resolve("lessons").relativize(path).toString().replace('\\', '/').replace(".json", "")));
        }
        TreeSet<String> taught = new TreeSet<>();
        SchoolFiles.bundled().content().courses().forEach(course -> taught.addAll(course.lessons()));
        assertEquals(lessons, taught, "lessons on disk and in courses.json");
    }

    @Test void everyPictureIsDrawnWholly() {
        for (String name : SchoolFiles.bundled().content().pictures()) {
            SvgReader.Drawing drawing = SvgReader.read(SchoolFiles.picture(name), BoardElement.Author.ADVISOR, false);
            assertEquals(List.of(), drawing.left(), name + ": das kann das Programm nicht zeichnen");
            assertTrue(drawing.width() > 0 && drawing.height() > 0, name + " braucht eine viewBox");
            assertFalse(drawing.elements().isEmpty(), name + " ist leer");
        }
    }

    @Test void aMistakeIsNamedWithItsPlace() {
        Map<String, String> files = Map.of(
                "courses.json", "[{\"id\":\"a\",\"title\":\"A\",\"for\":\"Alle.\",\"lessons\":[\"a/eins\",\"a/fehlt\",\"a/zwei\",\"a/drei\"]}]",
                "lessons/a/eins.json", lesson("a/eins", "{\"say\":\"Hallo.\",\"doo\":[]}"),
                "lessons/a/zwei.json", lesson("a/zwei", "{\"say\":\"Hallo.\",\"do\":[{\"point\":{\"window\":\"chart\"}}]}"),
                "lessons/a/drei.json", lesson("a/drei", "{\"say\":\"Hallo.\",\"do\":[{\"search\":{\"by\":\"wkn\"}}]}"),
                "terms/index.json", "[\"t.json\"]",
                "terms/t.json", "[{\"term\":\"Omega\",\"short\":\"Hebel.\",\"example\":\"8.\"},{\"term\":\"Delta\"}]");
        SchoolFiles.Loaded loaded = new SchoolFiles(path -> files.containsKey(path)
                ? new ByteArrayInputStream(files.get(path).getBytes(StandardCharsets.UTF_8)) : null).load();
        assertEquals(List.of("lessons/a/eins.json, Schritt 1: Das Feld „doo“ kennt die Schule nicht.",
                "lessons/a/fehlt.json: Diese Datei gibt es nicht.",
                "lessons/a/zwei.json, Schritt 1, do, point: „target“ fehlt.",
                "lessons/a/drei.json, Schritt 1, do, search: Gesucht wird entweder nach „instrument“ oder nach „text“.",
                "terms/t.json, Eintrag 2: „short“ fehlt."), loaded.problems());
        assertEquals(1, loaded.content().terms().size(), "the entry beside the broken one is there");
    }

    @Test void readsEveryKindOfStep() {
        Map<String, String> files = Map.of("courses.json", "[{\"id\":\"a\",\"title\":\"A\",\"for\":\"Alle.\",\"lessons\":[\"a/eins\"]}]",
                "lessons/a/eins.json", lesson("a/eins", """
                        {"say":"Schau.","do":[{"open":{"window":"chart","instrument":"us-aktie"}},{"draw":{"what":"trendlinie"}},
                          {"indicator":{"name":"rsi","show":false}},{"select":{"window":"warrants","row":"1"}},{"close":{"window":"chart"}},
                          {"search":{"instrument":"aktie","by":"wkn"}},{"search":{"text":"Kalender"}}],
                          "picture":"bild.svg"},
                        {"task":"Mach es.","until":{"practiceOrder":{"side":"kauf","type":"stop-limit"}},"hint":"So."},
                        {"task":"Bestätige."},
                        {"ask":"Was?","choices":["Dies","Das"],"right":1,"because":["Nein.","Ja."]},
                        {"replay":"stopp-setzen","cases":5},
                        {"replay":"ausbruch"}
                        """));
        SchoolFiles.Loaded loaded = new SchoolFiles(path -> files.containsKey(path)
                ? new ByteArrayInputStream(files.get(path).getBytes(StandardCharsets.UTF_8)) : null).load();
        assertEquals(List.of(), loaded.problems());
        SchoolLibrary library = loaded.content().library();
        List<LessonStep> steps = library.lesson("a/eins").orElseThrow().steps();
        assertEquals(6, steps.size());
        List<Act> acts = ((LessonStep.Say) steps.get(0)).acts();
        assertEquals(7, acts.size());
        assertEquals(List.of(new Act.Search(Act.Example.SHARE, Act.By.WKN, ""), new Act.Search(null, Act.By.NAME, "Kalender")), acts.subList(5, 7));
        assertEquals(1, ((LessonStep.Question) steps.get(3)).right());
        assertEquals(5, ((LessonStep.Replay) steps.get(4)).cases());
        assertEquals(LessonStep.Replay.USUAL_CASES, ((LessonStep.Replay) steps.get(5)).cases());
        assertEquals("handel", library.lesson("a/eins").orElseThrow().advisor(), "the usual advisor");
    }

    private static String lesson(String id, String steps) {
        return "{\"id\":\"" + id + "\",\"title\":\"T\",\"minutes\":3,\"opening\":\"Los.\",\"steps\":[" + steps
                + "],\"remember\":\"Merken.\",\"asOf\":\"2026-12-30\"}";
    }

    private static boolean window(String id) {
        return PanelKind.parse(id).filter(kind -> kind.id().equals(id)).isPresent();
    }

    private static boolean indicator(String name) {
        for (IndicatorType type : IndicatorType.values()) if (type.id().equals(name)) return true;
        return false;
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(path -> path.getFileName().toString()).filter(name -> !name.equals("index.json")).toList();
        }
    }

    private static List<String> index(String folder) throws IOException {
        List<String> names = new ArrayList<>();
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(FILES.resolve(folder).resolve("index.json").toFile())
                .forEach(name -> names.add(name.asText()));
        return names;
    }
}
