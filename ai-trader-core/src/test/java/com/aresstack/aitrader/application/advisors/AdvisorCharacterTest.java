package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorCharacterTest {
    @Test
    void everyAdvisorOfTheStaffHasACharacterOfItsOwnInItsBrief() {
        for (Advisor advisor : Advisor.staff()) {
            assertNotNull(advisor.character(), advisor.id());
            String brief = AdvisorBrief.of(advisor, LocalDate.of(2026, 12, 28));
            assertTrue(brief.contains("Deine Rolle: Du bist " + (advisor.character().gender() == AdvisorCharacter.Gender.MALE ? "ein Mann" : "eine Frau")), brief);
            assertTrue(brief.contains(advisor.character().nature()), brief);
            assertTrue(brief.contains("höchstens eine"), "quirks must not show in every answer");
            assertTrue(brief.contains("drängst nie zum Kaufen oder Verkaufen"), brief);
            assertTrue(brief.indexOf("Deine Rolle") < brief.indexOf(AdvisorAnswer.SEPARATOR),
                    "the rules of the answers come after the role and so have the last word");
            assertTrue(advisor.character().role().length() < 900, "sent with every request: " + advisor.character().role().length());
        }
    }

    @Test
    void everybodyMayCalculateAndTheResearchAdvisorIsToldThatItIsTheirWork() {
        LocalDate today = LocalDate.of(2026, 12, 30);
        for (Advisor advisor : Advisor.staff()) {
            assertTrue(AdvisorBrief.of(advisor, today, true).contains("python_run"), advisor.id());
            assertFalse(AdvisorBrief.of(advisor, today, false).contains("python_run"), "without tools there is no Python");
            assertTrue(AdvisorBrief.of(advisor, today, true).contains("Das Rechnen ist deine eigentliche Arbeit") == advisor.id().equals(Advisor.RESEARCH), advisor.id());
        }
    }

    @Test
    void anAdvisorWithoutCharacterKeepsThePlainBrief() {
        Advisor plain = new Advisor("test", "Test", "Testberater", "Nichts.", Advisor.Answer.MODEL);
        assertFalse(AdvisorBrief.of(plain, LocalDate.of(2026, 12, 28)).contains("Deine Rolle"));
    }

    @Test
    void anAdvisorSpeaksWithTheVoiceOfItsCharacter() {
        Advisor loud = new Advisor("test", "Test", "Testberater", "Nichts.", Advisor.Answer.MODEL,
                new AdvisorCharacter(AdvisorCharacter.Gender.FEMALE, "", "", "", List.of(), " anna "));
        assertTrue("anna".equals(loud.voice()));
        assertTrue(new Advisor("test", "Test", "Testberater", "Nichts.", Advisor.Answer.MODEL).voice().isEmpty());
    }

    @Test
    void emptyPartsAreLeftOut() {
        String role = new AdvisorCharacter(AdvisorCharacter.Gender.MALE, null, "ruhig", "", List.of(), null).role();
        assertTrue(role.contains("Du bist ein Mann und sprichst von dir auch so. Dein Wesen: ruhig."), role);
        assertFalse(role.contains("Eigenarten"), role);
        assertFalse(role.contains("So sprichst du"), role);
    }
}
