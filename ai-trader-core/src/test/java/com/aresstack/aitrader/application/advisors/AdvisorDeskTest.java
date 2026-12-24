package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorDeskTest {
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(),
            Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC));

    @Test
    void theStaffStartsWithPoliticsTradeAndDevelopment() {
        assertEquals(List.of("politik", "handel", "entwicklung"), desk.staff().stream().map(Advisor::id).toList());
        assertEquals("Politikberater", desk.advisor("politik").orElseThrow().title());
        assertEquals(Advisor.Answer.OUTSIDE, desk.advisor("entwicklung").orElseThrow().answer());
    }

    @Test
    void everyAdvisorHasItsOwnConversation() {
        desk.ask("handel", "Was tut sich bei den Halbleitern?");
        desk.say("handel", "Zwei Dinge.");
        desk.say("entwicklung", "Die Kugel zeigt jetzt die Meldungen.");

        assertEquals(List.of("Was tut sich bei den Halbleitern?", "Zwei Dinge."),
                desk.conversation("handel").stream().map(AdvisorMessage::text).toList());
        assertEquals(1, desk.conversation("entwicklung").size());
        assertTrue(desk.conversation("politik").isEmpty());
    }

    @Test
    void whoeverAnswersFromOutsideReadsOnlyWhatIsNew() {
        AdvisorMessage first = desk.ask("entwicklung", "Die Schrift ist zu klein.");
        desk.say("entwicklung", "Ich mache sie größer.");
        desk.ask("entwicklung", "Und die Karte dunkler.");
        desk.ask("handel", "Anderes Thema.");

        assertEquals(List.of("Die Schrift ist zu klein.", "Und die Karte dunkler."),
                desk.asked("entwicklung", 0).stream().map(AdvisorMessage::text).toList());
        assertEquals(List.of("Und die Karte dunkler."),
                desk.asked("entwicklung", first.number()).stream().map(AdvisorMessage::text).toList());
    }

    @Test
    void listenersHearEveryMessageUntilTheyLeave() throws Exception {
        List<String> heard = new ArrayList<>();
        AutoCloseable listening = desk.onMessage(message -> heard.add(message.speaker() + ": " + message.text()));

        desk.ask("politik", "Was heißt die Wahl für Europa?");
        desk.say("politik", "  Kurz gesagt: wenig.  ");
        listening.close();
        desk.say("politik", "Nachtrag.");

        assertEquals(List.of("USER: Was heißt die Wahl für Europa?", "ADVISOR: Kurz gesagt: wenig."), heard);
    }

    @Test
    void anUnknownAdvisorAndAnEmptyMessageAreRefused() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> desk.say("wetter", "Es regnet."));
        assertTrue(unknown.getMessage().contains("politik, handel, entwicklung"));
        assertThrows(IllegalArgumentException.class, () -> desk.ask("handel", "   "));
    }
}
