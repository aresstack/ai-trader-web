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

/** The conversation that takes turns; the one with an open microphone has {@link AdvisorOpenCallTest}. */
class AdvisorCallTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
    private final List<String> log = new ArrayList<>();

    /** A voice that hears what the test lined up and records what it was asked to say. */
    private class Voice implements AdvisorVoice {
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
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note),
                AdvisorCall.Manner.TURNS);
        voice.call = call;
        return call;
    }

    @Test
    void whoFollowsTheSoundIsToldWhenASentenceOfTheAnswerBeginsAndEnds() {
        AdvisorVoice.Sound sound = new AdvisorVoice.Sound(16000, new short[160]);
        Voice voice = new Voice() {
            @Override public Speaking speak(String name, Sounding sounding) {
                Speaking inner = speak();
                return new Speaking() {
                    @Override public void say(String piece) {
                        inner.say(piece);
                        sounding.begins(piece.strip(), sound);
                        sounding.ends();
                    }

                    @Override public void finish() {
                        inner.finish();
                    }

                    @Override public void breakOff() {
                        inner.breakOff();
                    }
                };
            }
        };
        voice.heard.add("Was tun bei den Zinsen?");
        AdvisorCall call = call(voice, (request, onText, cancelled) -> {
            onText.accept("Abwarten. ");
            return "Abwarten. ";
        }, new ArrayList<>());
        call.onSound(new AdvisorVoice.Sounding() {
            @Override public void begins(String sentence, AdvisorVoice.Sound heard) {
                log.add("sounds:" + sentence + ":" + heard.samples().length);
            }

            @Override public void ends() {
                log.add("silent");
            }
        });

        call.run();

        assertEquals(List.of("listen", "say:Abwarten. ", "sounds:Abwarten.:160", "silent", "finish", "listen"), log);
    }

    @Test
    void whatTheUserSaysIsAnsweredAloudPieceByPieceAndThenItIsTheirTurnAgain() {
        Voice voice = new Voice();
        voice.heard.add("Was tun bei den Zinsen?");
        List<String> states = new ArrayList<>();
        AdvisorCall call = call(voice, (request, onText, cancelled) -> {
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
        AdvisorCall call = call(voice, (request, onText, cancelled) -> {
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
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note),
                AdvisorCall.Manner.TURNS);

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
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note),
                AdvisorCall.Manner.TURNS).run();

        assertEquals(List.of("LISTENING", "ENDED:Hermes läuft nicht."), states);
    }

    @Test
    void hangingUpEndsTheConversationAtOnceAlthoughTheEarStaysOpen() throws Exception {
        List<String> states = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch open = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch pause = new java.util.concurrent.CountDownLatch(1);
        AdvisorVoice deaf = new AdvisorVoice() {
            // an ear that cannot be closed early, like a speech service without a call for it
            @Override public String listen() {
                open.countDown();
                try {
                    pause.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return "Das hört niemand mehr.";
            }

            @Override public Speaking speak() {
                throw new AssertionError("nothing is said after hanging up");
            }
        };
        AdvisorCall call = new AdvisorCall("handel", desk, new AdvisorReplies(desk, null, clock), deaf,
                (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note),
                AdvisorCall.Manner.TURNS);
        Thread line = new Thread(call::run);
        line.start();
        assertTrue(open.await(5, java.util.concurrent.TimeUnit.SECONDS));

        call.hangUp();

        assertEquals(List.of("LISTENING", "ENDED"), states, "over before the ear has closed");
        pause.countDown();
        line.join(5_000);
        assertEquals(List.of("LISTENING", "ENDED"), states, "the end is told once");
        assertTrue(desk.conversation("handel").isEmpty(), "what was heard after hanging up is dropped");
    }

    @Test
    void hangingUpClosesAnEarThatCanBeClosed() throws Exception {
        java.util.concurrent.CountDownLatch open = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
        AdvisorVoice ear = new AdvisorVoice() {
            @Override public String listen() {
                open.countDown();
                try {
                    stopped.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return "";
            }

            @Override public boolean stopListening() {
                stopped.countDown();
                return true;
            }

            @Override public Speaking speak() {
                throw new AssertionError();
            }
        };
        AdvisorCall call = new AdvisorCall("handel", desk, new AdvisorReplies(desk, null, clock), ear, null,
                AdvisorCall.Manner.TURNS);
        Thread line = new Thread(call::run);
        line.start();
        assertTrue(open.await(5, java.util.concurrent.TimeUnit.SECONDS));

        call.hangUp();

        assertTrue(stopped.await(5, java.util.concurrent.TimeUnit.SECONDS), "the microphone is closed");
        line.join(5_000);
        assertTrue(!line.isAlive());
    }

    @Test
    void whatWasSaidWhileTheMicrophoneWasMutedNeverReachesTheAdvisor() throws Exception {
        List<String> states = new ArrayList<>();
        AdvisorCall[] call = new AdvisorCall[1];
        java.util.concurrent.CountDownLatch waiting = new java.util.concurrent.CountDownLatch(1);
        AdvisorVoice voice = new AdvisorVoice() {
            int turn;

            @Override public String listen() {
                log.add("listen");
                if (turn++ == 0) {
                    // The user begins a sentence, mutes, and goes on talking to somebody else.
                    call[0].mute(true);
                    waiting.countDown();
                    return "Verkauf alles, nein, Schatz, wo ist der Schlüssel?";
                }
                call[0].hangUp();
                return "";
            }

            @Override public void mute(boolean muted) {
                log.add("mute:" + muted);
            }

            @Override public boolean stopListening() {
                log.add("stop");
                return true;
            }

            @Override public Speaking speak() {
                throw new AssertionError("nothing to say");
            }
        };
        call[0] = new AdvisorCall("handel", desk, new AdvisorReplies(desk, null, clock), voice,
                (state, note) -> states.add(state.name()), AdvisorCall.Manner.TURNS);
        Thread line = new Thread(call[0]::run);
        line.start();
        waiting.await();
        // Muted, the advisor neither gives a tone nor counts the silence against the user.
        Thread.sleep(300);
        assertEquals(1, log.stream().filter("listen"::equals).count());
        assertTrue(desk.conversation("handel").isEmpty());

        call[0].mute(false);
        line.join(5000);

        assertEquals(2, log.stream().filter("listen"::equals).count());
        assertTrue(desk.conversation("handel").isEmpty());
        assertEquals(List.of("mute:true", "mute:false"), log.stream().filter(e -> e.startsWith("mute")).toList());
        assertEquals("ENDED", states.get(states.size() - 1));
    }
}
