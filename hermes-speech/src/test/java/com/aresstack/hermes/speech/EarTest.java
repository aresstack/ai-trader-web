package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EarTest {
    private static void model(Path folder, int size) throws Exception {
        Files.createDirectories(folder);
        for (String file : new String[]{"config.json", "tokenizer.json", "vocab.json"}) {
            Files.writeString(folder.resolve(file), "{}");
        }
        Files.write(folder.resolve("model.safetensors"), new byte[size]);
    }

    @Test
    void keepsSixteenKilohertzAsItIs() {
        float[] samples = {0.1f, 0.2f, 0.3f};

        assertSame(samples, Ear.resample(samples, 16000f));
    }

    @Test
    void averagesAFasterMicrophoneDown() {
        float[] samples = new float[48000];
        java.util.Arrays.fill(samples, 0.5f);

        float[] result = Ear.resample(samples, 48000f);

        assertEquals(16000, result.length);
        assertEquals(0.5f, result[0], 1e-6);
        assertEquals(0.5f, result[15999], 1e-6);
    }

    @Test
    void usesTheWantedModelOnceItIsComplete(@TempDir Path home) throws Exception {
        model(home.resolve("own/whisper-large-v3-turbo"), 10);
        model(home.resolve("other/whisper-tiny-abc"), 99);
        Ear ear = new Ear(home.resolve("own"), home.resolve("other"), "large-v3-turbo", "de", new Downloads(), null, null);

        assertTrue(ear.installed());
        assertEquals(home.resolve("own/whisper-large-v3-turbo"), ear.model());
    }

    @Test
    void anIncompleteFolderIsNotAModel(@TempDir Path home) throws Exception {
        Files.createDirectories(home.resolve("whisper-tiny"));
        Files.writeString(home.resolve("whisper-tiny/config.json"), "{}");

        assertFalse(Ear.complete(home.resolve("whisper-tiny")));
    }
}
