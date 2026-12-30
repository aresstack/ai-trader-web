package com.aresstack.aitrader.application.python;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What an advisor is told about a result the user asks about. */
class CalculationTextTest {
    private static final PythonReport.Text ANSWER = new PythonReport.Text("Nach 14 % ist üblicherweise Schluss.\n"), MORE = new PythonReport.Text("Gezählt sind 12 Fälle.\n");
    private static final PythonReport.Picture CHART = new PythonReport.Picture("SAP: Rückgänge", "  Kurs: 250 Punkte, erster 100, letzter 120", new byte[0]);

    private static Calculation calculation(PythonReport.End end, String error, List<String> place, PythonReport.Part... parts) {
        return new Calculation(7, "SAP: Wie tief fällt der Kurs?", "code", "", Instant.EPOCH, new PythonReport(end, error, place, List.of(parts), List.of(), List.of(), 1, false));
    }

    @Test void namesTheResultAndItsAnswer() {
        Calculation calculation = calculation(PythonReport.End.OK, "", List.of(), ANSWER, CHART, MORE);
        String whole = CalculationText.asked(calculation, null);
        assertTrue(whole.startsWith("Auswertung 7 im Fenster Forschungslabor, gerechnet am ") && whole.contains(": SAP: Wie tief fällt der Kurs?\n\nNach 14 % ist üblicherweise Schluss.\n\n"), whole);
        assertTrue(whole.endsWith("Alles davon, auch das Skript, liefert python_results mit number=7."), whole);
        assertFalse(whole.contains("Gezählt") || whole.contains("Diagramm"), "the rest is there for whoever asks for it");
        assertEquals(whole, CalculationText.asked(calculation, ANSWER), "the answer is not said twice");
    }

    @Test void saysWhatWasClicked() {
        Calculation calculation = calculation(PythonReport.End.OK, "", List.of(), ANSWER, CHART, MORE);
        String chart = CalculationText.asked(calculation, CHART);
        assertTrue(chart.contains("Schluss.\n\nAngeklickt hat der Nutzer darin:\n[Diagramm „SAP: Rückgänge“]\n  Kurs: 250 Punkte, erster 100, letzter 120\n\n"), chart);
        assertTrue(CalculationText.asked(calculation, MORE).contains("Angeklickt hat der Nutzer darin:\nGezählt sind 12 Fälle.\n\n"));
        String only = CalculationText.asked(calculation(PythonReport.End.OK, "", List.of(), CHART), CHART);
        assertTrue(only.contains("Kurs?\n\nAngeklickt"), only);
    }

    @Test void aScriptThatFailedSaysWhy() {
        String text = CalculationText.asked(calculation(PythonReport.End.ERROR, "NameError: name 'x' is not defined", List.of("Zeile 3: x + 1"), ANSWER), null);
        assertTrue(text.contains("\nSie ist nicht fertig geworden: NameError: name 'x' is not defined\nZeile 3: x + 1\n\nNach 14 %"), text);
        text = CalculationText.asked(calculation(PythonReport.End.TIME, "", List.of()), null);
        assertTrue(text.contains("\nSie ist nicht fertig geworden: Das Skript rechnete zu lange und wurde beendet.\n\nAlles davon"), text);
    }

    @Test void staysShortEnoughForAQuestion() {
        PythonReport.Text endless = new PythonReport.Text("x".repeat(30_000));
        String text = CalculationText.asked(calculation(PythonReport.End.OK, "", List.of(), endless, new PythonReport.Text("y".repeat(30_000))), endless);
        assertTrue(text.length() < 2_000, text.length() + " characters");
        PythonReport.Text second = new PythonReport.Text("y".repeat(30_000));
        text = CalculationText.asked(calculation(PythonReport.End.OK, "", List.of(), endless, second), second);
        assertTrue(text.length() < 4_500 && text.endsWith("number=7."), text.length() + " characters");
    }
}
