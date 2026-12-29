package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeechGateTest {
    private static final double QUIET = 0.002, LOUD = 0.15;

    private static SpeechGate.Verdict feed(SpeechGate gate, double level, int millis) {
        SpeechGate.Verdict verdict = SpeechGate.Verdict.CONTINUE;
        for (int elapsed = 0; elapsed < millis && verdict == SpeechGate.Verdict.CONTINUE; elapsed += 20) {
            verdict = gate.accept(level, 20);
        }
        return verdict;
    }

    @Test
    void endsAfterThePauseThatFollowsSpeech() {
        SpeechGate gate = new SpeechGate(1500, 12000, 40000);

        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 600));
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 2000));
        assertTrue(gate.started());
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 1400));
        assertEquals(SpeechGate.Verdict.SPOKEN, feed(gate, QUIET, 200));
    }

    @Test
    void endingByHandDoesNotWaitForThePause() {
        SpeechGate gate = new SpeechGate(1500, 12000, 40000);
        feed(gate, QUIET, 400);
        feed(gate, LOUD, 1000);
        gate.end();

        assertEquals(SpeechGate.Verdict.SPOKEN, gate.accept(LOUD, 20));
    }

    @Test
    void endingByHandBeforeAnyoneSpokeLeavesNothingToRecognise() {
        SpeechGate gate = new SpeechGate(1500, 12000, 40000);
        feed(gate, QUIET, 400);
        gate.end();

        assertEquals(SpeechGate.Verdict.SILENT, gate.accept(QUIET, 20));
        assertFalse(gate.started());
    }

    @Test
    void aShortBreathInsideTheAnswerDoesNotEndIt() {
        SpeechGate gate = new SpeechGate(1500, 12000, 40000);
        feed(gate, QUIET, 400);
        feed(gate, LOUD, 1000);

        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, QUIET, 800));
        assertEquals(SpeechGate.Verdict.CONTINUE, feed(gate, LOUD, 1000));
        assertEquals(SpeechGate.Verdict.SPOKEN, feed(gate, QUIET, 1600));
    }

    @Test
    void givesUpWhenNobodyStartsSpeaking() {
        SpeechGate gate = new SpeechGate(1500, 3000, 40000);

        assertEquals(SpeechGate.Verdict.SILENT, feed(gate, QUIET, 3200));
        assertFalse(gate.started());
        assertEquals(QUIET, gate.loudest(), 1e-9);
        assertTrue(gate.threshold() > gate.loudest());
    }

    @Test
    void aSingleClickIsNotSpeech() {
        SpeechGate gate = new SpeechGate(1500, 3000, 40000);
        feed(gate, QUIET, 400);
        feed(gate, LOUD, 40);

        assertEquals(SpeechGate.Verdict.SILENT, feed(gate, QUIET, 3000));
        assertFalse(gate.started());
    }

    @Test
    void stopsWhenTheTimeIsUp() {
        SpeechGate gate = new SpeechGate(1500, 3000, 5000);
        feed(gate, QUIET, 400);

        assertEquals(SpeechGate.Verdict.FULL, feed(gate, LOUD, 6000));
    }

    @Test
    void steadyRoomNoiseIsNotSpeech() {
        SpeechGate gate = new SpeechGate(1500, 3000, 40000);

        assertEquals(SpeechGate.Verdict.SILENT, feed(gate, 0.02, 3200));
    }
}
