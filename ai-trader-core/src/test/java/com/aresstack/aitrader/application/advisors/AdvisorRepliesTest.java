package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorRepliesTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);

    @Test
    void theModelGetsTheBriefAndTheConversationAndItsAnswerBecomesAMessage() {
        List<String> briefs = new ArrayList<>();
        List<List<AdvisorModel.Turn>> asked = new ArrayList<>();
        AdvisorReplies replies = new AdvisorReplies(desk, (brief, turns, onText, cancelled) -> {
            briefs.add(brief);
            asked.add(List.copyOf(turns));
            onText.accept("Wenig ");
            onText.accept("Neues.");
            return "Wenig Neues.";
        }, clock);
        desk.ask("politik", "Was tut sich?");
        desk.say("politik", "Moment.");
        desk.ask("politik", "Und in Europa?");
        desk.ask("handel", "Anderes Gespräch.");

        AdvisorMessage answer = replies.answer("politik", null);

        assertEquals("Wenig Neues.", answer.text());
        assertEquals(AdvisorMessage.Speaker.ADVISOR, answer.speaker());
        assertEquals(List.of(new AdvisorModel.Turn(true, "Was tut sich?"), new AdvisorModel.Turn(false, "Moment."),
                new AdvisorModel.Turn(true, "Und in Europa?")), asked.get(0));
        assertTrue(briefs.get(0).contains("Politikberater"));
        assertTrue(briefs.get(0).contains("24. Dezember 2026"));
        assertEquals(4, desk.conversation("politik").size());
    }

    @Test
    void listenersSeeTheAnswerGrowAndThenTheEndOfTheDraft() throws Exception {
        AdvisorReplies replies = new AdvisorReplies(desk, (brief, turns, onText, cancelled) -> {
            onText.accept("Eins");
            onText.accept(", zwei");
            return "Eins, zwei";
        }, clock);
        List<String> seen = new ArrayList<>();
        AutoCloseable listening = replies.onDraft((advisor, text) -> seen.add(advisor + "|" + text));
        desk.ask("handel", "Zähl.");

        replies.answer("handel", null);
        listening.close();

        assertEquals(List.of("handel|Eins", "handel|Eins, zwei", "handel|"), seen);
    }

    @Test
    void aFailureIsSaidByTheAdvisorAndKeepsWhatHadArrived() {
        desk.ask("handel", "Erste Frage.");
        AdvisorMessage none = new AdvisorReplies(desk, null, clock).answer("handel", null);
        assertEquals("Es ist noch kein Sprachmodell eingerichtet.", none.text());

        AdvisorMessage broken = new AdvisorReplies(desk, (brief, turns, onText, cancelled) -> {
            onText.accept("Der Anfang");
            throw new AdvisorModelException("Die Verbindung brach ab.");
        }, clock).answer("handel", null);
        assertEquals("Der Anfang\n\n(Abgebrochen: Die Verbindung brach ab.)", broken.text());
    }
}
