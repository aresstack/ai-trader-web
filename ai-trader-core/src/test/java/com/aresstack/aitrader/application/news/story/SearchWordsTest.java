package com.aresstack.aitrader.application.news.story;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a search finds for what the user types. All companies are invented. */
class SearchWordsTest {
    private static final String MOTOREN = "DEMOMUSTER01";
    private static final Function<String, Set<String>> NAMED = StoryMakerTest.reader().companies()::named;

    private static boolean finds(String typed, String said, String... companies) {
        return SearchWords.of(typed, NAMED).fit(SearchWords.plain(said), Set.of(companies));
    }

    @Test void allWordsHaveToOccurInAnyOrderAndInAnyCase() {
        assertTrue(finds("werk PORTUGAL", "Mustermotoren baut in Portugal ein Werk"));
        assertFalse(finds("werk spanien", "Mustermotoren baut in Portugal ein Werk"));
        assertTrue(finds("notenbank", "US-Notenbanker mahnt zur Geduld"), "a long word also inside of another");
        assertTrue(finds("roll-out", "Der Roll out beginnt"), "a hyphen is only another gap");
    }

    @Test void aShortWordIsFoundWhereAWordBegins() {
        assertTrue(finds("sap", "Kursziel für SAP-Aktie steigt"));
        assertFalse(finds("sap", "Results disappoint investors"));
        assertTrue(finds("öl", "Ölpreise steigen"));
        assertFalse(finds("ing", "Trading halted after warning"));
        assertTrue(finds("500", "S&P 500 mit Rekord"));
    }

    @Test void aWordIsAlsoFoundWithTheUmlautOfItsPlural() {
        assertTrue(finds("zoll halbleiter", "US-Zölle auf Halbleiter steigen"));
        assertTrue(finds("zug", "Neue Züge für Musterstadt"));
        assertTrue(finds("zölle", "Streit über Zölle"));
        assertFalse(finds("öl", "Olympia beginnt"), "typed with an umlaut it has to be one");
        assertFalse(finds("uber", "Streit über Zölle"), "the first letter counts");
        assertFalse(finds("\"zoll\"", "Zölle steigen"), "in quotation marks the exact wording counts");
        assertFalse(finds("KA", "Kämpfe an der Grenze"), "an abbreviation still stands alone");
    }

    @Test void anAbbreviationInCapitalsStandsAlone() {
        assertTrue(finds("KI", "KI-Boom geht weiter"));
        assertFalse(finds("KI", "Kirche verkauft Aktien"));
        assertTrue(finds("ki", "Kirche verkauft Aktien"), "in small letters it may be the beginning of a word");
        assertTrue(finds("US", "Zölle der US-Regierung"));
        assertFalse(finds("US", "Im August kaum verändert"));
        assertTrue(finds("ABC", "ABCs neuer Chef"), "with the s of a genitive");
    }

    @Test void dotsAndApostrophesInsideAWordDoNotMatter() {
        assertTrue(finds("abc", "A.BC-Aktie gibt nach"));
        assertTrue(finds("a.bc", "ABC-Aktie gibt nach"));
        assertTrue(finds("mcmuster", "McMuster's profit rises"));
        assertTrue(finds("mustersche", "Die Muster’sche Regel"));
        assertFalse(finds("3000", "Dax über 3.000 Punkten"), "a number is not a word");
    }

    @Test void inQuotationMarksTheExactWordingCounts() {
        assertTrue(finds("\"neuer Chef\"", "Mustermotoren: Neuer Chef gefunden"));
        assertFalse(finds("\"neuer Chef\"", "Chef sucht neuer Aufgabe"));
        assertFalse(finds("„gold“", "Goldmuster hebt Kursziel an"), "also a single word");
        assertTrue(finds("muster \"neuer Chef\"", "Neuer Chef bei Mustermotoren"));
        assertFalse(finds("probe \"neuer Chef\"", "Neuer Chef bei Mustermotoren"));
        assertTrue(finds("\"neuer", "Ein neuer Tag"), "while the second mark is not there yet it is a word like others");
    }

    @Test void aCompanyIsFoundByItsOtherNames() {
        assertTrue(finds("Muster Motors", "Autobauer vor Zahlen", MOTOREN), "both words together are its English name");
        assertTrue(finds("mustermotoren", "Autobauer vor Zahlen", MOTOREN), "however it is typed");
        assertTrue(finds("mustermotoren zahlen", "Autobauer vor Zahlen", MOTOREN));
        assertFalse(finds("mustermotoren dividende", "Autobauer vor Zahlen", MOTOREN), "the other words count as well");
        assertFalse(finds("Beispielpharma", "Autobauer vor Zahlen", MOTOREN));
        assertTrue(finds("Mustermotoren AG", "Mustermotoren hebt Prognose an"), "no headline names the legal form");
        assertTrue(finds("AG", "Neue AG an der Börse"));
        assertFalse(finds("AG", "Agentur für Arbeit legt Zahlen vor"), "alone it is a word like others");
    }

    @Test void withoutAnyWordThereIsNothingToLookFor() {
        assertTrue(SearchWords.of("", NAMED).none());
        assertTrue(SearchWords.of(null, NAMED).none());
        assertTrue(SearchWords.of(" \" - ", NAMED).none());
        assertEquals("eon und die uwo.", SearchWords.plain("E.ON und die U.W.O."));
    }
}
