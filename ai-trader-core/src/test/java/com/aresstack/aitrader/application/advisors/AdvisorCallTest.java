package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvisorCallTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
    private final List<String> log = new ArrayList<>();

    /** A voice that hears what the test lined up and records what it was asked to say. */
    private final class Voice implements AdvisorVoice {
        final Deque<String> heard = new ArrayDeque<>();
        AdvisorCall call;

        @Override public String listen() {
            log.add("listen");
            if (heard.isEmpty()) {
                call.hangUp();
                return "";
            }
            return heard.poll();
        }

        @Override public Speaking speak() {
            return new Speaking() {
                @Override public void say(String piece) {
                    log.add("say:" + piece);
                }

                @Override public void finish() {
                    log.add("finish");
                }

                @Override public void breakOff() {
                    log.add("breakOff");
                }
            };
        }
    }

    private AdvisorCall call(Voice voice, AdvisorModel model, List<String> states) {
        AdvisorCall call = new AdvisorCall("handel", desk, new AdvisorReplies(desk, model, clock), voice,
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note));
        voice.call = call;
        return call;
    }

    @Test
    void whatTheUserSaysIsAnsweredAloudPieceByPieceAndThenItIsTheirTurnAgain() {
        Voice voice = new Voice();
        voice.heard.add("Was tun bei den Zinsen?");
        List<String> states = new ArrayList<>();
        AdvisorCall call = call(voice, (brief, turns, onText, cancelled) -> {
            onText.accept("Abwarten. ");
            onText.accept("Mehr nicht.");
            return "Abwarten. Mehr nicht.";
        }, states);

        call.run();

        assertEquals(List.of("listen", "say:Abwarten. ", "say:Mehr nicht.", "finish", "listen"), log);
        assertEquals(List.of("LISTENING", "THINKING", "SPEAKING", "LISTENING", "ENDED"), states);
        assertEquals(List.of("Was tun bei den Zinsen?", "Abwarten. Mehr nicht."),
                desk.conversation("handel").stream().map(AdvisorMessage::text).toList());
    }

    @Test
    void aFailureOfTheModelIsSaidAloudToo() {
        Voice voice = new Voice();
        voice.heard.add("Hallo?");
        AdvisorCall call = call(voice, (brief, turns, onText, cancelled) -> {
            throw new AdvisorModelException("Der Dienst lehnt den Schlüssel ab.");
        }, new ArrayList<>());

        call.run();

        assertTrue(log.contains("say:Der Dienst lehnt den Schlüssel ab."), log.toString());
    }

    @Test
    void afterThreeSilentTurnsTheAdvisorHangsUpAndSaysWhy() {
        List<String> states = new ArrayList<>();
        AdvisorVoice silent = new AdvisorVoice() {
            @Override public String listen() {
                log.add("listen");
                return "";
            }

            @Override public Speaking speak() {
                throw new AssertionError("nothing to say");
            }
        };
        AdvisorCall call = new AdvisorCall("handel", desk, new AdvisorReplies(desk, null, clock), silent,
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note));

        call.run();

        assertEquals(3, log.size());
        assertEquals("ENDED:Aufgelegt, weil niemand mehr gesprochen hat.", states.get(states.size() - 1));
        assertTrue(desk.conversation("handel").isEmpty());
    }

    @Test
    void aVoiceThatCannotHearEndsTheConversationWithItsReason() {
        List<String> states = new ArrayList<>();
        AdvisorVoice broken = new AdvisorVoice() {
            @Override public String listen() {
                throw new AdvisorVoiceException("Hermes läuft nicht.");
            }

            @Override public Speaking speak() {
                throw new AssertionError("nothing to say");
            }
        };

        new AdvisorCall("handel", desk, new AdvisorReplies(desk, null, clock), broken,
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note)).run();

        assertEquals(List.of("LISTENING", "ENDED:Hermes läuft nicht."), states);
    }
}
