package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstrumentCodeTest {
    private static Instrument instrument(String id, String name, String isin, String wkn, String symbol) {
        return new Instrument(id, name, "", "", isin, wkn, null, List.of(), symbol, "");
    }

    @Test void theSymbolComesBeforeTheNumber() {
        assertEquals("EOAN", InstrumentCode.of(instrument("DE000ENAG999", "E.ON SE", "DE000ENAG999", "ENAG99", "EOAN")));
        assertEquals("AAPL", InstrumentCode.of(instrument("US0378331005", "Apple", "", "865985", " aapl ")));
    }

    @Test void withoutASymbolTheIsinIsShortened() {
        // What remains of a German ISIN without the country, the zeros and the check digit is the WKN.
        assertEquals("ENAG99", InstrumentCode.of(instrument("4711", "E.ON SE", "DE000ENAG999", "", "")));
        assertEquals("716460", InstrumentCode.of(instrument("DE0007164600", "SAP SE", "", "", "")), "the provider's id is the ISIN");
        assertEquals("865985", InstrumentCode.of(instrument("US0378331005", "Apple", "", "865985", "")),
                "a paper from abroad has a WKN here as well");
        assertEquals("ENAG99", InstrumentCode.of(instrument("4711", "E.ON SE", "DE000ENAG999", "ENAG99", "EINLANGESKUERZEL")),
                "a symbol that does not fit does not count");
    }

    @Test void somethingIsAlwaysShown() {
        assertEquals("37833100", InstrumentCode.of(instrument("US0378331005", "Apple", "", "", "")));
        assertEquals("BUNDFUTURE", InstrumentCode.of(instrument("4711", "Bund-Future", "", "", "BUNDFUTURE")));
        assertEquals("GOLD", InstrumentCode.of(instrument("4711", "Gold", "", "", "")));
        assertEquals("4711", InstrumentCode.of(instrument("4711", "", "", "", "")));
        assertEquals("", InstrumentCode.of(null));
    }

    @Test void germanIsinsContainTheWkn() {
        assertEquals("716460", Isin.wkn("DE0007164600"));
        assertEquals("ENAG99", Isin.wkn("de000enag999"));
        assertEquals("", Isin.wkn("US0378331005"));
        assertEquals("", Isin.wkn("DE000ENAG998"), "a wrong check digit is no ISIN");
        assertEquals("", Isin.shortForm("716460"));
    }

    @Test void theSamePaperIsRecognisedByItsIsin() {
        Instrument broker = instrument("DE000ENAG999", "E.ON SE", "", "ENAG99", "EOAN");
        assertTrue(broker.sameAs(instrument("E.ON", "E.ON", "DE000ENAG999", "", "")));
        assertFalse(broker.sameAs(instrument("DE0007164600", "SAP SE", "", "716460", "SAP")));
        assertFalse(instrument("4711", "", "", "", "").sameAs(instrument("4712", "", "", "", "")), "unknown is not equal");
        assertFalse(broker.sameAs(null));
    }
}
