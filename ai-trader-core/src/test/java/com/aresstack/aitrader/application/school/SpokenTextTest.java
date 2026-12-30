package com.aresstack.aitrader.application.school;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpokenTextTest {
    @Test void namesWhatAVoiceStumblesOver() {
        assertEquals(List.of(), SpokenText.stumbles("Der Kurs steigt um fünf Prozent, also von hundert auf hundertfünf Euro."));
        assertEquals(List.of("„%“ statt „Prozent“"), SpokenText.stumbles("Der Kurs steigt um 5 %."));
        assertEquals(List.of("Klammer"), SpokenText.stumbles("Das Delta (die Reaktion) sinkt."));
        assertEquals(List.of("die Abkürzung „z. B.“"), SpokenText.stumbles("Nimm z. B. drei Monate."));
        assertEquals(List.of("die Abkürzung „ca.“"), SpokenText.stumbles("Das sind ca. drei Monate."));
        assertEquals(List.of(), SpokenText.stumbles("Nimm Umsatz und Bilanz dazu, das ist etwa so viel."), "bilanz and etwa are no abbreviations");
    }

    @Test void countsSentencesNotDots() {
        assertEquals(1, SpokenText.sentences("Die Aktie steht bei 100.000 Punkten."));
        assertEquals(2, SpokenText.sentences("Erst der Plan. Dann die Order"));
        assertEquals(2, SpokenText.sentences("Wohin soll sie steigen, und bis wann? Ohne Antwort ist jeder Schein der falsche."));
        assertEquals(1, SpokenText.sentences("Am 3. Januar öffnet die Börse wieder."));
        assertEquals(1, SpokenText.sentences("Du verlierst rund 20."));
        assertEquals(0, SpokenText.sentences("  "));
    }
}
