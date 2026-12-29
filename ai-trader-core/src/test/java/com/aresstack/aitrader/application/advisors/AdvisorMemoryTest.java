package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The conversations outlast the program, and the model gets only the part that is running. */
class AdvisorMemoryTest {
    private static final ZoneId ZONE = ZoneOffset.UTC;

    /** A clock the test moves. */
    private static final class Hands extends Clock {
        Instant now;

        Hands(String start) {
            now = Instant.parse(start);
        }

        @Override public ZoneId getZone() {
            return ZONE;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private static final class Kept implements AdvisorArchive {
        final List<AdvisorMessage> messages = new ArrayList<>();
        boolean broken;

        @Override public List<AdvisorMessage> stored() {
            return List.copyOf(messages);
        }

        @Override public void keep(AdvisorMessage message) {
            if (broken) throw new IllegalStateException("Platte voll");
            messages.add(message);
        }
    }

    @Test
    void conversationsComeBackWithTheNextStartAndTheNumbersGoOn() {
        Kept archive = new Kept();
        Hands clock = new Hands("2026-12-27T10:00:00Z");
        AdvisorDesk first = new AdvisorDesk(Advisor.staff(), clock);
        first.keepIn(archive);
        first.ask("politik", "Was tut sich?");
        first.say("politik", "Wenig.");
        first.ask("handel", "Und am Markt?");

        AdvisorDesk second = new AdvisorDesk(Advisor.staff(), clock);
        second.ask("politik", "Vor dem Laden gefragt.");
        second.keepIn(archive);

        assertEquals(List.of("Was tut sich?", "Wenig.", "Vor dem Laden gefragt."),
                second.conversation("politik").stream().map(AdvisorMessage::text).toList());
        assertEquals(Instant.parse("2026-12-27T10:00:00Z"), second.conversation("politik").get(0).time());
        assertEquals(5, second.say("handel", "Ruhig.").number(), "numbers go on, so nobody reads a message twice");
        assertEquals(5, archive.messages.size());
    }

    @Test
    void aConversationGoesOnWhenItCannotBeWrittenDown() {
        Kept archive = new Kept();
        AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), new Hands("2026-12-27T10:00:00Z"));
        desk.keepIn(archive);
        archive.broken = true;
        desk.ask("politik", "Hörst du mich?");
        assertEquals(1, desk.conversation("politik").size());
    }

    @Test
    void theRunningPartIsTheLastDayAndWhatLedIntoItOverMidnight() {
        Hands clock = new Hands("2026-12-26T09:00:00Z");
        AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
        desk.ask("politik", "Vorgestern.");
        clock.now = Instant.parse("2026-12-27T14:00:00Z");
        desk.ask("politik", "Gestern Nachmittag.");
        clock.now = Instant.parse("2026-12-27T23:40:00Z");
        desk.ask("politik", "Kurz vor Mitternacht.");
        clock.now = Instant.parse("2026-12-28T00:10:00Z");
        desk.say("politik", "Kurz nach Mitternacht.");

        assertEquals(List.of("Kurz vor Mitternacht.", "Kurz nach Mitternacht."),
                AdvisorContext.running(desk.conversation("politik"), ZONE).stream().map(AdvisorMessage::text).toList());

        // A day without a word in between changes nothing: the last day written is the running one.
        clock.now = clock.now.plus(Duration.ofDays(3));
        assertEquals(2, AdvisorContext.start(desk.conversation("politik"), ZONE));
        assertEquals(3, AdvisorContext.days(desk.conversation("politik"), ZONE).size());
    }

    @Test
    void theModelGetsTodayAndIsToldThatThereIsMoreToLookUp() {
        Hands clock = new Hands("2026-12-27T10:00:00Z");
        AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
        desk.ask("politik", "Was hältst du von Kupfer?");
        desk.say("politik", "Knapp, wegen der Minen in Chile.");
        clock.now = Instant.parse("2026-12-28T09:00:00Z");
        desk.ask("politik", "Und was sagtest du gestern dazu?");
        List<AdvisorModel.Request> requests = new ArrayList<>();
        AdvisorModel model = (request, onText, cancelled) -> {
            requests.add(request);
            return "Moment.";
        };

        new AdvisorReplies(desk, model, clock, () -> true).answer("politik", null);
        assertEquals(List.of(new AdvisorModel.Turn(true, "Und was sagtest du gestern dazu?")), requests.get(0).turns());
        assertTrue(requests.get(0).brief().contains("conversation_read") && requests.get(0).brief().contains("2026-12-27"),
                requests.get(0).brief());

        // Without tools nothing can be looked up, so the past comes along.
        new AdvisorReplies(desk, model, clock, () -> false).answer("politik", null);
        assertEquals(4, requests.get(1).turns().size());
        assertFalse(requests.get(1).brief().contains("conversation_read"));
    }

    @Test
    void anAdvisorLooksUpWhatWasSaidEarlier() {
        Hands clock = new Hands("2026-12-26T09:00:00Z");
        AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
        desk.ask("politik", "Was hältst du von Kupfer?");
        clock.now = Instant.parse("2026-12-27T10:30:00Z");
        desk.say("politik", "Kupfer bleibt knapp, wegen der Minen in Chile.");
        clock.now = Instant.parse("2026-12-28T09:00:00Z");
        desk.ask("politik", "Weiter mit heute.");
        List<AdvisorMessage> conversation = desk.conversation("politik");

        String overview = AdvisorHistory.read(conversation, ZONE, null, null);
        assertTrue(overview.contains("2026-12-26 (1), 2026-12-27 (1), 2026-12-28 (1)"), overview);
        assertTrue(overview.contains("10:30 Berater: Kupfer bleibt knapp") && !overview.contains("Weiter mit heute"), overview);
        assertEquals("09:00 Nutzer: Was hältst du von Kupfer?", AdvisorHistory.read(conversation, ZONE, "2026-12-26", ""));
        String found = AdvisorHistory.read(conversation, ZONE, null, "kupfer CHILE");
        assertEquals("2026-12-27 10:30 Berater: Kupfer bleibt knapp, wegen der Minen in Chile.", found);
        assertTrue(AdvisorHistory.read(conversation, ZONE, null, "Zink").startsWith("Nichts gefunden"));
        assertTrue(AdvisorHistory.read(conversation, ZONE, "2026-12-01", null).startsWith("Am 2026-12-01 wurde nichts"));
    }
}
