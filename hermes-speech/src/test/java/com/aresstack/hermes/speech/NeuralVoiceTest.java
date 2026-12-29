package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeuralVoiceTest {
    @Test
    void sendsUmlautsAndQuotesAsPlainAscii() {
        assertEquals("\"Sch\\u00f6n, \\\"gr\\u00fcn\\\" \\\\ fertig\\u000a\"",
                NeuralVoice.json("Schön, \"grün\" \\ fertig\n"));
    }

    @Test
    void isSimplyAbsentWithoutItsPythonEnvironment(@TempDir Path home) throws Exception {
        NeuralVoice voice = new NeuralVoice(home, "de", null, new Downloads());
        assertFalse(voice.installed());
        assertFalse(voice.ready());
        assertTrue(voice.describe().contains("nicht installiert"));

        Files.createDirectories(home.resolve("venv/Scripts"));
        Files.writeString(home.resolve("venv/Scripts/python.exe"), "x");
        Files.createDirectories(home.resolve("venv/Lib/site-packages/chatterbox"));

        assertTrue(voice.installed());
        assertFalse(voice.ready());
    }

    @Test
    void speaksWithItsOwnVoiceUnlessARecordingIsNamed(@TempDir Path home) throws Exception {
        Files.writeString(home.resolve("reference-de.flac"), "x"); // a leftover must not change the voice
        assertEquals(null, new NeuralVoice(home, "de", null, new Downloads()).reference());

        Path own = home.resolve("meine-stimme.wav");
        assertEquals(own, new NeuralVoice(home, "de", own, new Downloads()).reference());
    }

    @Test
    void theServerScriptShipsWithTheProgram() {
        assertNotNull(NeuralVoice.class.getResource("chatterbox_server.py"));
    }
}
