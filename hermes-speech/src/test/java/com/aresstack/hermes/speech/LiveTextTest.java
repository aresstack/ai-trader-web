package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveTextTest {
    private static void await(java.util.function.BooleanSupplier reached) throws InterruptedException {
        long end = System.currentTimeMillis() + 5_000;
        while (!reached.getAsBoolean() && System.currentTimeMillis() < end) Thread.sleep(5);
        assertTrue(reached.getAsBoolean());
    }

    @Test
    void saysWhatIsUnderstoodWhileTheRecordingGrowsAndEveryTextOnlyOnce() throws Exception {
        AtomicInteger seconds = new AtomicInteger(1);
        List<String> said = new CopyOnWriteArrayList<>();
        // A recogniser that understands one more word with every second of sound.
        try (LiveText live = new LiveText(() -> new float[seconds.get() * Ear.RATE], () -> true,
                audio -> String.join(" ", List.of("eins", "zwei", "drei").subList(0, audio.length / Ear.RATE)),
                said::add, 5)) {
            await(() -> said.equals(List.of("eins")));
            Thread.sleep(60); // no new sound: nothing is recognised or said again
            assertEquals(List.of("eins"), said);
            seconds.set(2);
            await(() -> said.equals(List.of("eins", "eins zwei")));
            seconds.set(3);
            await(() -> said.equals(List.of("eins", "eins zwei", "eins zwei drei")));
        }
    }

    @Test
    void staysQuietUntilTheSpeakerHasStarted() throws Exception {
        AtomicBoolean speaking = new AtomicBoolean();
        AtomicInteger readings = new AtomicInteger();
        List<String> said = new CopyOnWriteArrayList<>();
        try (LiveText live = new LiveText(() -> new float[Ear.RATE], speaking::get, audio -> {
            readings.incrementAndGet();
            return "Guten Morgen";
        }, said::add, 5)) {
            Thread.sleep(80);
            assertEquals(0, readings.get(), "Whisper invents sentences for silence");
            speaking.set(true);
            await(() -> said.equals(List.of("Guten Morgen")));
        }
    }

    @Test
    void nothingIsSaidAfterItWasClosed() throws Exception {
        AtomicBoolean reading = new AtomicBoolean();
        List<String> said = new CopyOnWriteArrayList<>();
        LiveText live = new LiveText(() -> new float[Ear.RATE], () -> true, audio -> {
            reading.set(true);
            Thread.sleep(10_000); // a reading that is still running when the recording ends
            return "zu spät";
        }, said::add, 5);
        await(reading::get);

        live.close();

        assertTrue(said.isEmpty());
    }

    @Test
    void aFailingRecogniserEndsThePreviewQuietly() throws Exception {
        AtomicInteger readings = new AtomicInteger();
        try (LiveText live = new LiveText(() -> new float[Ear.RATE * (1 + readings.get())], () -> true, audio -> {
            readings.incrementAndGet();
            throw new java.io.IOException("whisper.cpp antwortet nicht");
        }, text -> { }, 5)) {
            await(() -> readings.get() == 1);
            Thread.sleep(60);
            assertEquals(1, readings.get());
        }
    }

    @Test
    void whispersRemarksAboutNoiseAreNoText() {
        assertEquals("", LiveText.shown(" [BLANK_AUDIO] "));
        assertEquals("Guten Morgen", LiveText.shown("(Musik) Guten  Morgen [Lachen]"));
        assertEquals("", LiveText.shown(null));
    }

    @Test
    void aTakeGivesEverythingRecordedSoFarAtSixteenKilohertz() {
        Take take = new Take();
        take.begin(48000f);
        for (int i = 0; i < 48000 * 11; i++) take.add(0.25f); // more than the first ten seconds of room

        float[] soFar = take.soFar();

        assertEquals(16000 * 11, soFar.length);
        assertEquals(0.25f, soFar[soFar.length - 1], 1e-6);
        take.begin(16000f);
        assertEquals(0, take.soFar().length, "a second try with another rate starts empty");
    }
}
