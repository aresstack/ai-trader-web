package com.aresstack.aitrader.application.background;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatedFiguresTest {
    private static final StatedFigures FIGURES = StatedFigures.of("Einstieg 739,16 $, Stopp 713,51 $, Risiko 3,5 %, 1.239 Fälle, im Mittel +1,0 % nach 10 Tagen, "
            + "spätestens bis 13. März, Quelle Reuters 1.12 USD, Umsatz 4,3 Mrd. $, Zahlen vom 26.02.2026");

    @Test void whatStandsInTheMaterialMayBeSaid() {
        assertTrue(FIGURES.cover("Bis zum Stopp bei 713,51 $ sind es 3,5 %."));
        assertTrue(FIGURES.cover("Von 1239 Fällen, also 1.239, brachten sie 1 % oder 1,00 %."));
        assertTrue(FIGURES.cover("Bis zum 13. März muss es passiert sein."));
        assertTrue(FIGURES.cover("Die Zahlen vom 26.2. waren gut."), "a day is the same with and without the zero in front");
        assertTrue(FIGURES.cover("Seit dem 26. Februar steigt sie wieder."));
        assertFalse(FIGURES.cover("Die Zahlen vom 27.2. waren gut."));
        assertTrue(FIGURES.cover("Der Gewinn lag bei 1,12 USD."), "written the English way in the material");
        assertTrue(FIGURES.cover("Das ist kein sicheres Geschäft."), "without a figure there is nothing to check");
    }

    @Test void whatDoesNotStandThereWasInvented() {
        assertFalse(FIGURES.cover("Das Ziel liegt bei 800 $."));
        assertFalse(FIGURES.cover("In 64 % der Fälle ging es gut."));
        assertFalse(FIGURES.cover("Der Kurs steht bei 740 $."), "rounded, and it does not say so");
        assertFalse(FIGURES.cover("Einstieg 739,16 $, Ziel 812,00 $."), "one invented figure is enough");
    }

    @Test void roundingIsFineWhenItIsSaid() {
        assertTrue(FIGURES.cover("Der Einstieg liegt bei rund 739 $."));
        assertTrue(FIGURES.cover("Du riskierst knapp 4 % und die Firma setzt etwa 4 Mrd. $ um."));
        assertTrue(FIGURES.cover("Die Firma setzt über 4 Mrd. $ um."));
        assertFalse(FIGURES.cover("Du riskierst rund 6 %."));
    }

    @Test void nothingIsKnownAboutAnEmptyMaterial() {
        assertFalse(StatedFigures.of(null).cover("Es sind 3 Gründe."));
        assertTrue(StatedFigures.of("").cover("Es gibt Gründe."));
    }
}
