package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenGateTest {
    private static final double QUIET = 0.002, LOUD = 0.15;

    private static SpeechGate.Verdict feed(OpenGate gate, double level, int millis, boolean sounding, boolean busy) {
        SpeechGate.Verdict verdict = SpeechGate.Verdict.CONTINUE;
        for (int elapsed = 0; elapsed < millis && verdict == SpeechGate.Verdict.CONTINUE; elapsed += 20) {
            verdict = gate.accept(level, 20, sounding, busy);
        }
        return verdict;
    }

    @Test
    void whileHermesIsSilentTheTurnBeginsWithSpeechAndEndsWithThePause() {
        OpenGate gate = new OpenGate(900, 20000, 60000);

        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 600, false, false));
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 2000, false, false));
        assertTrue(gate.started());
        assertFalse(gate.overOwnVoice());
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 880, false, false));
        assertEquals(SpeechGate.Verdict.SPOKEN, feed(gate, QUIET, 40, false, false));
    }

    @Test
    void theOwnVoiceInTheMicrophoneBeginsNoTurnHoweverLoud() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, true);

        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 8000, true, true));

        assertFalse(gate.started());
        assertTrue(gate.worthALook());
        assertEquals(OpenGate.LOOK_MILLIS, gate.keepMillis());
    }

    @Test
    void aQuietMicrophoneWhileTheVoiceSoundsIsNotWorthALook() {
        // Headphones: the microphone does not hear the voice, and nobody says anything.
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, true);
        feed(gate, QUIET, 3000, true, true);

        assertFalse(gate.worthALook());
    }

    @Test
    void wordsUnderstoodWhileTheVoiceSoundsBeginTheTurn() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, true);
        feed(gate, LOUD, 2000, true, true);

        gate.bargeIn();

        assertTrue(gate.started());
        assertTrue(gate.overOwnVoice());
        assertFalse(gate.worthALook());
        // The voice has fallen silent; the user speaks on and then pauses.
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 1500, false, false));
        assertEquals(SpeechGate.Verdict.SPOKEN, feed(gate, QUIET, 900, false, false));
    }

    @Test
    void waitingForTheFirstWordCountsOnlyWhileHermesHasNothingToSay() {
        OpenGate gate = new OpenGate(900, 2000, 60000);

        // The model thinks, then the voice speaks: nobody is waiting for the user.
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 5000, false, true));
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 5000, true, true));
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 1980, false, false));
        assertEquals(SpeechGate.Verdict.SILENT, feed(gate, QUIET, 40, false, false));
    }

    @Test
    void theEchoOfTheLastWordDoesNotBeginATurnOnceTheVoiceHasEnded() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, true);
        feed(gate, LOUD, 3000, true, true);

        // Loud up to the last frame that still counts as the voice; then the room is quiet.
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 1000, false, false));

        assertFalse(gate.started());
        assertEquals(OpenGate.LEAD_MILLIS, gate.keepMillis());
    }

    @Test
    void aTurnThatBeginsRightAfterTheVoiceMayStartWithItsLastWords() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, true);
        feed(gate, LOUD, 3000, true, true);
        feed(gate, LOUD, 200, false, false);

        assertTrue(gate.started());
        assertTrue(gate.overOwnVoice());
    }

    @Test
    void whatWasNoTurnLeavesTheGateWaitingForTheNext() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, false);
        feed(gate, LOUD, 300, false, false);
        assertEquals(SpeechGate.Verdict.SPOKEN, feed(gate, QUIET, 1000, false, false));

        gate.again();

        assertFalse(gate.started());
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 1000, false, false));
        assertTrue(gate.started());
    }

    @Test
    void endingByHandDoesNotWaitForThePause() {
        OpenGate gate = new OpenGate(900, 20000, 60000);
        feed(gate, QUIET, 400, false, false);
        feed(gate, LOUD, 1000, false, false);
        gate.end();

        assertEquals(SpeechGate.Verdict.SPOKEN, gate.accept(LOUD, 20, false, false));
        assertTrue(gate.endedByHand());
    }
}
