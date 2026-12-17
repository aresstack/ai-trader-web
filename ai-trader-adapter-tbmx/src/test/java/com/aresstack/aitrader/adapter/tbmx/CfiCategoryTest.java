package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CfiCategoryTest {
    @Test void mapsPublishedCategoriesAndRejectsMalformedCodes() {
        assertEquals("Aktie", CfiCategory.displayName("ESVUFR"));
        assertEquals("Fonds", CfiCategory.displayName("CIOGEU"));
        assertEquals("Optionsschein", CfiCategory.displayName("rwsnce"));
        assertEquals("Index", CfiCategory.displayName("MRIXXX"));
        assertEquals("Index", CfiCategory.displayName("TIXXXX"));
        assertEquals("", CfiCategory.displayName("MRCXXX"));
        assertEquals("", CfiCategory.displayName("E"));
        assertEquals("", CfiCategory.displayName(null));
        assertEquals("", CfiCategory.displayName("ZZZZZZ"));
    }
}
