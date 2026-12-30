package demo.ui.fx.watchlist;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** One letter is one unit wide here, so the rooms below count letters. */
class ShortNameTest {
    private static String of(String name, int letters) {
        return ShortName.of(name, letters, String::length);
    }

    @Test void aNameWithRoomStaysAsItIs() {
        assertEquals("Demo Industrie AG", of("Demo  Industrie AG ", 17));
    }

    @Test void whatTellsNothingGoesFirst() {
        assertEquals("Demo Corp.", of("Demo Corp. DL-,00001", 12));
        assertEquals("Demo Industrie AG", of("Demo Industrie AG NA O.N.", 18));
        assertEquals("Demo Industrie", of("Demo Industrie AG NA O.N.", 16));
        assertEquals("Demo Pharma", of("Demo Pharma SE & Co. KGaA", 14));
    }

    @Test void longWordsAreAbbreviatedAsOneKnowsThem() {
        assertEquals("Dt. Beispiel", of("Deutsche Beispiel", 13));
        assertEquals("Demo Semi. Mfg.", of("Demo Semiconductor Manufacturing", 15));
    }

    @Test void anotherCompanyIsNeverNamed() {
        assertEquals("Demo Ener.", of("Demo Energy", 10));
        assertEquals("Demo Ene.", of("Demo Energy", 9));
        assertEquals("Demo", of("Demo Energy", 8), "less than three letters tell nothing");
    }

    @Test void aJoiningWordDoesNotStayAlone() {
        assertEquals("Bank of Exa.", of("Bank of Example", 12));
        assertEquals("Bank", of("Bank of Example", 10));
    }

    @Test void oneLongWordIsAbbreviatedToo() {
        assertEquals("Beispiela.", of("Beispielaktiengesellschaft", 10));
        assertEquals("Demo", of("Demo", 3), "a short word stays whole, whatever the room");
    }
}
