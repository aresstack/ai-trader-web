package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeechTest {
    private static long files(Path home) throws Exception {
        try (Stream<Path> all = Files.walk(home)) {
            return all.filter(Files::isRegularFile).count();
        }
    }

    @Test
    void openingAndWarmingUpFetchNothingOnAMachineThatHasNothing(@TempDir Path home) throws Exception {
        try (Speech speech = Speech.open(Speech.Settings.usual(home.resolve("hermes")))) {
            speech.warmUp();
            assertTrue(speech.catalogue().contains("\"name\":\"orpheus\""), speech.catalogue());

            assertTrue(Files.isDirectory(home.resolve("hermes")));
            assertEquals("", speech.downloads().describe(), "nothing is on its way");
            assertEquals(0, files(home));
        }
    }

    @Test
    void usualSettingsAreHermesOwn() {
        Speech.Settings usual = Speech.Settings.usual();

        assertEquals(Path.of(System.getProperty("user.home"), ".hermes"), usual.home());
        assertEquals("de_DE-thorsten-high", usual.voice());
        assertEquals("large-v3", usual.whisperModel());
    }
}
