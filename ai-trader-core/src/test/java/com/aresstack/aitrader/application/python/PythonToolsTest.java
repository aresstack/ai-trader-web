package com.aresstack.aitrader.application.python;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PythonToolsTest {
    private final FakeRoom room = new FakeRoom();
    private final Calculations calculations = new Calculations(room, new CalculationStore() {
        @Override public List<Calculation> load() {
            return List.of();
        }

        @Override public void save(Calculation calculation) {
        }

        @Override public void delete(int number) {
        }
    }, Clock.systemDefaultZone(), () -> PythonLook.DARK);
    private final DeskToolbox toolbox = new DeskToolbox();
    private final List<String> order = new ArrayList<>();

    @BeforeEach void register() {
        room.during = () -> order.add("run");
        PythonTools.register(toolbox, calculations, () -> order.add("window"));
    }

    private String call(String tool, Map<String, Object> arguments) {
        return ((DeskToolResult.Text) assertAnswers(tool, arguments)).text();
    }

    private DeskToolResult assertAnswers(String tool, Map<String, Object> arguments) {
        try {
            return toolbox.tools().stream().filter(one -> one.name().equals(tool)).findFirst().orElseThrow().handler().call(arguments);
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Test void aScriptRunsInFrontOfTheUserAndComesBackInWords() {
        room.answers.add(FakeRoom.ok(new PythonReport.Text("Stark verbunden\n"),
                new PythonReport.Table("Rendite", List.of(new PythonReport.Column("", PythonReport.Kind.TEXT, 0), new PythonReport.Column("Rendite %", PythonReport.Kind.NUMBER, 2),
                        new PythonReport.Column("Fälle", PythonReport.Kind.NUMBER, 0), new PythonReport.Column("gut", PythonReport.Kind.FLAG, 0)),
                        List.of(List.of("SAP", 12.345, 250, true), row("Siemens", null, 249, false)), 1, 0, 0),
                new PythonReport.Picture("Verlauf", "Verlauf\n  SAP: 250 Punkte", new byte[1])));
        String text = call("python_run", Map.of("title", "Wer läuft?", "code", "```python\ndesk.now()\n```"));
        assertEquals(List.of("window", "run"), order);
        assertEquals("desk.now()", room.last.code(), "without the fence of a chat");
        assertEquals("""
                Auswertung 1 „Wer läuft?“ ist fertig (1,3 Sekunden). Der Nutzer sieht sie im Fenster Forschungslabor.

                Stark verbunden

                [Tabelle „Rendite“, 2 Zeilen]
                 | Rendite % | Fälle | gut
                SAP | 12,35 | 250 | ja
                Siemens | – | 249 | nein

                [Diagramm „Verlauf“]
                Verlauf
                  SAP: 250 Punkte""", text);
        assertEquals(PythonTools.ADVISOR, calculations.list().get(0).by());
    }

    @Test void aFrequentQuestionNeedsNoScript() {
        room.answers.add(FakeRoom.ok(new PythonReport.Text("Fällt der Kurs von SAP um mindestens 15 %, ist üblicherweise nach 22 % Schluss.")));
        String text = call("python_question", Map.of("question", "setbacks", "name", "SAP"));
        assertEquals(List.of("window", "run"), order);
        assertTrue(room.last.code().contains("\nwert = \"SAP\"\n"), room.last.code());
        assertTrue(text.startsWith("Auswertung 1 „SAP: Wie tief fällt der Kurs, bevor er dreht?“ ist fertig") && text.endsWith("nach 22 % Schluss."), text);
        assertEquals(PythonTools.ADVISOR, calculations.list().getFirst().by());

        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> call("python_question", Map.of("question", "trend", "name", "SAP")));
        assertTrue(unknown.getMessage().startsWith("Eine fertige Rechnung „trend“ gibt es nicht. Es gibt: setbacks, moves, "), unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> call("python_question", Map.of("question", "setbacks", "name", " ")));
        String offered = toolbox.find("python_question").orElseThrow().description();
        for (ReadyQuestion question : ReadyQuestion.values()) assertTrue(offered.contains(question.id() + " (" + question.text() + ")"), offered);
    }

    @Test void missingDataAreNoMistakeOfTheScript() {
        room.answers.add(FakeRoom.failed("Zu Neuling AG sind keine früheren Quartalsberichte bekannt."));
        String text = call("python_question", Map.of("question", "earnings", "name", "Neuling AG"));
        assertTrue(text.contains("bekam nicht die Daten, die sie braucht") && !text.contains("Verbessere das Skript"), text);
        assertTrue(text.endsWith("Zu Neuling AG sind keine früheren Quartalsberichte bekannt."), text);
    }

    @Test void aMistakeComesBackWithItsLine() {
        room.answers.add(FakeRoom.failed("NameError: name 'x' is not defined", "Zeile 3: x + 1"));
        String text = call("python_run", Map.of("title", "Versuch", "code", "x + 1"));
        assertTrue(text.contains("brach mit einem Fehler ab") && text.endsWith("NameError: name 'x' is not defined\nZeile 3: x + 1"), text);
        assertThrows(IllegalArgumentException.class, () -> call("python_run", Map.of("title", "Leer", "code", " ")));
        room.answers.add(FakeRoom.ok());
        assertTrue(call("python_run", Map.of("title", "Stumm", "code", "x = 1")).contains("hat nichts gezeigt"));
        room.answers.add(PythonReport.broken("Edge ist nicht installiert."));
        assertTrue(call("python_run", Map.of("title", "Ohne Browser", "code", "1")).contains("konnte nicht laufen: Edge ist nicht installiert."));
    }

    @Test void aLongAnswerStaysWithinWhatAModelTakes() {
        List<PythonReport.Column> columns = IntStream.range(0, 40).mapToObj(index -> new PythonReport.Column("Spalte " + index, PythonReport.Kind.NUMBER, 2)).toList();
        List<List<Object>> rows = IntStream.range(0, 1_000).mapToObj(row -> IntStream.range(0, 40).mapToObj(column -> (Object) (row + 0.5)).toList()).toList();
        PythonReport.Table wide = new PythonReport.Table("Alles", columns, rows, 0, 9_000, 3);
        room.answers.add(FakeRoom.ok(wide, new PythonReport.Text("x".repeat(30_000)), wide));
        String text = call("python_run", Map.of("title", "Viel", "code", "1"));
        assertTrue(text.length() < 12_000, text.length() + " characters");
        assertTrue(text.contains("[Tabelle „Alles“, 10000 Zeilen]") && text.contains("29 weitere Spalten") && text.contains("\n999,50 |"), text.substring(0, 2_000));
        assertTrue(text.contains("Hier gekürzt, 1 weiteres Teil fehlt"), text.substring(text.length() - 400));
    }

    @Test void resultsCanBeTalkedAboutAgain() {
        assertEquals("Im Forschungslabor steht noch nichts.", call("python_results", Map.of()));
        room.answers.add(FakeRoom.ok(new PythonReport.Text("42")));
        call("python_run", Map.of("title", "Antwort", "code", "print(42)"));
        calculations.run("Eigene", "1", "");
        String list = call("python_results", Map.of());
        assertTrue(list.contains("· Eigene (vom Nutzer)") && list.contains("· Antwort"), list);
        String one = call("python_results", Map.of("number", 1.0));
        assertTrue(one.startsWith("Das Skript:\nprint(42)\n") && one.endsWith("42"), one);
        assertThrows(IllegalArgumentException.class, () -> call("python_results", Map.of("number", 9)));
        assertEquals(one, call("python_results", Map.of("number", "1")), "some models write numbers as texts");
        assertThrows(IllegalArgumentException.class, () -> call("python_results", Map.of("number", "die letzte")));
    }

    @Test void theGuideFitsIntoOneAnswer() {
        String guide = call("python_help", Map.of());
        assertTrue(guide.length() < 11_700, guide.length() + " characters, and a model gets 12000 of an answer: shorten something");
        assertTrue(guide.contains("desk.closes("), guide);
        assertEquals(1, room.warmed, "whoever reads the guide is about to calculate");
        assertFalse(guide.contains("\r"));
    }

    private static List<Object> row(Object... cells) {
        List<Object> row = new ArrayList<>();
        Collections.addAll(row, cells);
        return row;
    }
}
