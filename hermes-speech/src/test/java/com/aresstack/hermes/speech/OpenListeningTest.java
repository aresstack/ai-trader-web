package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A conversation as frames of loudness, with a recogniser that says what the test tells it to. */
class OpenListeningTest {
    private static final double QUIET = 0.002, LOUD = 0.15;
    private final AtomicLong now = new AtomicLong(1_000_000_000L);
    private final AtomicInteger silenced = new AtomicInteger();
    private final OwnVoice own = new OwnVoice(now::get, silenced::incrementAndGet);
    private final OpenGate gate = new OpenGate(900, 4000, 60000);
    private final Take take = new Take();
    private final AtomicReference<String> understood = new AtomicReference<>("");
    private final List<String> soFar = new CopyOnWriteArrayList<>();
    private final List<String> interrupting = new CopyOnWriteArrayList<>();

    private final java.util.concurrent.atomic.AtomicBoolean muted = new java.util.concurrent.atomic.AtomicBoolean();

    private OpenListening listening(boolean fast) {
        take.begin(Ear.RATE);
        OpenListening.Recogniser recogniser = audio -> understood.get();
        return new OpenListening(gate, take, own, fast ? recogniser : null, recogniser, soFar::add,
                interrupting::add, 5, muted::get);
    }

    /** @return whether listening still goes on */
    private boolean feed(OpenListening listening, double level, int millis) throws Exception {
        for (int elapsed = 0; elapsed < millis; elapsed += 20) {
            for (int i = 0; i < Ear.RATE / 50; i++) take.add((float) level);
            now.addAndGet(20_000_000L);
            if (!listening.accept(level, 20)) return false;
        }
        return true;
    }

    private static void until(java.util.function.BooleanSupplier reached) throws InterruptedException {
        for (int i = 0; i < 400 && !reached.getAsBoolean(); i++) Thread.sleep(5);
        assertTrue(reached.getAsBoolean());
    }

    @Test
    void whileHermesIsSilentTheUserSimplySpeaksAndPauses() throws Exception {
        try (OpenListening listening = listening(true)) {
            understood.set("Wie steht der Dax?");
            assertTrue(feed(listening, QUIET, 400));
            assertTrue(feed(listening, LOUD, 1500));
            until(() -> soFar.contains("Wie steht der Dax?"));

            assertFalse(feed(listening, QUIET, 1000));

            assertEquals("Wie steht der Dax?", listening.text());
            assertTrue(interrupting.isEmpty());
            assertEquals(0, silenced.get());
        }
    }

    @Test
    void theVoicesOwnSoundDoesNotInterruptIt() throws Exception {
        try (OpenListening listening = listening(true)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Europäische Zentralbank lässt die Leitzinsen unverändert.");
            understood.set("Zentralbank lässt die Leitzinsen unverändert");

            assertTrue(feed(listening, LOUD, 3000));
            Thread.sleep(50);

            assertFalse(gate.started());
            assertTrue(interrupting.isEmpty());
            assertEquals(0, silenced.get());
        }
    }

    @Test
    void wordsOfTheUsersOwnCutTheVoiceOffInTheMiddleOfItsSentence() throws Exception {
        try (OpenListening listening = listening(true)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Europäische Zentralbank lässt die Leitzinsen unverändert.");
            understood.set("lässt die Leitzinsen");
            feed(listening, LOUD, 1000);

            understood.set("lässt die Leitzinsen unverändert. Warte, was heißt das für meine Aktien?");
            until(() -> {
                try {
                    feed(listening, LOUD, 20);
                } catch (Exception failed) {
                    throw new IllegalStateException(failed);
                }
                return !interrupting.isEmpty();
            });
            own.ends(); // the speaking call returns because the loudspeaker was silenced

            assertEquals(List.of("Die Europäische Zentralbank lässt die Leitzinsen unverändert."), interrupting);
            assertTrue(silenced.get() >= 1);
            assertTrue(gate.started());
            understood.set("lässt die Leitzinsen unverändert. Warte, was heißt das für meine Aktien und Anleihen?");
            feed(listening, LOUD, 600);
            assertFalse(feed(listening, QUIET, 1000));
            // The voice's own words that were recorded before the user's are not part of the turn.
            assertEquals("Warte, was heißt das für meine Aktien und Anleihen?", listening.text());
            assertEquals(1, interrupting.size());
        }
    }

    @Test
    void listeningAlongWhileTheVoiceSpeaksIsNoTurn() throws Exception {
        try (OpenListening listening = listening(true)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Europäische Zentralbank lässt die Leitzinsen unverändert.");
            understood.set("Mhm. Ja.");

            assertTrue(feed(listening, LOUD, 2000));
            Thread.sleep(50);

            assertFalse(gate.started());
            assertEquals(0, silenced.get());
        }
    }

    @Test
    void aNoiseWhileItIsQuietIsNoTurnAndListeningGoesOn() throws Exception {
        try (OpenListening listening = listening(false)) {
            feed(listening, QUIET, 400);
            understood.set("[Husten]");
            feed(listening, LOUD, 300);

            assertTrue(feed(listening, QUIET, 1000));

            assertFalse(gate.started());
            understood.set("Jetzt aber.");
            feed(listening, LOUD, 800);
            assertFalse(feed(listening, QUIET, 1000));
            assertEquals("Jetzt aber.", listening.text());
        }
    }

    @Test
    void whileTheModelThinksAWordOfAgreementDoesNotTakeTheWordButAQuestionDoes() throws Exception {
        try (OpenListening listening = listening(false)) {
            feed(listening, QUIET, 400);
            own.begins(); // the answer is on its way, nothing sounds yet
            understood.set("Okay.");
            feed(listening, LOUD, 300);
            assertTrue(feed(listening, QUIET, 1000));
            assertTrue(interrupting.isEmpty());

            understood.set("Und was macht der Dow?");
            feed(listening, LOUD, 900);
            assertFalse(feed(listening, QUIET, 1000));

            assertEquals("Und was macht der Dow?", listening.text());
            assertEquals(List.of(""), interrupting);
            assertEquals(1, silenced.get());
        }
    }

    @Test
    void whenNobodySpeaksListeningEndsAfterTheWait() throws Exception {
        try (OpenListening listening = listening(true)) {
            assertFalse(feed(listening, QUIET, 4100));

            assertEquals("", listening.text());
            assertTrue(listening.note().startsWith("Niemand hat gesprochen"), listening.note());
        }
    }

    @Test
    void withoutAFastRecogniserTheVoiceCannotBeInterruptedButTheTurnAfterItWorks() throws Exception {
        try (OpenListening listening = listening(false)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Leitzinsen bleiben.");
            understood.set("Stopp, warte mal!");
            assertTrue(feed(listening, LOUD, 2000));
            assertFalse(gate.started());
            own.ends();
            now.addAndGet(OwnVoice.TAIL_NANOS);
            feed(listening, QUIET, 600);

            understood.set("Was heißt das?");
            feed(listening, LOUD, 800);
            assertFalse(feed(listening, QUIET, 1000));

            assertEquals("Was heißt das?", listening.text());
        }
    }

    @Test
    void theWaitingRecordingKeepsOnlyTheLastSeconds() throws Exception {
        try (OpenListening listening = listening(false)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Ein langer Vortrag.");
            feed(listening, LOUD, 20000);

            assertTrue(take.soFar().length <= Ear.RATE * (OpenGate.LOOK_MILLIS + 600) / 1000, "" + take.soFar().length);
        }
    }

    @Test
    void mutedTheUserTalksIntoTheVoiceWithoutInterruptingIt() throws Exception {
        try (OpenListening listening = listening(true)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Europäische Zentralbank lässt die Leitzinsen unverändert.");
            muted.set(true);
            understood.set("Stopp, kannst du mir mal den Kaffee rüberreichen?");

            assertTrue(feed(listening, LOUD, 3000));
            Thread.sleep(50);

            assertFalse(gate.started());
            assertTrue(interrupting.isEmpty());
            assertEquals(0, silenced.get());
            assertTrue(soFar.stream().allMatch(String::isEmpty));
        }
    }

    @Test
    void aSentenceBegunBeforeMutingIsThrownAway() throws Exception {
        try (OpenListening listening = listening(true)) {
            understood.set("Verkauf bitte alle");
            feed(listening, QUIET, 400);
            assertTrue(feed(listening, LOUD, 1200));
            until(() -> soFar.contains("Verkauf bitte alle"));

            muted.set(true);
            understood.set("Verkauf bitte alle, nein warte, Schatz, wo ist der Schlüssel?");
            assertTrue(feed(listening, LOUD, 1500));
            // The pause that would have ended the turn, and far longer than anybody is waited for.
            assertTrue(feed(listening, QUIET, 9000));

            assertFalse(gate.started());
            assertEquals("", soFar.get(soFar.size() - 1));
            assertEquals(0, take.soFar().length);

            muted.set(false);
            understood.set("Wie steht der Dax?");
            assertTrue(feed(listening, QUIET, 400));
            assertTrue(feed(listening, LOUD, 1500));
            assertFalse(feed(listening, QUIET, 1000));
            assertEquals("Wie steht der Dax?", listening.text());
        }
    }

    @Test
    void hangingUpEndsListeningAlsoWhileMuted() throws Exception {
        try (OpenListening listening = listening(true)) {
            muted.set(true);
            assertTrue(feed(listening, LOUD, 500));
            gate.end();
            assertFalse(feed(listening, LOUD, 40));
            assertEquals("", listening.text());
        }
    }

    @Test
    void aReadingThatFailsDoesNotMakeHermesDeafForTheRestOfItsAnswer() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        take.begin(Ear.RATE);
        OpenListening.Recogniser failingOnce = audio -> {
            if (asked.getAndIncrement() == 0) throw new java.io.IOException("whisper.cpp antwortet mit HTTP 500");
            return understood.get();
        };
        try (OpenListening listening = new OpenListening(gate, take, own, failingOnce, failingOnce, soFar::add,
                interrupting::add, 5, muted::get)) {
            feed(listening, QUIET, 400);
            own.begins();
            own.saying("Die Europäische Zentralbank lässt die Leitzinsen unverändert.");
            understood.set("Zentralbank lässt die Leitzinsen Stopp, warte mal bitte");

            feed(listening, LOUD, 2000);
            until(() -> !interrupting.isEmpty());

            assertTrue(silenced.get() >= 1);
        }
    }
}
