package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnVoiceTest {
    private final AtomicLong now = new AtomicLong(5_000_000_000L);
    private final AtomicInteger silenced = new AtomicInteger();
    private final OwnVoice own = new OwnVoice(now::get, silenced::incrementAndGet);

    @Test
    void nothingSoundsBeforeTheFirstSentenceAndAMomentAfterTheLast() {
        assertFalse(own.sounding());
        own.begins();
        assertTrue(own.busy());
        assertFalse(own.sounding()); // the text is still on its way

        own.saying("Guten Morgen.");
        assertTrue(own.sounding());

        own.ends();
        assertFalse(own.busy());
        assertTrue(own.sounding()); // the room still carries the last word
        now.addAndGet(OwnVoice.TAIL_NANOS);
        assertFalse(own.sounding());
    }

    @Test
    void whatWasSaidLatelyIsKnownForTheEar() {
        own.begins();
        own.saying("Eins.");
        now.addAndGet(2_000_000_000L);
        own.saying("Zwei.");

        assertEquals("Eins. Zwei.", own.recent());
        assertEquals("Zwei.", own.current());
    }

    @Test
    void cuttingSilencesTheLoudspeakerAndTellsTheSentence() {
        own.begins();
        own.saying("Die Zinsen bleiben.");

        assertEquals("Die Zinsen bleiben.", own.cut());
        assertEquals(1, silenced.get());
    }

    @Test
    void cuttingBeforeAnythingSoundedNamesNoSentence() {
        own.begins();
        own.saying("Alt.");
        own.ends();
        own.begins();

        assertEquals("", own.cut());
        assertEquals(1, silenced.get());
    }
}
