package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With the turns of the first real conversation over loudspeakers (29.12.2026). */
class AdvisorEchoTest {
    private static final List<String> SAID = List.of(
            "Du bist wütend, und das verstehe ich. Ich habe dir mehrmals etwas angeboten, das nicht geht, und dich "
                    + "dabei hingehalten. Das tut mir leid. Ich blende das Volumen nicht mehr ein, denn im "
                    + "DAX-Minutenchart gibt es keins. Wenn du mit dem Chart weitermachen willst, schauen wir uns "
                    + "Tagesdaten an, da ist mehr zu sehen.",
            "Du hast recht, und ich habe mich geirrt: Der DAX-Chart zeigt für die Minuten gar kein Volumen, die Kerzen "
                    + "haben den Wert 0. Was ich sicher weiß: Der Kurs ist von knapp 26.490 wieder auf etwa 26.501 "
                    + "gestiegen, das sind gut zehn Punkte. Mehr sagt der Kurs allein nicht.");

    @Test
    void theAdvisorsOwnSentencesFromTheLoudspeakersAreNoQuestion() {
        assertTrue(AdvisorEcho.of("Wenn wir mit dem Chart weitermachen, schauen wir uns Tagesdaten an, da ist mehr zu "
                + "sehen.", SAID));
        assertTrue(AdvisorEcho.of("Das ist sicherweise. Der Kurs ist von knapp 6.20.790 wieder auf etwa 6.20.501 "
                + "gestiegen. Das sind gut 10 Punkte.", SAID));
    }

    @Test
    void whatTheUserSaysStaysAlsoWhereItUsesTheAdvisorsWords() {
        assertFalse(AdvisorEcho.of("Wie oft soll ich dir eigentlich noch sagen, dass du das Volumen nicht einblenden "
                + "kannst?", SAID));
        assertFalse(AdvisorEcho.of("Ja.", SAID));
        assertFalse(AdvisorEcho.of("Ja, schauen wir uns an.", SAID));
        assertFalse(AdvisorEcho.of("Zeig mir bitte die Tagesdaten vom Dax.", SAID));
        assertFalse(AdvisorEcho.of("Wenn wir mit dem Chart weitermachen", List.of()));
    }
}
