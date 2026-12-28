package com.aresstack.aitrader.adapter.avatar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LipSyncTest {
    private static List<Mouth> shapes(String text) {
        return LipSync.of(text).stream().map(LipSync.Cue::mouth).toList();
    }

    @Test
    void lipsCloseForMAndOpenWideForA() {
        assertEquals(List.of(Mouth.MBP, Mouth.AA, Mouth.MBP, Mouth.AA), shapes("Mama"));
    }

    @Test
    void germanSpellingsAreOneSound() {
        // sch, ie and the w that is spoken at the teeth.
        assertEquals(List.of(Mouth.OO, Mouth.EE, Mouth.UH), shapes("schien"));
        assertEquals(List.of(Mouth.FV, Mouth.AA, Mouth.UH, Mouth.UH), shapes("Wasser"));
        assertEquals(List.of(Mouth.AA, Mouth.OO, Mouth.FV), shapes("auf"));
    }

    @Test
    void sentenceEndIsAPauseWithAClosedMouth() {
        List<LipSync.Cue> cues = LipSync.of("Ja. Nein");
        LipSync.Cue pause = cues.get(2);
        assertNull(pause.mouth());
        assertTrue(pause.end() - pause.start() >= 0.4, "full stop and blank are one pause");
    }

    @Test
    void cuesFollowEachOtherWithoutGaps() {
        List<LipSync.Cue> cues = LipSync.of("Die Zinsen steigen, sagt die Notenbank.");
        for (int i = 1; i < cues.size(); i++) assertEquals(cues.get(i - 1).end(), cues.get(i).start(), 1e-9);
    }

    @Test
    void speaksAtTheTempoOfACalmVoice() {
        // About 15 syllables; a calm German voice needs between two and four seconds.
        double seconds = LipSync.seconds("Die Europäische Zentralbank hat die Leitzinsen gesenkt.");
        assertTrue(seconds > 2 && seconds < 4.5, "took " + seconds);
    }

    @Test
    void nothingToSayGivesNothing() {
        assertTrue(LipSync.of("").isEmpty());
        assertTrue(LipSync.of(" ... ").isEmpty());
        assertTrue(LipSync.of(null).isEmpty());
    }
}
