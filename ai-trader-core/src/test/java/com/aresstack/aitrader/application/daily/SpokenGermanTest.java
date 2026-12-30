package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.school.SpokenText;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpokenGermanTest {
    @Test
    void saysTheWordsBehindTheSigns() {
        assertEquals("Der S und P 500 gewann 0,6 Prozent.", SpokenGerman.of("Der S&P 500 gewann 0,6\u00A0%."));
        assertEquals("Um 14 Uhr 30 kommt die Zahl, um 15 Uhr öffnet die Börse.", SpokenGerman.of("Um 14:30\u00A0Uhr kommt die Zahl, um 15:00 Uhr öffnet die Börse."));
        assertEquals("Er kostet 128,40 Euro, der Umsatz lag bei 1,2 Milliarden Dollar.", SpokenGerman.of("Er kostet 128,40\u00A0€, der Umsatz lag bei 1,2\u00A0Mrd.\u00A0$."));
        assertEquals("Der Kurs liegt bei minus 4,2 Prozent.", SpokenGerman.of("Der Kurs liegt bei −4,2 %."));
    }

    @Test
    void saysADateWithItsOrdinalNumber() {
        assertEquals("Er läuft bis zum siebzehnten April.", SpokenGerman.of("Er läuft bis zum 17.\u00A0April."));
        assertEquals("Der erste März ist ein Sonntag.", SpokenGerman.of("Der 1. März ist ein Sonntag."));
    }

    @Test
    void leavesNothingAVoiceStumblesOver() {
        for (DailyInputs inputs : List.of(DailyFixtures.morning(), DailyFixtures.evening())) {
            DailyFixtures.draft(inputs).parts().forEach(part -> part.sentences().forEach(sentence ->
                    assertEquals(List.of(), SpokenText.stumbles(SpokenGerman.of(sentence.text())), sentence.text())));
        }
    }
}
