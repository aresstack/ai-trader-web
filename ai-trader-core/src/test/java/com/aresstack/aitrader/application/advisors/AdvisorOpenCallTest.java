package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The conversation with an open microphone: no tone, and the user may fall into the advisor's word. */
class AdvisorOpenCallTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);
    private final AdvisorDesk desk = new AdvisorDesk(Advisor.staff(), clock);
    private final List<String> log = new CopyOnWriteArrayList<>();
    private final List<String> states = new CopyOnWriteArrayList<>();
    private final List<String> briefs = new CopyOnWriteArrayList<>();

    /** An ear that stays open: every turn is what the test hands in, when it hands it in. */
    private class Voice implements AdvisorVoice {
        final BlockingQueue<Function<Hearing, String>> turns = new LinkedBlockingQueue<>();
        volatile boolean speaksOn;

        @Override public String listen() {
            throw new AssertionError("an open conversation waits for no tone");
        }

        @Override public String converse(Hearing hearing) {
            try {
                return turns.take().apply(hearing);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return "";
            }
        }

        @Override public boolean stopListening() {
            log.add("stopListening");
            turns.add(hearing -> "");
            return true;
        }

        @Override public Speaking speak() {
            return new Speaking() {
                private final CountDownLatch lastWord = new CountDownLatch(1);
                private volatile boolean brokenOff;

                @Override public void say(String piece) {
                    if (brokenOff) throw new AdvisorVoiceException("Hermes ist nicht erreichbar.");
                    log.add("say:" + piece);
                }

                @Override public void finish() {
                    log.add("finish");
                    if (!speaksOn) return;
                    // The answer is written, the voice is still in the middle of it.
                    try {
                        lastWord.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    if (brokenOff) throw new AdvisorVoiceException("Hermes ist nicht erreichbar.");
                }

                @Override public void breakOff() {
                    log.add("breakOff");
                    brokenOff = true;
                    lastWord.countDown();
                }
            };
        }
    }

    private Thread start(Voice voice, AdvisorModel model) {
        AdvisorCall call = call(voice, model);
        Thread line = new Thread(call::run);
        line.start();
        return line;
    }

    private AdvisorCall call(AdvisorVoice voice, AdvisorModel model) {
        return new AdvisorCall("handel", desk, new AdvisorReplies(desk, (request, onText, cancelled) -> {
            briefs.add(request.brief());
            return model.reply(request, onText, cancelled);
        }, clock), voice, (state, note) -> states.add(note.isEmpty() ? state.name() : state + ":" + note));
    }

    private static void until(BooleanSupplier reached) throws InterruptedException {
        for (int tries = 0; tries < 1000 && !reached.getAsBoolean(); tries++) Thread.sleep(5);
        assertTrue(reached.getAsBoolean());
    }

    private List<String> conversation() {
        return desk.conversation("handel").stream().map(AdvisorMessage::text).toList();
    }

    @Test
    void theUserSpeaksWithoutATonAndIsAnsweredAndAfterLongSilenceTheAdvisorHangsUp() throws Exception {
        Voice voice = new Voice();
        Thread line = start(voice, (request, onText, cancelled) -> {
            onText.accept("Abwarten. ");
            onText.accept("Mehr nicht.");
            return "Abwarten. Mehr nicht.";
        });
        voice.turns.add(hearing -> "Was tun bei den Zinsen?");
        until(() -> log.contains("finish") && states.size() >= 4);

        for (int i = 0; i < AdvisorCall.SILENT_TURNS; i++) voice.turns.add(hearing -> "");
        line.join(5_000);

        assertEquals(List.of("say:Abwarten. ", "say:Mehr nicht.", "finish", "stopListening"), log);
        assertEquals(List.of("LISTENING", "THINKING", "SPEAKING", "LISTENING",
                "ENDED:Aufgelegt, weil niemand mehr gesprochen hat."), states);
        assertEquals(List.of("Was tun bei den Zinsen?", "Abwarten. Mehr nicht."), conversation());
    }

    @Test
    void theAdvisorsOwnAnswerComingBackFromTheLoudspeakersIsNeitherAskedNorAnswered() throws Exception {
        Voice voice = new Voice();
        String answer = "Bei den Zinsen heißt die Devise jetzt erst einmal abwarten und die Anleihen halten.";
        Thread line = start(voice, (request, onText, cancelled) -> {
            onText.accept(answer);
            return answer;
        });
        voice.turns.add(hearing -> "Was tun bei den Zinsen?");
        until(() -> log.contains("finish") && states.size() >= 4);

        voice.turns.add(hearing -> "Bei den Zinsen heißt die Devise jetzt erstmal abwarten und die Anleihe halten.");
        for (int i = 0; i < AdvisorCall.SILENT_TURNS; i++) voice.turns.add(hearing -> "");
        line.join(5_000);

        assertEquals(List.of("Was tun bei den Zinsen?", answer), conversation());
    }

    @Test
    void fallingIntoTheAdvisorsWordStopsItAndTheNextAnswerKnowsHowFarItWasHeard() throws Exception {
        Voice voice = new Voice();
        CountDownLatch firstSentence = new CountDownLatch(1);
        Thread line = start(voice, (request, onText, cancelled) -> {
            if (request.turns().size() > 1) {
                onText.accept("Gold hält sich.");
                return "Gold hält sich.";
            }
            onText.accept("Erstens abwarten. ");
            firstSentence.countDown();
            // The model writes on until it is called off.
            for (int tries = 0; tries < 1000 && !cancelled.getAsBoolean(); tries++) sleep(5);
            return "Erstens abwarten. Zweitens";
        });
        voice.turns.add(hearing -> "Was tun bei den Zinsen?");
        assertTrue(firstSentence.await(5, TimeUnit.SECONDS));

        voice.turns.add(hearing -> {
            hearing.interrupting("Erstens abwarten.");
            hearing.soFar("Moment, und");
            return "Moment, und Gold?";
        });
        until(() -> log.contains("finish"));
        voice.turns.add(hearing -> {
            throw new AdvisorVoiceException("Mikrofon weg.");
        });
        line.join(5_000);

        assertEquals(List.of("say:Erstens abwarten. ", "breakOff", "breakOff", "say:Gold hält sich.", "finish"), log);
        assertEquals(List.of("LISTENING", "THINKING", "SPEAKING", "LISTENING", "THINKING", "SPEAKING", "LISTENING",
                "ENDED:Mikrofon weg."), states);
        assertEquals(List.of("Was tun bei den Zinsen?", "Erstens abwarten. Zweitens", "Moment, und Gold?",
                "Gold hält sich."), conversation());
        assertFalse(briefs.get(0).contains("unterbrochen"));
        assertTrue(briefs.get(1).contains("hat dich der Nutzer in deiner letzten Antwort unterbrochen"), briefs.get(1));
        assertTrue(briefs.get(1).contains("„Erstens abwarten.“"), briefs.get(1));
    }

    @Test
    void anAnswerThatIsWrittenButStillBeingSpokenCanBeCutOffToo() throws Exception {
        Voice voice = new Voice();
        voice.speaksOn = true;
        Thread line = start(voice, (request, onText, cancelled) -> {
            String answer = request.turns().size() > 1 ? "Gern." : "Erstens abwarten. Zweitens streuen.";
            onText.accept(answer);
            return answer;
        });
        voice.turns.add(hearing -> "Was tun bei den Zinsen?");
        until(() -> log.contains("finish"));

        voice.turns.add(hearing -> {
            hearing.interrupting("Erstens abwarten.");
            return "Stopp, kürzer bitte.";
        });
        until(() -> briefs.size() == 2);
        voice.turns.add(hearing -> {
            throw new AdvisorVoiceException("Mikrofon weg.");
        });
        line.join(5_000);

        // The whole answer stands in the conversation; that the user heard only its beginning is said aside.
        assertEquals("Erstens abwarten. Zweitens streuen.", conversation().get(1));
        assertTrue(briefs.get(1).contains("„Erstens abwarten.“"), briefs.get(1));
        assertEquals("ENDED:Mikrofon weg.", states.get(states.size() - 1));
    }

    @Test
    void aQuestionWhileTheAdvisorStillThinksReplacesTheAnswerThatNobodyHeard() throws Exception {
        Voice voice = new Voice();
        CountDownLatch thinking = new CountDownLatch(1);
        Thread line = start(voice, (request, onText, cancelled) -> {
            if (request.turns().size() > 1) {
                onText.accept("Beides ruhig.");
                return "Beides ruhig.";
            }
            thinking.countDown();
            for (int tries = 0; tries < 1000 && !cancelled.getAsBoolean(); tries++) sleep(5);
            return "";
        });
        voice.turns.add(hearing -> "Wie steht der Dax?");
        assertTrue(thinking.await(5, TimeUnit.SECONDS));

        // A voice that does not say by itself that the user took the word: the finished turn says it.
        voice.turns.add(hearing -> "Und der Dow?");
        until(() -> log.contains("finish"));
        voice.turns.add(hearing -> {
            throw new AdvisorVoiceException("Mikrofon weg.");
        });
        line.join(5_000);

        assertEquals(List.of("Wie steht der Dax?", "(Unterbrochen, bevor die Antwort begann.)", "Und der Dow?",
                "Beides ruhig."), conversation());
        assertTrue(briefs.get(1).contains("Gehört hat er davon noch nichts"), briefs.get(1));
    }

    @Test
    void whatTheUserIsSayingIsToldWhileTheySayIt() throws Exception {
        Voice voice = new Voice();
        AdvisorCall call = call(voice, (request, onText, cancelled) -> "Gut.");
        List<String> heard = new CopyOnWriteArrayList<>();
        call.onHeard(heard::add);
        Thread line = new Thread(call::run);
        line.start();

        voice.turns.add(hearing -> {
            hearing.soFar("Wie steht");
            hearing.soFar("Wie steht der Dax");
            return "Wie steht der Dax?";
        });
        until(() -> log.contains("finish"));
        call.hangUp();
        line.join(5_000);

        assertEquals(List.of("Wie steht", "Wie steht der Dax", ""), heard);
    }

    @Test
    void aVoiceThatCannotListenWhileItSpeaksTakesTurnsAndTheUserIsToldWhy() {
        List<String> listened = new ArrayList<>();
        AdvisorCall[] call = new AdvisorCall[1];
        AdvisorVoice old = new AdvisorVoice() {
            @Override public String listen() {
                listened.add("listen");
                call[0].hangUp();
                return "";
            }

            @Override public Speaking speak() {
                throw new AssertionError("nothing to say");
            }
        };
        call[0] = call(old, (request, onText, cancelled) -> "");

        call[0].run();

        assertEquals(List.of("listen"), listened);
        assertEquals(List.of("LISTENING", "LISTENING:" + AdvisorCall.CANNOT_BE_INTERRUPTED, "ENDED"), states);
    }

    @Test
    void hangingUpEndsTheOpenConversationAtOnceAndClosesTheEar() throws Exception {
        Voice voice = new Voice();
        AdvisorCall call = call(voice, (request, onText, cancelled) -> "");
        Thread line = new Thread(call::run);
        line.start();
        until(() -> states.contains("LISTENING"));
        Thread.sleep(50); // the ear is open by now

        call.hangUp();

        assertEquals(List.of("LISTENING", "ENDED"), states);
        until(() -> log.contains("stopListening"));
        line.join(5_000);
        assertFalse(line.isAlive());
        assertTrue(desk.conversation("handel").isEmpty());
    }

    @Test
    void theUserIsToldWhileTheAdvisorCannotBeInterrupted() throws Exception {
        Voice voice = new Voice() {
            @Override public boolean interruptible() {
                return false;
            }
        };
        AdvisorCall call = call(voice, (request, onText, cancelled) -> "");
        Thread line = new Thread(call::run);
        line.start();
        until(() -> !states.isEmpty());

        call.hangUp();
        line.join(5_000);

        assertEquals("LISTENING:" + AdvisorCall.NOT_INTERRUPTIBLE_NOW, states.get(0));
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
