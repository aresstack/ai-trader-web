package com.aresstack.aitrader.application.python;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CellTextTest {
    @Test void figuresReadInGerman() {
        assertEquals("1.234,50", CellText.of(1234.5, 2, true));
        assertEquals("1234,50", CellText.of(1234.5, 2, false));
        assertEquals("0,00", CellText.of(-0.0, 2, true));
        assertEquals("1,2e-6", CellText.of(0.0000012, 2, true), "a small chance is not none");
        assertEquals("–", CellText.of(null, 2, true));
        assertEquals("ja", CellText.of(true, 0, true));
    }

    @Test void aCountBetweenAveragesStaysAWholeNumber() {
        assertEquals("761", CellText.of(761L, 2, true));
        assertEquals("12.500", CellText.of(12500L, 4, true));
    }
}
