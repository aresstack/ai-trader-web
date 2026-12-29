package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PronunciationTest {
    @Test
    void withoutAListTheTextIsSpokenAsWritten(@TempDir Path home) {
        assertEquals("Der Trader ist gestartet.",
                new Pronunciation(home.resolve("aussprache.txt")).apply("Der Trader ist gestartet."));
    }

    @Test
    void respellsWholeWordsInAnyCase(@TempDir Path home) throws Exception {
        Pronunciation list = new Pronunciation(home.resolve("aussprache.txt"));
        list.set("Trader", "Träider");

        assertEquals("Der Träider ist gestartet, die Träider auch.",
                list.apply("Der Trader ist gestartet, die TRADER auch."));
        assertEquals("Tradern und Daytrader bleiben.", list.apply("Tradern und Daytrader bleiben."));
    }

    @Test
    void theLongerEntryWins(@TempDir Path home) throws Exception {
        Pronunciation list = new Pronunciation(home.resolve("aussprache.txt"));
        list.set("Trading", "Träiding");
        list.set("Trading Desk", "Träiding Desk");

        assertEquals("Das Träiding Desk und das Träiding.", list.apply("Das Trading Desk und das Trading."));
    }

    @Test
    void aBlankSpellingRemovesTheWord(@TempDir Path home) throws Exception {
        Pronunciation list = new Pronunciation(home.resolve("aussprache.txt"));
        list.set("Build", "Bild");
        list.set("Build", "");

        assertEquals("Der Build ist durch.", list.apply("Der Build ist durch."));
        assertTrue(list.describe().contains("leer"));
    }

    @Test
    void anEditOfTheFileAppliesToTheNextSentence(@TempDir Path home) throws Exception {
        Path file = home.resolve("aussprache.txt");
        Pronunciation list = new Pronunciation(file);
        list.set("Build", "Bild");
        assertEquals("Der Bild.", list.apply("Der Build."));

        Files.writeString(file, "# von Hand geändert\nbuild=Billd\n");
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));

        assertEquals("Der Billd.", list.apply("Der Build."));
    }
}
