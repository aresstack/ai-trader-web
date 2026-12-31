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
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchoolContentCheckTest {
    @Test void aCleanLessonHasNoProblem() {
        assertEquals(List.of(), problems(lesson(List.of(
                new LessonStep.Say("Ich öffne den Chart.", List.of(new Act.Open("chart", null)), ""),
                new LessonStep.Task("Schalte das Volumen ein.", new Goal.IndicatorShown("volume"), "Oben rechts im Chart.", List.of()))),
                List.of(term("Volumen"))));
    }

    @Test void saysWhatIsWrongAndInWhichStep() {
        List<String> found = problems(lesson(List.of(
                new LessonStep.Say("Der Kurs steigt um 5 %.", List.of(new Act.Open("gibtsnicht", null)), "fehlt.svg"),
                new LessonStep.Task("Schalte ihn ein.", new Goal.IndicatorShown("quatsch"), "", List.of()),
                new LessonStep.Say("Eins. Zwei. Drei.", List.of(), ""))), List.of(term("Volumen")));
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 1: Das wird vorgelesen, darin steht „%“ statt „Prozent“."), found.toString());
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 1: Eine Fensterart „gibtsnicht“ gibt es nicht."), found.toString());
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 1: Das Bild „fehlt.svg“ gibt es nicht unter pictures/."), found.toString());
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 2: Einen Indikator „quatsch“ kennt der Chart nicht."), found.toString());
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 2: Zu einer Aufgabe mit „until“ gehört ein „hint“."), found.toString());
        assertTrue(found.contains("lessons/chart/probe.json, Schritt 3: Das sind 3 Sätze am Stück, höchstens 2; teil den Schritt."), found.toString());
    }

    @Test void inTheMainWindowAnAdvisorPointsAndSearches() {
        List<String> found = problems(lesson(List.of(
                new LessonStep.Say("Hier oben.", List.of(new Act.Point(Act.MAIN, "Menü", ""), new Act.Search(Act.Example.SHARE, Act.By.NAME, "")), ""),
                new LessonStep.Say("Und hier.", List.of(new Act.Put(Act.MAIN, "Perspektive", "Handel")), ""))), List.of(term("Volumen")));
        assertEquals(List.of("lessons/chart/probe.json, Schritt 2: Im Hauptfenster kann ein Berater nur zeigen und suchen."), found);
        assertThrows(IllegalArgumentException.class, () -> new Act.Search(null, Act.By.NAME, " "), "nothing to type");
        assertThrows(IllegalArgumentException.class, () -> new Act.Search(Act.Example.INDEX, Act.By.NAME, "Kalender"), "two things at once");
    }

    @Test void whatIsNotWrittenYetIsOpenNotWrong() {
        Lesson lesson = new Lesson("chart/probe", "Probe", 3, "handel", List.of("chart/spaeter"), "Es geht los.",
                List.of(new LessonStep.Say("Hallo.", List.of(), "")), "Merk es dir.", List.of(), List.of("Omega"), List.of(), LocalDate.of(2026, 12, 30));
        List<SchoolContentCheck.Problem> found = check(lesson, List.of());
        assertEquals(2, found.size(), found.toString());
        assertTrue(found.stream().allMatch(SchoolContentCheck.Problem::open));
    }

    @Test void aTermIsExplainedOnce() {
        GlossaryTerm spread = new GlossaryTerm("Spread", List.of("Spanne"), "Der Abstand.", "Ein Beispiel.", "", null, List.of(), "", List.of(), null);
        GlossaryTerm span = new GlossaryTerm("spanne", List.of(), "Der Abstand.", "Ein Beispiel.", "", null, List.of(), "", List.of(), null);
        List<String> found = problems(lesson(List.of(new LessonStep.Say("Hallo.", List.of(), ""))), List.of(term("Volumen"), spread, span));
        assertEquals(List.of("terms, „spanne“: Der Name „spanne“ steht schon bei „Spread“."), found);
    }

    @Test void onlyMeasuredSignalsBelongToATerm() {
        GlossaryTerm hammer = new GlossaryTerm("Hammer", List.of(), "Eine Kerze.", "Ein Beispiel.", "", null, null, List.of("pattern/hammer", "pattern/amboss"),
                List.of(), "", List.of(), null);
        assertEquals(List.of("terms, „Hammer“, evidence: Ein gemessenes Signal „pattern/amboss“ gibt es nicht."),
                problems(lesson(List.of(new LessonStep.Say("Hallo.", List.of(), ""))), List.of(term("Volumen"), hammer)));
    }

    @Test void anInstructionOnlyShows() {
        HowTo howTo = new HowTo("probe", "Wie geht das?", List.of(), "chart", "So geht das.",
                List.of(new LessonStep.Task("Mach es selbst.", null, "", List.of())), "");
        SchoolContent content = new SchoolContent(List.of(), List.of(), List.of(), List.of(howTo),
                List.of(new WindowHelp("chart", "Zeigt Kurse.", List.of("probe"), "", List.of())), Set.of(), List.of());
        assertEquals(List.of("howto, „probe“, Schritt 1: Eine Anleitung zeigt nur; Aufgaben gehören in eine Lektion."),
                new SchoolContentCheck(content, "chart"::equals, "volume"::equals, "pattern/hammer"::equals).problems().stream().map(Object::toString).toList());
    }

    @Test void aLessonStandsInOneCourse() {
        SchoolContent content = new SchoolContent(List.of(new Course("chart", "Chart", "Für alle.", List.of("chart/probe", "usa/andere", "chart/probe"))),
                List.of(), List.of(), List.of(), List.of(), Set.of(), List.of());
        List<String> found = new SchoolContentCheck(content, "chart"::equals, "volume"::equals, "pattern/hammer"::equals).problems().stream().map(Object::toString).toList();
        assertTrue(found.contains("courses.json, Kurs chart: Die Lektion „usa/andere“ gehört nicht zu diesem Kurs."), found.toString());
        assertTrue(found.contains("courses.json, Kurs chart: Die Lektion „chart/probe“ steht zweimal in den Kursen."), found.toString());
        assertFalse(found.isEmpty());
    }

    @Test void anAnswerOfTheFirstVisitLeadsToCoursesThatExist() {
        SchoolContent content = new SchoolContent(List.of(new Course("chart", "Chart", "Für alle.", List.of())), List.of(), List.of(), List.of(),
                List.of(), Set.of(), List.of(
                new PathQuestion(PathQuestion.About.GOAL, "Was willst du zuerst?", List.of(new PathQuestion.Choice("Charts", List.of(), List.of("chart")),
                        new PathQuestion.Choice("Angeln", List.of(), List.of("angeln")))),
                new PathQuestion(PathQuestion.About.EXPERIENCE, "Wie viel weißt du?", List.of(new PathQuestion.Choice("Wenig", List.of("BEGINNER"), List.of()),
                        new PathQuestion.Choice("Viel", List.of("GURU"), List.of())))));
        assertEquals(List.of("path.json, Frage 1: Einen Kurs „angeln“ gibt es nicht.",
                "path.json, Frage 2: „means“ kennt „GURU“ nicht. Zur Wahl: BEGINNER, EXPERT, SOME."),
                new SchoolContentCheck(content, "chart"::equals, "volume"::equals, "pattern/hammer"::equals).problems().stream().map(Object::toString).toList());
    }

    private static Lesson lesson(List<LessonStep> steps) {
        return new Lesson("chart/probe", "Probe", 3, "handel", List.of(), "Es geht um den Chart.", steps, "Merk es dir.", List.of(),
                List.of("Volumen"), List.of(), LocalDate.of(2026, 12, 30));
    }

    private static GlossaryTerm term(String name) {
        return new GlossaryTerm(name, List.of(), "Eine Erklärung.", "Ein Beispiel.", "", null, List.of(), "", List.of(), null);
    }

    private static List<String> problems(Lesson lesson, List<GlossaryTerm> terms) {
        return check(lesson, terms).stream().map(Object::toString).toList();
    }

    private static List<SchoolContentCheck.Problem> check(Lesson lesson, List<GlossaryTerm> terms) {
        SchoolContent content = new SchoolContent(List.of(new Course("chart", "Chart", "Für alle.", List.of(lesson.id()))), List.of(lesson), terms,
                List.of(), List.of(), Set.of(), List.of());
        return new SchoolContentCheck(content, "chart"::equals, "volume"::equals, "pattern/hammer"::equals).problems();
    }
}
