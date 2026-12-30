package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tool that shows something in steps says its sentences into the answer that is being given. */
class AdvisorTellingTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);

    @Test
    void whatAToolSaysStandsInTheAnswerBetweenTheModelsWords() {
        List<String> drafts = new ArrayList<>();
        AdvisorReplies replies = new AdvisorReplies(desk, (request, onText, cancelled) -> {
            onText.accept("Ich zeige es dir.");
            AdvisorTelling telling = AdvisorTelling.running().orElseThrow();
            assertEquals("handel", telling.advisorId());
            telling.say("Hier stellst du den Zeitraum ein.");
            telling.say(" Und hier das Intervall. ");
            telling.say("  ");
            onText.accept("\n\n");
            onText.accept("Mehr ");
            onText.accept("ist es nicht.");
            // The model knows only what it wrote itself.
            return "Ich zeige es dir.\n\nMehr ist es nicht.";
        }, clock);
        replies.onDraft((advisor, text) -> drafts.add(text));
        desk.ask("handel", "Wo stelle ich das um?");

        AdvisorMessage answer = replies.answer("handel", null);

        assertEquals("Ich zeige es dir.\nHier stellst du den Zeitraum ein.\nUnd hier das Intervall.\n\nMehr ist es nicht.", answer.text());
        assertEquals("Ich zeige es dir.\nHier stellst du den Zeitraum ein.\n", drafts.get(1), "complete with its line, so the voice begins at once");
        for (int i = 1; i < drafts.size() - 1; i++) assertTrue(drafts.get(i).startsWith(drafts.get(i - 1)), "a draft only grows");
        assertTrue(AdvisorTelling.running().isEmpty(), "over with the answer");
    }

    @Test
    void anAnswerWithoutAToolStaysAsTheModelReturnsIt() {
        AdvisorReplies replies = new AdvisorReplies(desk, (request, onText, cancelled) -> {
            onText.accept("  Kurz. ");
            return "Kurz.";
        }, clock);
        desk.ask("handel", "Und?");
        assertEquals("Kurz.", replies.answer("handel", null).text());
    }

    @Test
    void aToolSeesThatItsAnswerIsOverOrThatTheUserAskedOn() {
        List<Boolean> seen = new ArrayList<>();
        boolean[] hungUp = {false};
        AdvisorReplies replies = new AdvisorReplies(desk, (request, onText, cancelled) -> {
            AdvisorTelling telling = AdvisorTelling.running().orElseThrow();
            seen.add(telling.overtaken());
            desk.ask("politik", "Etwas ganz anderes.");
            seen.add(telling.overtaken());
            desk.ask("handel", "Halt, was ist das?");
            seen.add(telling.overtaken());
            seen.add(telling.cancelled());
            hungUp[0] = true;
            seen.add(telling.cancelled());
            return "";
        }, clock);
        desk.ask("handel", "Zeig mir den Chart.");
        replies.answer("handel", () -> hungUp[0]);
        assertEquals(List.of(false, false, true, false, true), seen);
    }

    @Test
    void whoReadsAloudIsKnownToTheToolWhileItReads() {
        AdvisorTelling.Reader reader = reader();
        AdvisorTelling.Reader other = reader();
        AdvisorReplies[] replies = {null};
        List<Boolean> seen = new ArrayList<>();
        replies[0] = new AdvisorReplies(desk, (request, onText, cancelled) -> {
            AdvisorTelling telling = AdvisorTelling.running().orElseThrow();
            seen.add(telling.reader().isPresent());
            replies[0].readBy("handel", reader);
            seen.add(telling.reader().orElseThrow() == reader);
            replies[0].unread("handel", other);
            seen.add(telling.reader().isPresent());
            replies[0].unread("handel", reader);
            seen.add(telling.reader().isPresent());
            return "Gut.";
        }, clock);
        desk.ask("handel", "Zeig mir den Chart.");
        replies[0].answer("handel", null);
        assertEquals(List.of(false, true, true, false), seen);
    }

    private static AdvisorTelling.Reader reader() {
        return new AdvisorTelling.Reader() {
            @Override public boolean speaking() {
                return false;
            }

            @Override public void hush() {
            }

            @Override public void again(String text) {
            }
        };
    }

    @Test
    void onThePhoneTheStepsAreSpokenAndTheVoiceTellsWhenItIsThroughAndCanBeSkipped() {
        List<String> log = new CopyOnWriteArrayList<>();
        AdvisorVoice.Sounding[] following = {null};
        AdvisorVoice voice = new AdvisorVoice() {
            private boolean asked;

            @Override public String listen() {
                if (asked) return "";
                asked = true;
                return "Zeig mir den Zeitraum.";
            }

            @Override public Speaking speak() {
                throw new AssertionError("the call follows the voice");
            }

            @Override public Speaking speak(String whose, Sounding sounding) {
                following[0] = sounding;
                log.add("speak");
                return new Speaking() {
                    @Override public void say(String piece) {
                        log.add("say:" + piece.strip());
                    }

                    @Override public void finish() {
                        log.add("finish");
                    }

                    @Override public void breakOff() {
                        log.add("breakOff");
                    }
                };
            }
        };
        AdvisorReplies replies = new AdvisorReplies(desk, (request, onText, cancelled) -> {
            AdvisorTelling telling = AdvisorTelling.running().orElseThrow();
            telling.say("Hier ist er.");
            AdvisorTelling.Reader reader = telling.reader().orElseThrow();
            assertTrue(reader.speaking());
            following[0].begins("Hier ist er.", new AdvisorVoice.Sound(22_050, new short[10]));
            assertTrue(reader.speaking());
            following[0].ends();
            assertFalse(reader.speaking(), "through with it");

            telling.say("Das ist lang.");
            reader.hush();
            assertFalse(reader.speaking(), "skipped");
            telling.say("Weiter.");
            assertTrue(reader.speaking());
            reader.again("Weiter.");
            onText.accept("Fertig.");
            return "Fertig.";
        }, clock);
        new AdvisorCall("handel", desk, replies, voice, null, AdvisorCall.Manner.TURNS).run();
        assertEquals(List.of("speak", "say:Hier ist er.", "say:Das ist lang.", "breakOff", "speak", "say:Weiter.", "say:Weiter.", "say:Fertig.", "finish"), log);
        assertEquals("Hier ist er.\nDas ist lang.\nWeiter.\n\nFertig.", desk.conversation("handel").get(1).text());
    }
}
