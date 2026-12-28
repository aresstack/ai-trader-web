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

    @Test
    void speakingMovesTheMouthToTheSoundsAndStopsWhenAllIsSaid() {
        Performance performance = new Performance();
        performance.mood(Mood.SPEAKING);
        performance.pose(0);
        performance.says("Mama ");
        float[] before = {0};
        play(performance, 0, 0.5, pose -> before[0] = Math.max(before[0], pose.jaw()));
        assertEquals(0, before[0], "a sentence is only spoken once it is complete");

        performance.says("kam.");
        float[] most = new float[2];
        play(performance, 0.5, 3, pose -> {
            most[0] = Math.max(most[0], pose.mouth(Mouth.MBP));
            most[1] = Math.max(most[1], pose.mouth(Mouth.AA));
        });
        assertTrue(most[0] > 0.5, "lips close for m");
        assertTrue(most[1] > 0.5, "mouth opens for a");
        Pose after = play(performance, 3, 4, null);
        assertTrue(after.jaw() < 0.01 && after.mouth(Mouth.AA) < 0.01, "mouth rests after the sentence");
    }

    @Test
    void anAnswerThatEndsWithoutAFullStopIsStillSpoken() {
        Performance performance = new Performance();
        performance.mood(Mood.SPEAKING);
        performance.pose(0);
        performance.says("Mama kam");
        float[] most = {0};
        play(performance, 0, 3, pose -> most[0] = Math.max(most[0], pose.mouth(Mouth.AA)));
        assertTrue(most[0] > 0.5);
    }

    @Test
    void whatWasNotSaidIsDroppedWhenTheConversationMovesOn() {
        Performance performance = new Performance();
        performance.mood(Mood.SPEAKING);
        performance.pose(0);
        performance.says("Das ist eine sehr lange Antwort, die niemand mehr hören will.");
        play(performance, 0, 0.6, null);
        performance.mood(Mood.LISTENING);
        float[] most = {0};
        play(performance, 0.6, 1.2, null);
        play(performance, 1.2, 4, pose -> most[0] = Math.max(most[0], pose.jaw()));
        assertTrue(most[0] < 0.01);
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
