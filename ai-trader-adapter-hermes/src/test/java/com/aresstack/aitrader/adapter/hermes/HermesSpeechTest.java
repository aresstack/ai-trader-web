package com.aresstack.aitrader.adapter.hermes;

import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.aresstack.hermes.speech.Speech;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without sound: what the application does around the library. Nothing here speaks, listens or prepares a voice,
 * because that would fetch files; the library's own tests cover speaking and hearing.
 */
class HermesSpeechTest {
    @TempDir Path home;

    @AfterEach
    void switchOn() {
        System.clearProperty(HermesSpeech.SWITCH);
    }

    private HermesSpeech.Opening inTemporaryHome(AtomicInteger opened) {
        return () -> {
            opened.incrementAndGet();
            return Speech.open(Speech.Settings.usual(home.resolve("hermes")));
        };
    }

    private long files() throws IOException {
        try (Stream<Path> all = Files.walk(home)) {
            return all.filter(Files::isRegularFile).count();
        }
    }

    @Test
    void nothingIsOpenedBeforeSpeechIsNeeded() {
        AtomicInteger opened = new AtomicInteger();
        try (HermesSpeech speech = new HermesSpeech(inTemporaryHome(opened), 2, 5, 600)) {
            assertFalse(speech.stopListening(), "nothing listens");
            assertEquals(0, opened.get(), "asking whether something listens opens nothing");
        }
    }

    @Test
    void showsTheGeneratorsWithoutFetchingAnything() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HermesSpeech speech = new HermesSpeech(inTemporaryHome(opened), 2, 5, 600)) {
            List<VoiceGenerators.Generator> offered = speech.list();
            speech.list();

            assertEquals(List.of("orpheus", "qwen"), offered.stream().map(VoiceGenerators.Generator::name).toList());
            assertEquals(VoiceGenerators.State.MISSING, offered.get(0).state());
            assertTrue(offered.get(0).voices().contains("orpheus:Thomas"), offered.get(0).voices().toString());
            assertEquals(1, opened.get(), "the library is opened once and kept");
            assertEquals(0, files(), "showing the choice fetches nothing");
        }
    }

    @Test
    void switchedOffNothingIsOpened() {
        System.setProperty(HermesSpeech.SWITCH, "off");
        AtomicInteger opened = new AtomicInteger();
        try (HermesSpeech speech = new HermesSpeech(inTemporaryHome(opened), 2, 5, 600)) {
            speech.warmUp();
            assertThrows(AdvisorVoiceException.class, speech::speak);
            assertThrows(AdvisorVoiceException.class, speech::listen);
            assertThrows(AdvisorVoiceException.class, speech::list);
            assertEquals(0, opened.get());
        }
    }

    @Test
    void aLibraryThatCannotBeOpenedIsSaidToTheUser() {
        try (HermesSpeech speech = new HermesSpeech(() -> {
            throw new IOException("Zugriff verweigert");
        }, 2, 5, 600)) {
            AdvisorVoiceException said = assertThrows(AdvisorVoiceException.class, speech::speak);
            assertTrue(said.getMessage().contains("Zugriff verweigert"), said.getMessage());
        }
    }

    @Test
    void afterClosingNothingIsOpenedAgain() {
        AtomicInteger opened = new AtomicInteger();
        HermesSpeech speech = new HermesSpeech(inTemporaryHome(opened), 2, 5, 600);
        speech.close();

        assertThrows(AdvisorVoiceException.class, speech::list);
        assertEquals(0, opened.get());
    }

    private static byte[] wav(int rate, int channels, short... samples) {
        java.nio.ByteBuffer wav = java.nio.ByteBuffer.allocate(44 + samples.length * 2)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        wav.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + samples.length * 2);
        wav.put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16);
        wav.putShort((short) 1).putShort((short) channels).putInt(rate).putInt(rate * 2 * channels);
        wav.putShort((short) (2 * channels)).putShort((short) 16);
        wav.put(new byte[]{'d', 'a', 't', 'a'}).putInt(samples.length * 2);
        for (short sample : samples) wav.putShort(sample);
        return wav.array();
    }

    @Test
    void readsTheSoundOfASentenceOutOfTheVoicesWav() {
        com.aresstack.aitrader.application.advisors.AdvisorVoice.Sound sound =
                HermesSpeech.sound(wav(22050, 1, (short) 1, (short) -2, (short) 300));

        assertEquals(22050, sound.rate());
        assertEquals(List.of(1, -2, 300), List.of((int) sound.samples()[0], (int) sound.samples()[1], (int) sound.samples()[2]));
        assertEquals(3, sound.samples().length);
    }

    @Test
    void ofTwoChannelsTheFirstIsTheSound() {
        assertEquals(2, HermesSpeech.sound(wav(16000, 2, (short) 5, (short) 6, (short) 7, (short) 8)).samples().length);
        assertEquals(7, HermesSpeech.sound(wav(16000, 2, (short) 5, (short) 6, (short) 7, (short) 8)).samples()[1]);
    }

    @Test
    void whatIsNoWavHasNoSound() {
        assertEquals(null, HermesSpeech.sound(new byte[0]));
        assertEquals(null, HermesSpeech.sound(new byte[100]));
        assertEquals(null, HermesSpeech.sound(null));
    }

    @Test
    void readsTheLibrarysCatalogue() throws Exception {
        List<VoiceGenerators.Generator> generators = HermesSpeech.generators(new ObjectMapper().readTree("""
                {"usual":"de_DE-thorsten-high","generators":[
                  {"name":"orpheus","title":"Orpheus (Deutsch)","download":"etwa 2,4 GB","graphicsMemory":"etwa 3,5 GB",
                   "licence":"Apache 2.0","voices":["orpheus:Thomas","orpheus:Jana"],"state":"loading",
                   "steps":[{"label":"Orpheus-Modell","done":600,"total":2400,"finished":false}]},
                  {"name":"qwen","title":"Qwen3-TTS","download":"etwa 7,5 GB","graphicsMemory":"etwa 4,5 GB",
                   "licence":"Apache 2.0","voices":["qwen:Serena"],"state":"ready",
                   "steps":[{"label":"Qwen-Laufzeit","done":0,"total":-1,"finished":true,"error":"abgebrochen"}]}]}
                """));

        assertEquals(2, generators.size());
        assertEquals(VoiceGenerators.State.LOADING, generators.get(0).state());
        assertEquals(600, generators.get(0).steps().get(0).done());
        assertEquals(VoiceGenerators.State.READY, generators.get(1).state());
        assertEquals("abgebrochen", generators.get(1).steps().get(0).error());
        assertTrue(generators.get(1).usable());
    }
}
