package demo.ui.fx.present;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The steps a model writes, and what it is told when it got one wrong. */
class StepScriptTest {
    private static List<Step> read(Object steps) {
        return StepScript.read("Titel", steps).steps();
    }

    @Test
    void aStepBecomesASentenceAndItsMoves() {
        List<Step> steps = read(List.of(
                Map.of("say", "Der Chart.", "window", "chart", "instrument", "Demo Bank AG"),
                Map.of("say", "Ein Jahr.", "set", "Zeitraum", "value", "1 Jahr"),
                Map.of("say", "Such.", "window", "warrants", "press", "Suchen", "table", "Treffer", "select", 2.0),
                Map.of("say", "Schau.", "point", "Zeile 2 > Omega"),
                Map.of("say", "Eine Linie.", "window", "chart", "tool", "chart_draw", "arguments", "{\"price\":12.5,\"note\":null}")));
        assertEquals(List.of(Move.open("chart", "Demo Bank AG")), steps.get(0).moves());
        assertEquals(List.of(Move.open("chart"), Move.set("chart", "Zeitraum", "1 Jahr")), steps.get(1).moves());
        assertEquals(List.of(Move.open("warrants"), Move.press("warrants", "Suchen"), Move.select("warrants", "2", "Treffer")), steps.get(2).moves());
        assertEquals(List.of(Move.open("warrants"), Move.point("warrants", "Zeile 2 > Omega")), steps.get(3).moves());
        assertEquals(List.of(Move.open("chart"), Move.tool("chart_draw", Map.of("price", 12.5))), steps.get(4).moves());
        assertTrue(steps.stream().allMatch(step -> step.until() instanceof Until.Said));
    }

    @Test
    void whatTheUserDoesIsFramedAndWaitedFor() {
        List<Step> steps = read(List.of(
                Map.of("say", "Öffne die Scheine.", "window", "warrants", "user", true),
                Map.of("say", "Stell um.", "set", "Restlaufzeit", "value", "6 Monate", "user", true),
                Map.of("say", "Such.", "press", "Suchen", "user", true),
                Map.of("say", "Nimm den ersten.", "select", "1", "user", true),
                Map.of("say", "Nimm den Call.", "select", "Call", "user", true),
                Map.of("say", "Sieh ihn dir an.", "user", true)));
        assertEquals(List.of(), steps.get(0).moves());
        assertEquals(Until.opened("warrants"), steps.get(0).until());
        assertEquals(List.of(Move.open("warrants"), Move.point("warrants", "Restlaufzeit")), steps.get(1).moves());
        assertEquals(Until.stands("warrants", "Restlaufzeit", "6 Monate"), steps.get(1).until());
        assertEquals(Until.pressed("warrants", "Suchen"), steps.get(2).until());
        assertEquals(Until.selected("warrants", ""), steps.get(3).until());
        assertEquals(Until.selected("warrants", "Call"), steps.get(4).until());
        assertEquals(Until.click(), steps.get(5).until());
    }

    @Test
    void theSameAsJsonText() {
        assertEquals(read(List.of(Map.of("say", "Hier.", "window", "news", "point", "Suche"))),
                read("[{\"say\":\"Hier.\",\"window\":\"news\",\"point\":\"Suche\",\"table\":null}]"));
    }

    @Test
    void theNamesOfTheOtherViewToolsAreUnderstoodToo() {
        assertEquals(read(List.of(Map.of("say", "Stell um.", "window", "chart", "set", "Zeitraum", "value", "1 Jahr"), Map.of("say", "Hier.", "point", "Suche"))),
                read(List.of(Map.of("say", "Stell um.", "panel", "chart", "setting", "Zeitraum", "value", "1 Jahr"), Map.of("say", "Hier.", "target", "Suche"))));
        assertEquals(read(List.of(Map.of("say", "Such.", "window", "warrants", "press", "Suchen", "select", "2"))),
                read(List.of(Map.of("say", "Such.", "panel", "warrants", "button", "Suchen", "row", 2))));
    }

    @Test
    void aMistakeIsExplainedWithItsStep() {
        assertEquals("Schritt 2: say fehlt.", wrong(List.of(Map.of("say", "Eins."), Map.of("window", "chart"))));
        assertEquals("Schritt 1: window fehlt.", wrong(List.of(Map.of("say", "Hier.", "point", "Suche"))));
        assertEquals("Schritt 1: Zu set fehlt value.", wrong(List.of(Map.of("say", "Hier.", "window", "chart", "set", "Zeitraum"))));
        assertTrue(wrong(List.of(Map.of("say", "Hier.", "colour", "rot"))).startsWith("Schritt 1: Das Feld colour gibt es nicht. Es gibt: say, window"));
        assertTrue(wrong("alles klar").startsWith("steps ist keine Liste"));
        assertTrue(wrong(List.of()).startsWith("steps ist leer"));
        assertTrue(wrong(null).startsWith("steps muss eine Liste"));
        assertEquals("Schritt 1: arguments ist kein JSON-Objekt.", wrong(List.of(Map.of("say", "Hier.", "tool", "chart_draw", "arguments", "12"))));
    }

    private static String wrong(Object steps) {
        return assertThrows(IllegalArgumentException.class, () -> read(steps)).getMessage();
    }
}
