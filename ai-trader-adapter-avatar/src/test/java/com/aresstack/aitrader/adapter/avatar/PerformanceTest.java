package com.aresstack.aitrader.adapter.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceTest {
    private static final double FRAME = 1 / 30.0;

    /** Plays a span of time frame by frame and returns the last pose. */
    private static Pose play(Performance performance, double from, double to, java.util.function.Consumer<Pose> each) {
        Pose pose = Pose.REST;
        for (double t = from; t < to; t += FRAME) {
            pose = performance.pose(t);
            if (each != null) each.accept(pose);
        }
        return pose;
    }

    @Test
    void atRestNothingMovesAndTheFigureReportsStill() {
        Performance performance = new Performance();
        Pose pose = play(performance, 0, 10, each -> {
            assertEquals(0, each.blink());
            assertEquals(0, each.turn());
            assertEquals(0, each.jaw());
        });
        assertEquals(0, pose.nod());
        assertTrue(performance.still());
    }

    @Test
    void listeningBlinksAndNodsButKeepsTheMouthShut() {
        Performance performance = new Performance();
        performance.mood(Mood.LISTENING);
        float[] most = new float[3];
        play(performance, 0, 20, pose -> {
            most[0] = Math.max(most[0], pose.blink());
            most[1] = Math.max(most[1], pose.nod());
            most[2] = Math.max(most[2], pose.jaw());
        });
        assertTrue(most[0] > 0.9, "blinks");
        assertTrue(most[1] > Math.toRadians(4), "nods");
        assertEquals(0, most[2], "mouth stays shut");
        assertFalse(performance.still());
    }

    @Test
    void thinkingLooksAside() {
        Performance performance = new Performance();
        performance.mood(Mood.THINKING);
        Pose pose = play(performance, 0, 3, null);
        assertTrue(Math.abs(pose.turn()) > Math.toRadians(6));
        assertEquals(0, pose.jaw());
    }

    /** A clock the test moves along with the frames it plays. */
    private final long[] nanos = {0};

    private Pose playHeard(Performance performance, double from, double to, java.util.function.Consumer<Pose> each) {
        Pose pose = Pose.REST;
        for (double t = from; t < to; t += FRAME) {
            nanos[0] = Math.round(t * 1e9);
            pose = performance.pose(t);
            if (each != null) each.accept(pose);
        }
        return pose;
    }

    /** Silence, a voiced stretch, silence: what a voice makes of one short word. */
    static Sound word(double silenceBefore, double voiced, double silenceAfter) {
        int rate = 16000;
        short[] samples = new short[(int) ((silenceBefore + voiced + silenceAfter) * rate)];
        int from = (int) (silenceBefore * rate);
        int to = from + (int) (voiced * rate);
        for (int i = from; i < to; i++) samples[i] = (short) (Math.sin(2 * Math.PI * 180 * i / rate) * 12000);
        return new Sound(rate, samples);
    }

    @Test
    void theMouthMovesWhileTheVoiceSoundsAndRestsInItsSilences() {
        Performance performance = new Performance(() -> nanos[0]);
        performance.mood(Mood.SPEAKING);
        performance.pose(0);
        performance.sounds("Mama kam.", word(0.5, 0.8, 0.6));

        float[] most = new float[4];
        playHeard(performance, 0, 0.4, pose -> most[0] = Math.max(most[0], pose.jaw()));
        assertEquals(0, most[0], "nothing is heard yet: the mouth stays shut");

        playHeard(performance, 0.4, 1.3, pose -> {
            most[1] = Math.max(most[1], pose.mouth(Mouth.MBP));
            most[2] = Math.max(most[2], pose.mouth(Mouth.AA));
        });
        assertTrue(most[1] > 0.5, "lips close for m");
        assertTrue(most[2] > 0.5, "mouth opens for a");

        playHeard(performance, 1.45, 1.9, pose -> most[3] = Math.max(most[3], pose.jaw()));
        assertTrue(most[3] < 0.02, "the voice has ended, the sound has not: the mouth is shut already");
    }

    @Test
    void theMouthClosesAtOnceWhenTheVoiceIsCutOff() {
        Performance performance = new Performance(() -> nanos[0]);
        performance.mood(Mood.SPEAKING);
        performance.pose(0);
        performance.sounds("Das ist eine sehr lange Antwort, die niemand mehr hören will.", word(0, 4, 0));
        float[] most = new float[2];
        playHeard(performance, 0, 1, pose -> most[0] = Math.max(most[0], pose.jaw()));
        assertTrue(most[0] > 0.2, "speaks");

        performance.silent();
        playHeard(performance, 1, 1.2, null);
        playHeard(performance, 1.2, 4, pose -> most[1] = Math.max(most[1], pose.jaw()));
        assertTrue(most[1] < 0.01, "not one more movement of the mouth");
    }

    @Test
    void aSentenceThatSoundsKeepsTheFigureDrawnAlsoAtRest() {
        Performance performance = new Performance(() -> nanos[0]);
        performance.pose(0);
        performance.sounds("Mama kam.", word(0, 3, 0));
        playHeard(performance, 0, 2, null);
        assertFalse(performance.still());

        Pose after = playHeard(performance, 2, 5, null);
        assertEquals(0, after.jaw());
        assertTrue(performance.still(), "the sound is over");
    }

    @Test
    void theNextSentenceTakesTheMouthOver() {
        Performance performance = new Performance(() -> nanos[0]);
        performance.pose(0);
        performance.sounds("Oho.", word(0, 2, 0));
        playHeard(performance, 0, 1, null);
        performance.silent();
        nanos[0] = Math.round(1.0 * 1e9);
        performance.sounds("Mama.", word(0, 1, 0));
        float[] most = new float[2];
        playHeard(performance, 1, 1.2, pose -> most[0] = Math.max(most[0], pose.mouth(Mouth.AA)));
        playHeard(performance, 1.2, 2, pose -> {
            most[0] = Math.max(most[0], pose.mouth(Mouth.AA));
            most[1] = Math.max(most[1], pose.mouth(Mouth.OO));
        });
        assertTrue(most[0] > 0.5, "a of the new sentence");
        assertTrue(most[1] < 0.3, "no o of the old one");
    }

    @Test
    void afterTheConversationTheFigureComesToRestAndStandsStill() {
        Performance performance = new Performance();
        performance.mood(Mood.THINKING);
        play(performance, 0, 3, null);
        performance.mood(Mood.REST);
        assertFalse(performance.still());
        Pose pose = play(performance, 3, 7, null);
        assertTrue(Math.abs(pose.turn()) < 0.003);
        assertEquals(0, pose.blink());
        assertTrue(performance.still());
    }

    @Test
    void formattingAndAddressesAreNotMouthed() {
        assertEquals("Wichtig: siehe   hier", Performance.readable("**Wichtig**: siehe https://example.org/x hier"));
    }
}
