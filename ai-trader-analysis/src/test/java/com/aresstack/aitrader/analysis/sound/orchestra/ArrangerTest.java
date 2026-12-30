package com.aresstack.aitrader.analysis.sound.orchestra;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArrangerTest {
    private static Sentence sentence(String name, int length) {
        return new Sentence(name, List.of(new Tone(Track.WITNESS, 0, 60, 70, length)));
    }

    @Test void oneSentenceAtATimeTheWeightierFirstWithAPauseBetween() {
        Arranger arranger = new Arranger();
        arranger.offer(sentence("light", 1000), "a", 10, 0, 20_000, 0);
        arranger.offer(sentence("heavy", 2000), "b", 50, 0, 20_000, 0);
        assertEquals("heavy", arranger.next(0).name());
        assertTrue(arranger.sounding(1999));
        assertFalse(arranger.sounding(2000));
        assertNull(arranger.next(4900), "the pause after a sentence");
        assertEquals("light", arranger.next(5000).name());
        assertNull(arranger.next(10_000));
    }

    @Test void whatWaitedTooLongIsDroppedAndNothingIsSaidTwiceInARow() {
        Arranger arranger = new Arranger();
        arranger.offer(sentence("long", 5000), "a", 50, 0, 20_000, 60_000);
        arranger.offer(sentence("late", 500), "b", 10, 0, 3_000, 0);
        assertEquals("long", arranger.next(0).name());
        assertNull(arranger.next(6_000), "it was only worth saying for three seconds");
        arranger.offer(sentence("long", 5000), "a", 50, 30_000, 20_000, 60_000);
        assertNull(arranger.next(30_000), "the same thing within a minute");
        arranger.offer(sentence("long", 5000), "a", 50, 61_000, 20_000, 60_000);
        assertEquals("long", arranger.next(61_000).name());
        assertTrue(arranger.busy(61_500));
    }

    @Test void anEmptySentenceIsNothing() {
        Arranger arranger = new Arranger();
        arranger.offer(Sentence.empty("nothing"), "a", 50, 0, 20_000, 0);
        assertFalse(arranger.busy(0));
        assertEquals(1000 + 300 + 500, sentence("a", 1000).then(sentence("b", 500), 300).length());
        assertEquals(1000, sentence("a", 1000).then(Sentence.empty("b"), 300).length(), "no pause for nothing");
    }
}
