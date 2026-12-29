package com.aresstack.aitrader.adapter.avatar;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The figure is really drawn: needs a display with OpenGL, as the interactive tests have. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AvatarStageTest {
    private static final int WIDTH = AvatarStage.WIDTH;
    private static final int HEIGHT = AvatarStage.HEIGHT;

    @org.junit.jupiter.api.AfterAll
    static void endEngine() {
        AvatarStage.shutdown();
    }

    /** The picture drawn for a pose, as a copy; skips the test where this machine has no OpenGL. */
    private static byte[] picture(Pose pose) throws Exception {
        byte[] copy = new byte[WIDTH * HEIGHT * 4];
        AtomicInteger pictures = new AtomicInteger();
        CountDownLatch enough = new CountDownLatch(1);
        AvatarStage stage;
        try {
            stage = AvatarStage.open("avatars/politik.glb", seconds -> pose, (bgra, width, height) -> {
                assertEquals(WIDTH, width);
                assertEquals(HEIGHT, height);
                if (pictures.incrementAndGet() == 3) {
                    ByteBuffer view = bgra.duplicate();
                    view.get(copy);
                    enough.countDown();
                }
            });
        } catch (AvatarUnavailableException noOpenGl) {
            assumeTrue(false, noOpenGl.getMessage());
            return copy;
        }
        try {
            assertTrue(enough.await(20, TimeUnit.SECONDS), "pictures keep coming");
        } finally {
            stage.close();
        }
        return copy;
    }

    private static int alpha(byte[] picture, int x, int y) {
        return picture[(y * WIDTH + x) * 4 + 3] & 0xff;
    }

    @Test
    void figureStandsOnATransparentGround() throws Exception {
        byte[] picture = picture(Pose.REST);
        assertEquals(0, alpha(picture, 2, 2), "the corner is see-through");
        assertEquals(255, alpha(picture, WIDTH / 2, HEIGHT / 3), "the face is not");
        assertEquals(255, alpha(picture, WIDTH / 2, HEIGHT - 6), "the figure stands on the lower edge");
        assertEquals(0, alpha(picture, WIDTH / 2, 1), "rows run from the top: above the hair is nothing");
    }

    @Test
    void faceShapesAndHeadChangeThePicture() throws Exception {
        byte[] rest = picture(Pose.REST);
        float[] wideOpen = new float[Mouth.values().length];
        wideOpen[Mouth.AA.ordinal()] = 1;
        byte[] speaking = picture(new Pose(0, 0, 0, 0, 0.6f, wideOpen));
        byte[] turned = picture(new Pose(0.35f, 0, 0, 0, 0, new float[Mouth.values().length]));
        assertNotEquals(0, differing(rest, speaking), "an open mouth is drawn");
        assertTrue(differing(rest, turned) > differing(rest, speaking), "a turned head changes more than a mouth");
    }

    @Test
    void aNewFigureTakesThePlaceOfTheOneBeforeAndASleepingEngineDrawsNothing() throws Exception {
        AtomicInteger firstPictures = new AtomicInteger();
        AvatarStage first;
        try {
            first = AvatarStage.open("avatars/politik.glb", s -> Pose.REST,
                    (bgra, w, h) -> firstPictures.incrementAndGet());
        } catch (AvatarUnavailableException noOpenGl) {
            assumeTrue(false, noOpenGl.getMessage());
            return;
        }
        AtomicInteger secondPictures = new AtomicInteger();
        AvatarStage second = AvatarStage.open("avatars/politik.glb", s -> Pose.REST,
                (bgra, w, h) -> secondPictures.incrementAndGet());
        assertTrue(!first.isOpen() && second.isOpen());
        int before = firstPictures.get();
        Thread.sleep(400);
        assertEquals(before, firstPictures.get(), "the replaced figure gets no more pictures");
        // A machine without a graphics card needs longer for the first pictures of a freshly loaded figure.
        for (int waited = 0; secondPictures.get() <= 3 && waited < 10_000; waited += 100) {
            Thread.sleep(100);
        }
        assertEquals(before, firstPictures.get(), "the replaced figure still gets no pictures");
        assertTrue(secondPictures.get() > 3, "the new one does");
        second.close();
        // A picture that was being drawn when the figure left may still arrive; on a slow machine that takes a while.
        int asleep = -1;
        for (int waited = 0; asleep != secondPictures.get() && waited < 10_000; waited += 500) {
            asleep = secondPictures.get();
            Thread.sleep(500);
        }
        Thread.sleep(400);
        assertEquals(asleep, secondPictures.get(), "nothing is drawn while no figure is on stage");
    }

    @Test
    void aFigureThatComesBackLooksAsBefore() throws Exception {
        byte[] first = picture(Pose.REST);
        byte[] again = picture(Pose.REST);
        assertEquals(0, differing(first, again));
        // What lies in front hides what lies behind: where the scarf covers the chest, the scarf's amber is seen.
        int i = ((HEIGHT * 3 / 4) * WIDTH + WIDTH / 2) * 4;
        assertTrue((again[i + 2] & 0xff) > (again[i] & 0xff) + 40, "amber scarf in front of the blue jacket");
    }

    private static int differing(byte[] one, byte[] other) {
        int count = 0;
        for (int i = 0; i < one.length; i += 4) {
            if (Math.abs((one[i + 1] & 0xff) - (other[i + 1] & 0xff)) > 12) count++;
        }
        return count;
    }
}
