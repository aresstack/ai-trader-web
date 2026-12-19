package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IsinTest {
    @Test void acceptsRealIsinsWithMatchingCheckDigit() {
        assertTrue(Isin.valid("DE000ENAG999"), "E.ON");
        assertTrue(Isin.valid("DE0005557508"), "Deutsche Telekom");
        assertTrue(Isin.valid("DE0007164600"), "SAP");
        assertTrue(Isin.valid("US0378331005"), "Apple");
        assertTrue(Isin.valid(" de000enag999 "), "case and blanks ignored");
    }

    @Test void rejectsWrongCheckDigitAndOtherIdentifiers() {
        assertFalse(Isin.valid("DE000ENAG998"), "check digit off by one");
        assertFalse(Isin.valid("ENAG99"), "a WKN is no ISIN");
        assertFalse(Isin.valid("DE000ENAG999.FRA"), "a listing id is no ISIN");
        assertFalse(Isin.valid("SAP"));
        assertFalse(Isin.valid(""));
        assertFalse(Isin.valid(null));
    }
}
