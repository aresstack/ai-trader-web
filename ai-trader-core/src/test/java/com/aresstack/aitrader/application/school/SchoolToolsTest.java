package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchoolToolsTest {
    private final Lesson warrant = lesson("derivate/optionsschein-auswaehlen", "Den richtigen Optionsschein finden", "Fünf Fragen entscheiden.");
    private final Lesson candles = lesson("chart/kerzen", "Was eine Kerze erzählt", "Vier Kurse in einem Bild.");
    private final HowTo howTo = new HowTo("optionsschein-finden", "Wie finde ich einen passenden Optionsschein?", List.of("Schein auswählen"), "warrants",
            "Öffne die Suche für Optionsscheine.", List.of(new LessonStep.Say("Hier.", List.of(new Act.Open("warrants", null)), "")), warrant.id());
    private final GlossaryTerm omega = new GlossaryTerm("Omega", List.of("Hebel"), "Um wie viel Prozent sich der Schein bewegt.", "Bei Omega 5 sind es 5 Prozent.",
            "", null, List.of("Delta"), warrant.id(), List.of(), null);
    private final GlossaryTerm hammer = new GlossaryTerm("Hammer", List.of(), "Eine Kerze mit langem Docht nach unten.", "Tief 45, Schluss 49.", "", null, null,
            List.of("pattern/hammer"), List.of(), "", List.of(), null);
    private final Schooling schooling = new Schooling(new SchoolContent(
            List.of(new Course("chart", "Charts lesen", "Für alle.", List.of(candles.id())), new Course("derivate", "Derivate", "Für alle mit Scheinen.", List.of(warrant.id()))),
            List.of(candles, warrant), List.of(omega, hammer), List.of(howTo), List.of(), Set.of(), List.of()), SchoolMemory.passing(), new TraderProfiles(new TraderProfiles.Store() {
        @Override public Optional<TraderProfile> load() {
            return Optional.empty();
        }

        @Override public void save(TraderProfile profile) {
        }
    }, Runnable::run), Clock.systemUTC());
    private final List<String> done = new ArrayList<>();
    private String running;
    private final SchoolStage stage = new SchoolStage() {
        @Override public void lesson(Lesson lesson) {
            done.add("lesson " + lesson.id());
            running = "Lektion " + lesson.id() + " der Trading-Schule, läuft bei Schritt 1 von 9.";
        }

        @Override public void howTo(HowTo howTo) {
            done.add("howTo " + howTo.id());
        }

        @Override public void term(GlossaryTerm term) {
            done.add("term " + term.term());
        }

        @Override public void steer(Steer how) {
            done.add(how.name());
            if (how == Steer.END) running = null;
        }

        @Override public Optional<String> running() {
            return Optional.ofNullable(running);
        }
    };
    private final DeskToolbox toolbox = new DeskToolbox();
    private Evidence evidence = Evidence.none();

    SchoolToolsTest() {
        SchoolTools.register(toolbox, () -> schooling, () -> evidence, () -> stage);
    }

    @Test void whoAsksHowToChooseAWarrantIsOfferedTheLesson() throws Exception {
        String offered = call("school_list", Map.of("about", "Wie wähle ich einen Optionsschein aus?"));
        assertTrue(offered.startsWith("Lektionen, die passendste zuerst"), offered);
        assertTrue(offered.contains("derivate/optionsschein-auswaehlen: Den richtigen Optionsschein finden (3 Minuten). Fünf Fragen entscheiden."), offered);
        assertTrue(offered.contains("optionsschein-finden: Wie finde ich einen passenden Optionsschein?"), offered);
        assertFalse(offered.contains("kerzen"), offered);

        String begun = call("school_start", Map.of("lesson", "derivate/optionsschein-auswaehlen"));
        assertEquals(List.of("lesson derivate/optionsschein-auswaehlen"), done);
        assertTrue(begun.contains("Ab jetzt erklärt die Schule selbst"), begun);
    }

    @Test void everythingWithTheUsersStandAndWhatComesNext() throws Exception {
        schooling.finished(candles);
        String all = call("school_list", Map.of());
        assertTrue(all.startsWith("Als Nächstes passt für den Nutzer: derivate/optionsschein-auswaehlen"), all);
        assertTrue(all.contains("chart/kerzen: Was eine Kerze erzählt (3 Minuten, schon gemacht)"), all);
        call("school_start", Map.of());
        assertEquals(List.of("lesson derivate/optionsschein-auswaehlen"), done);
    }

    @Test void aLessonThatIsNotThereIsAnsweredWithTheOnesThatAreClose() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> call("school_start", Map.of("lesson", "Optionsschein finden")));
        assertTrue(unknown.getMessage().contains("Meinst du eine davon? derivate/optionsschein-auswaehlen"), unknown.getMessage());
        assertEquals(List.of(), done);
    }

    @Test void theLessonThatRunsIsSteered() throws Exception {
        assertEquals("Gerade läuft keine Lektion.", call("school_control", Map.of("action", "weiter")));
        assertEquals(List.of(), done);
        call("school_start", Map.of("lesson", "chart/kerzen"));
        assertTrue(call("school_control", Map.of()).contains("Schritt 1 von 9"));
        call("school_control", Map.of("action", "fortsetzen"));
        IllegalArgumentException wrong = assertThrows(IllegalArgumentException.class, () -> call("school_control", Map.of("action", "schneller")));
        assertTrue(wrong.getMessage().contains("weiter, zurück, anhalten, fortsetzen, hilfe, beenden"), wrong.getMessage());
        assertTrue(call("school_control", Map.of("action", "beenden")).contains("wie vorher"));
        assertEquals(List.of("lesson chart/kerzen", "RESUME", "END"), done);
    }

    @Test void termsAndInstructionsAreReadAndShown() throws Exception {
        String term = call("school_term", Map.of("term", "Hebel"));
        assertTrue(term.startsWith("Omega (auch: Hebel)\nUm wie viel Prozent"), term);
        assertTrue(term.contains("Lektion dazu: derivate/optionsschein-auswaehlen"), term);
        assertTrue(call("school_term", Map.of("term", "Omega", "show", true)).contains("keine eigene Stelle"));
        assertThrows(IllegalArgumentException.class, () -> call("school_term", Map.of("term", "Quastenflosser")));
        assertEquals(List.of(), done);

        String howTo = call("school_howto", Map.of("question", "Wie finde ich einen Optionsschein?", "show", "true"));
        assertTrue(howTo.contains("Öffne die Suche für Optionsscheine."), howTo);
        assertEquals(List.of("howTo optionsschein-finden"), done);

        String close = call("school_howto", Map.of("question", "Wie finde ich einen Optionsschein auf Quastenflosser?"));
        assertTrue(close.contains("Öffne die Suche für Optionsscheine.") && close.contains("davon steht nichts darin: quastenflosser."), close);
        assertFalse(howTo.contains("davon steht nichts darin"), howTo);
        assertTrue(call("school_howto", Map.of("question", "Was ist ein Quastenflosser?")).startsWith("Dazu gibt es keine Anleitung."));
    }

    @Test void howOftenAPatternWasRightIsSaidWithItsTerm() throws Exception {
        assertFalse(call("school_term", Map.of("term", "Omega")).contains("Gemessen"));
        String before = call("school_term", Map.of("term", "Hammer"));
        assertTrue(before.contains("Gemessen, pattern/hammer: noch keine Zahlen."), before);

        EvidenceSubject subject = new EvidenceSubject("pattern/hammer", EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER, "Langer Docht nach unten.");
        evidence = mock(subject, new EvidenceReport(subject, Situation.ANY, 40, LocalDate.of(2017, 3, 1), LocalDate.of(2023, 11, 1), LocalDate.of(2026, 12, 29), 0.7,
                List.of(new Outcome(10, 214, 180, 1.1, 0.8, 54, 0.6, 52, -0.1, 1.1, 0.5, 70, 0.4, Verdict.NO_DIFFERENCE))));
        String after = call("school_term", Map.of("term", "Hammer"));
        assertTrue(after.contains("Gemessen, Hammer: In 214 Fällen nach zehn Handelstagen im Mittel +1,1 % (sonst +0,6 %), in 54 % höher (sonst 52 %). "
                + "Kein messbarer Vorteil. (alle gemessenen Aktien, 40 Werte, 03/2017 bis 12/2026) [pattern/hammer]"), after);
        assertTrue(after.contains("evidence_ask"), after);
    }

    private static Evidence mock(EvidenceSubject subject, EvidenceReport report) {
        Evidence none = Evidence.none();
        return new Evidence() {
            @Override public List<EvidenceSubject> subjects() {
                return List.of(subject);
            }

            @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
                return subjectId.equals(subject.id()) && situation.equals(report.situation()) ? Optional.of(report) : Optional.empty();
            }

            @Override public Situation situation(String isin) {
                return Situation.ANY;
            }

            @Override public List<SignalDay> signals(String isin, int tradingDays) {
                return List.of();
            }

            @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
                return List.of();
            }

            @Override public EvidenceStatus status() {
                return none.status();
            }

            @Override public Subscription observe(Runnable changed) {
                return none.observe(changed);
            }
        };
    }

    private String call(String tool, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
    }

    private static Lesson lesson(String id, String title, String opening) {
        return new Lesson(id, title, 3, "handel", List.of(), opening, List.of(new LessonStep.Say("So.", List.of(), "")), "Merk dir das.",
                List.of(), List.of(), List.of(), LocalDate.of(2026, 12, 30));
    }
}
