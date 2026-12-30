package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.application.search.ProgramSearch.Closeness;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgramSearchTest {
    private final ProgramSearch search = new ProgramSearch();
    private final List<String> opened = new ArrayList<>();

    private ProgramEntry entry(String kind, String title, String details, String... words) {
        return new ProgramEntry(kind, title, details, List.of(words), () -> opened.add(title));
    }

    @BeforeEach void offer() {
        List<ProgramEntry> terms = List.of(
                entry("Begriff", "Theta", "Was ein Optionsschein jeden Tag allein durch die Zeit verliert.", "Zeitwertverlust"),
                entry("Begriff", "Dividende", "Der Teil des Gewinns, den eine Firma an ihre Aktionäre auszahlt."),
                entry("Begriff", "Kursalarm", "Eine Meldung, sobald ein Kurs erreicht ist."),
                entry("Begriff", "Nachbörse", "Handel nach dem Schluss der Börse."));
        List<ProgramEntry> windows = List.of(
                entry("Fenster", "Nachrichten", "Nachrichten zum gewählten Wert oder zum ganzen Markt.", "News", "Meldungen"),
                entry("Fenster", "Unternehmen", "Die Firma hinter der Aktie: Geschäft, Zahlen und Dividenden.", "Firma", "Bilanz", "Dividende"),
                entry("Fenster", "Kurse", "Der Kurs eines Werts von jetzt.", "Kurs", "Preis"),
                entry("Fenster", "Alarme", "Sagt Bescheid, wenn ein Kurs erreicht ist.", "Alarm", "Wecker"));
        List<ProgramEntry> settings = List.of(
                entry("Einstellung", "Darstellung", "Farben, Fensterraster und Abstände.", "Thema", "Dunkel", "Hell"),
                entry("Einstellung", "Meldungen", "Töne, Ansage und Ruhezeit."));
        // Registered in another order than they are listed in.
        search.register("terms", 700, () -> terms);
        search.register("windows", 100, () -> windows);
        search.register("settings", 400, () -> settings);
    }

    private List<String> found(String typed) {
        return search.find(typed).stream().map(hit -> hit.entry().toString()).toList();
    }

    private Closeness first(String typed) {
        return search.find(typed).getFirst().closeness();
    }

    @Test void everydayWordsFindWhatTheProgramCallsDifferently() {
        assertEquals("Fenster Nachrichten", found("news").getFirst());
        assertEquals(Closeness.CALLED, first("news"));
        assertEquals("Einstellung Darstellung", found("dunkel").getFirst());
        assertEquals("Begriff Theta", found("zeitwertverlust").getFirst());
    }

    @Test void theNameItselfComesBeforeOtherWordsForSomething() {
        assertEquals(List.of("Begriff Dividende", "Fenster Unternehmen"), found("dividende"));
        assertEquals(List.of(Closeness.NAMED, Closeness.CALLED), search.find("Dividende").stream().map(ProgramSearch.Hit::closeness).toList());
        // Both of them are called that: the page of the settings by its name, the window by another word.
        assertEquals(List.of("Einstellung Meldungen", "Fenster Nachrichten"), found("meldungen").subList(0, 2));
    }

    @Test void endingsAndUmlautsDoNotMatter() {
        assertEquals("Fenster Kurse", found("kurs").getFirst());
        assertEquals(Closeness.NAMED, first("kurs"));
        assertEquals("Begriff Nachbörse", found("nachboerse").getFirst());
        assertEquals("Begriff Dividende", found("Dividenden").getFirst());
    }

    @Test void beginningsAndPartsOfAWordAreEnough() {
        assertEquals("Fenster Nachrichten", found("nachr").getFirst());
        assertEquals(Closeness.FITS, first("nachr"));
        assertEquals(List.of("Fenster Alarme", "Begriff Kursalarm"), found("alarm"), "the window is called that, the term only contains it");
    }

    @Test void theKindIsAWordToo() {
        assertEquals(List.of("Einstellung Darstellung", "Einstellung Meldungen"), found("einstellungen"));
        assertEquals(List.of("Einstellung Meldungen"), found("einstellung meldungen"));
        assertEquals("Fenster Kurse", found("fenster kurse").getFirst());
    }

    @Test void aQuestionAboutSomethingIsNotItsName() {
        List<ProgramEntry> more = List.of(entry("Befehl", "Einstellungen öffnen", "Strg+,", "Einstellungen"),
                entry("Anleitung", "Wo sind die Einstellungen?", "Oben links im Menü."));
        search.register("more", 50, () -> more);
        assertEquals(List.of("Befehl Einstellungen öffnen", "Anleitung Wo sind die Einstellungen?", "Einstellung Darstellung", "Einstellung Meldungen"),
                found("einstellungen"));
        assertEquals(Closeness.CALLED, first("einstellungen"));
        assertEquals("Anleitung Wo sind die Einstellungen?", found("wo sind die einstellungen").getFirst());
        assertEquals(Closeness.NAMED, first("Wo sind die Einstellungen?"));
    }

    @Test void aSentenceCountsWithWholeWordsOnly() {
        assertEquals(List.of("Fenster Unternehmen"), found("geschäft"));
        assertTrue(found("gesch").isEmpty(), "somewhere in a sentence nearly every beginning stands");
    }

    @Test void aSlipIsForgivenWhenNothingFits() {
        assertEquals(List.of("Fenster Nachrichten"), found("nachrihcten"));
        assertEquals(Closeness.GUESS, first("nachrihcten"));
        // "alarme" is there, so nobody means anything that is one letter off.
        assertFalse(search.find("alarme").stream().anyMatch(hit -> hit.closeness() == Closeness.GUESS));
    }

    @Test void aWholeQuestionFindsWhatHasMostOfItsWords() {
        assertEquals("Begriff Theta", found("Was verliert ein Optionsschein jeden Tag?").getFirst());
        assertTrue(found("Musterbau Beteiligungen Aktiengesellschaft").isEmpty());
        assertTrue(found("").isEmpty());
        assertTrue(found("  ").isEmpty());
    }

    @Test void aVerbInTwoPartsAndAnotherWordForItAreUnderstood() {
        List<ProgramEntry> more = List.of(entry("Anleitung", "Wo ist meine Order hin?", ""), entry("Anleitung", "Wie kaufe ich eine Aktie?", "", "Order aufgeben"),
                entry("Befehl", "Fenster schließen", ""));
        search.register("more", 50, () -> more);
        assertEquals("Anleitung Wie kaufe ich eine Aktie?", found("Wie gebe ich eine Order auf?").getFirst());
        assertEquals(Closeness.FITS, first("Wie gebe ich eine Order auf?"));
        assertEquals("Befehl Fenster schließen", found("fenster zumachen").getFirst());
    }

    @Test void aFeatureThatFailsLeavesTheOthersAlone() {
        search.register("broken", 50, () -> { throw new IllegalStateException("not ready"); });
        assertEquals("Fenster Kurse", found("kurse").getFirst());
        search.register("broken", 50, () -> List.of(entry("Befehl", "Kurse", "")));
        assertEquals(List.of("Befehl Kurse", "Fenster Kurse"), found("kurse").subList(0, 2), "its order comes first now");
    }

    @Test void choosingAHitDoesWhatItStandsFor() {
        search.find("alarm").getFirst().entry().open();
        assertEquals(List.of("Alarme"), opened);
    }
}
