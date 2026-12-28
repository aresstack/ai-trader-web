package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InstrumentIndexTest {
    @Test void indicesAreRecognisedByCategoryPointsOrIndexVenue() {
        assertTrue(new Instrument("DAX", "DAX", "", "EUR", "DE0008469008", "846900", BigDecimal.ONE, List.of("ETR"), "", "Index").isIndex());
        assertTrue(new Instrument("DAX", "DAX", "", "PKT", "", "", BigDecimal.ONE, List.of()).isIndex());
        assertTrue(new Instrument("SX5E", "Euro Stoxx 50", "", "", "", "", BigDecimal.ONE, List.of("IX")).isIndex());
        assertFalse(new Instrument("SAP", "SAP SE", "", "EUR", "DE0007164600", "716460", BigDecimal.ONE, List.of("ETR", "IX"), "", "Aktie").isIndex());
        assertFalse(new Instrument("X", "DAX-Zertifikat", "", "EUR", "", "", BigDecimal.ONE, List.of("STU"), "", "Indexzertifikat").isIndex());
    }
}
