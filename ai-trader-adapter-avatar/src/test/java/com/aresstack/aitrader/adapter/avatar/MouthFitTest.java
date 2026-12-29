package com.aresstack.aitrader.adapter.avatar;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MouthFitTest {
    private static final int RATE = 16000;

    /** Pieces of sound in a row: "v0.4" a voiced stretch, "h0.2" a hiss, "s0.3" silence, each with its seconds. */
    private static Sound sound(String... pieces) {
        int length = 0;
        for (String piece : pieces) length += (int) (Double.parseDouble(piece.substring(1)) * RATE);
        short[] samples = new short[length];
        Random noise = new Random(7);
        int at = 0;
        for (String piece : pieces) {
            int count = (int) (Double.parseDouble(piece.substring(1)) * RATE);
            for (int i = at; i < at + count; i++) {
                samples[i] = switch (piece.charAt(0)) {
                    case 'v' -> (short) (Math.sin(2 * Math.PI * 180 * i / RATE) * 12000);
                    case 'h' -> (short) (noise.nextGaussian() * 2500);
                    default -> 0;
                };
            }
            at += count;
        }
        return new Sound(RATE, samples);
    }

    private static LipSync.Cue at(List<LipSync.Cue> cues, double seconds) {
        return cues.stream().filter(cue -> cue.start() <= seconds && seconds < cue.end()).findFirst().orElse(null);
    }

    @Test
    void theMouthIsShutInEverySilenceAndMovesWhereTheVoiceSounds() {
        List<LipSync.Cue> cues = MouthFit.of("Ja, ja.", sound("s0.3", "v0.4", "s0.5", "v0.4", "s0.2"));

        assertEquals(null, at(cues, 0.15).mouth(), "before the first word");
        assertEquals(Mouth.AA, at(cues, 0.6).mouth(), "first word");
        assertEquals(null, at(cues, 0.95).mouth(), "the pause at the comma, as long as the voice makes it");
        assertEquals(null, at(cues, 0.8).mouth());
        assertEquals(null, at(cues, 1.1).mouth());
        assertEquals(Mouth.AA, at(cues, 1.5).mouth(), "second word");
        assertEquals(null, at(cues, 1.75).mouth(), "after the last word");
    }

    @Test
    void theShapesEndWhenTheSoundDoesHoweverFastTheVoiceSpeaks() {
        String sentence = "Die Europäische Zentralbank hat die Leitzinsen gesenkt.";
        for (double seconds : new double[]{1.2, 3, 7}) {
            List<LipSync.Cue> cues = MouthFit.of(sentence, sound("v" + seconds, "s0.2"));
            assertEquals(seconds + 0.2, cues.get(cues.size() - 1).end(), 0.011);
            assertEquals(null, cues.get(cues.size() - 1).mouth());
            long shapes = cues.stream().filter(cue -> cue.mouth() != null).count();
            assertTrue(shapes > 25, "nearly all sounds of the sentence are there at " + seconds + " s: " + shapes);
        }
    }

    @Test
    void aHissingSoundFallsOnTheHiss() {
        // "Aas": the voice hums the vowel and then hisses.
        List<LipSync.Cue> cues = MouthFit.of("Aas", sound("v0.4", "h0.3"));

        assertEquals(LipSync.Kind.VOWEL, at(cues, 0.2).kind());
        assertEquals(LipSync.Kind.HISS, at(cues, 0.55).kind());
        LipSync.Cue hiss = at(cues, 0.55);
        assertEquals(0.4, hiss.start(), 0.03, "the hiss begins where it is heard");
    }

    @Test
    void shapesFollowEachOtherWithoutGapsFromTheStartOfTheSound() {
        List<LipSync.Cue> cues = MouthFit.of("Die Zinsen steigen, sagt die Notenbank.", sound("s0.1", "v1.2", "s0.3", "v1.1"));

        assertEquals(0, cues.get(0).start());
        for (int i = 1; i < cues.size(); i++) assertEquals(cues.get(i - 1).end(), cues.get(i).start(), 1e-9);
    }

    @Test
    void aSoftlySpokenSoundOpensTheMouthLess() {
        Sound loudThenSoft = sound("v0.5", "s0.3", "v0.5");
        for (int i = (int) (0.8 * RATE); i < loudThenSoft.samples().length; i++) loudThenSoft.samples()[i] /= 12;
        List<LipSync.Cue> cues = MouthFit.of("Ja, ja.", loudThenSoft);

        assertTrue(at(cues, 0.35).weight() > at(cues, 1.15).weight() + 0.1);
    }

    @Test
    void moreSoundsThanTheVoiceHadTimeForStillEndWithTheSound() {
        List<LipSync.Cue> cues = MouthFit.of("Donaudampfschifffahrtsgesellschaftskapitän", sound("v0.1"));

        assertTrue(cues.get(cues.size() - 1).end() <= 0.1 + 1e-9);
    }

    @Test
    void silenceOrNothingToSayMovesNothing() {
        assertTrue(MouthFit.of("Ja.", sound("s1.0")).isEmpty());
        assertTrue(MouthFit.of("…", sound("v1.0")).isEmpty());
        assertTrue(MouthFit.of("Ja.", null).isEmpty());
        assertTrue(MouthFit.of("Ja.", new Sound(16000, new short[0])).isEmpty());
    }

    @Test
    void aLongSentenceIsFittedInTheBlinkOfAnEye() {
        String sentence = "Die Rendite der zehnjährigen Bundesanleihe fällt, während der Dollar zum Euro leicht zulegt. "
                .repeat(4);
        Sound sound = sound("v6", "s0.3", "v6", "s0.3", "v6", "s0.3", "v6");
        MouthFit.of(sentence, sound);
        long started = System.nanoTime();
        MouthFit.of(sentence, sound);
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertTrue(millis < 400, "the sound waits for this: " + millis + " ms");
    }
}
