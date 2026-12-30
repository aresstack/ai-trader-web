package com.aresstack.aitrader.application.daily;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Numbers of an answer have to stand in what the model was told. */
class FigureCheckTest {
    private final FigureCheck check = new FigureCheck("Demo Chip AG: Umsatz 130 Mio. € (2025), 30 % mehr als 2024. Kurs 83,70 €, +4,7 % seit dem 1. Dezember.");

    @Test void aSentenceWithANumberOfItsOwnIsLeftOut() {
        FigureCheck.Result result = check.of("Der Umsatz stieg um 30 %. Der Kurs steigt auf 95 €. Seither steht er 4,7 % höher.");
        assertEquals("Der Umsatz stieg um 30 %. Seither steht er 4,7 % höher.", result.text());
        assertEquals(1, result.dropped());
    }

    @Test void smallCountsSayNothingAboutTheMarket() {
        assertEquals(new FigureCheck.Result("Denkbar sind 2 Entwicklungen. Drei Punkte sind offen.", 0), check.of("Denkbar sind 2 Entwicklungen. Drei Punkte sind offen."));
        assertEquals(new FigureCheck.Result("", 1), check.of("Der Kurs fällt um 5 %."));
    }
}
