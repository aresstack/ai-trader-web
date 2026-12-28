package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorAnswerTest {
    @Test void anAnswerWithoutSeparatorIsSpokenWhole() {
        AdvisorAnswer answer = AdvisorAnswer.of("Die Lage ist ruhig. Mehr weiß ich nicht.");
        assertEquals("Die Lage ist ruhig. Mehr weiß ich nicht.", answer.spoken());
        assertFalse(answer.hasDetails());
    }

    @Test void detailsFollowTheSeparatorLine() {
        AdvisorAnswer answer = AdvisorAnswer.of("Kurz gesagt: abwarten.\n\n---\n| Wert | Zahl |\n|---|---|\n| A | 1 |\n\n---\nGlossar");
        assertEquals("Kurz gesagt: abwarten.", answer.spoken());
        assertTrue(answer.details().startsWith("| Wert | Zahl |"), answer.details());
        assertTrue(answer.details().endsWith("Glossar"), "only the first separator divides");
    }

    @Test void aTableRuleIsNoSeparator() {
        assertFalse(AdvisorAnswer.of("| a |\n|---|\n| 1 |").hasDetails());
    }

    @Test void anAnswerOfDetailsOnlyIsSaid() {
        AdvisorAnswer answer = AdvisorAnswer.of("---\nNur das hier.");
        assertEquals("Nur das hier.", answer.spoken());
        assertFalse(answer.hasDetails());
    }

    @Test void whileWritingOnlyWhatIsSaidIsReleased() {
        assertEquals("Erster Satz.", AdvisorAnswer.spokenSoFar("Erster Satz."));
        assertEquals("Erster Satz.\n", AdvisorAnswer.spokenSoFar("Erster Satz.\n--"), "may become the separator");
        assertEquals("Erster Satz.\n- und weiter", AdvisorAnswer.spokenSoFar("Erster Satz.\n- und weiter"));
        assertEquals("Erster Satz.\n", AdvisorAnswer.spokenSoFar("Erster Satz.\n---\n| Tabelle"));
        assertEquals("Erster Satz.\n", AdvisorAnswer.spokenSoFar("Erster Satz.\n---"), "held back until the line is complete");
    }
}
