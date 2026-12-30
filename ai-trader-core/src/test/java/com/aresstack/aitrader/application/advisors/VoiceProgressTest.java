package com.aresstack.aitrader.application.advisors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoiceProgressTest {
    private static final AdvisorVoice.Sound SOUND = new AdvisorVoice.Sound(22_050, new short[1]);
    private long now;
    private final VoiceProgress progress = new VoiceProgress(() -> now);

    @Test
    void itSpeaksUntilTheLastSentenceIsOver() {
        assertFalse(progress.speaking(), "nothing to say yet");
        progress.handed("Erstens. Zweitens.\n");
        assertTrue(progress.speaking());
        progress.begins("Erstens.", SOUND);
        progress.ends();
        assertTrue(progress.speaking(), "one is left");
        progress.begins("Zweitens.", SOUND);
        assertTrue(progress.speaking());
        progress.ends();
        assertFalse(progress.speaking(), "the line break at the end is nothing to say");
        progress.handed("Drittens.");
        assertTrue(progress.speaking());
    }

    @Test
    void theSameSentenceTwiceIsSaidTwice() {
        progress.handed("Ja. Ja.");
        progress.begins("Ja.", SOUND);
        progress.ends();
        assertTrue(progress.speaking());
        progress.begins("Ja.", SOUND);
        progress.ends();
        assertFalse(progress.speaking());
    }

    @Test
    void brokenOffThereIsNothingLeftToSay() {
        progress.handed("Ein langer Satz.");
        progress.begins("Ein langer Satz.", SOUND);
        progress.reset();
        assertFalse(progress.speaking());
        progress.handed("Neu.");
        assertTrue(progress.speaking());
    }

    @Test
    void aVoiceThatTellsNothingIsNotWaitedForForever() {
        progress.handed("Ein Satz.");
        now += 14_000;
        assertTrue(progress.speaking(), "it may still be getting ready");
        now += 2_000;
        assertFalse(progress.speaking());

        progress.handed("Noch ein Satz.");
        progress.begins("Noch ein Satz.", null);
        now += 1_000;
        assertTrue(progress.speaking());
        now += 1_000;
        assertFalse(progress.speaking(), "a voice that tells only the beginning is taken to be through after a while");
    }
}
