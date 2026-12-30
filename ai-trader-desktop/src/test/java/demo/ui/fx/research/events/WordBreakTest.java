package demo.ui.fx.research.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every letter counts one here, so a width is a number of letters. */
class WordBreakTest {
    private static String fit(String text, int letters) {
        return WordBreak.fit(text, letters, String::length);
    }

    @Test void aNameThatFitsStaysAsItIs() {
        assertEquals("US-Inflation", fit("US-Inflation", 12));
        assertEquals("", fit("", 5));
        assertEquals("US-Inflation", fit("US-Inflation", 0), "before the window has a size nothing is broken");
    }

    @Test void linesEndBetweenWordsAsLongAsEveryWordFits() {
        assertEquals("US-Konsum und\nPCE-Inflation", fit("US-Konsum und PCE-Inflation", 13));
        assertEquals("Lumoptic\nDevices", fit("Lumoptic Devices", 10));
    }

    @Test void aWordThatIsTooWideIsBrokenAtItsHyphenFirst() {
        assertEquals("US-Konsum\nund PCE-\nInflation", fit("US-Konsum und PCE-Inflation", 10));
    }

    @Test void twoLettersNeverStandAloneInALine() {
        assertEquals("US-Verbraucher-\nstimmung", fit("US-Verbraucherstimmung", 15));
        assertEquals("US-Einzelhandels-\numsatz", fit("US-Einzelhandelsumsatz", 17));
        assertEquals("US-Arbeitsmarkt-\nbericht", fit("US-Arbeitsmarktbericht", 18));
    }

    @Test void aCompoundIsBrokenWhereItsPartsMeetAndNotWhereTheLineEnds() {
        assertEquals("Haupt-\nversammlung", fit("Hauptversammlung", 13));
        assertEquals("ISM-Index der\nDienstleister", fit("ISM-Index der Dienstleister", 13));
        assertEquals("ISM-Index\nder\nDienst-\nleister", fit("ISM-Index der Dienstleister", 10));
    }

    @Test void anyOtherWordIsBrokenBetweenTwoSyllables() {
        assertEquals("Pharma-\nceuticals", fit("Pharmaceuticals", 9));
        assertEquals("Communi-\ncations", fit("Communications", 8));
        assertEquals("Techno-\nlogies", fit("Technologies", 7));
    }

    @Test void whatStandsInTheLineAlreadyIsUsed() {
        assertEquals("Die Verbraucher-\nstimmung", fit("Die Verbraucherstimmung", 17));
        assertEquals("Anträge auf\nArbeitslosen-\nhilfe", fit("Anträge auf Arbeitslosenhilfe", 16));
        for (String line : fit("Protokoll der Notenbankpräsidentenkonferenz", 14).split("\n")) assertTrue(line.length() <= 14, line);
    }

    @Test void aWordWithoutAnyJointIsLeftToTheLabel() {
        assertEquals("XKCDQWRT", fit("XKCDQWRT", 4));
    }
}
