package com.aresstack.aitrader.application;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReadNewsArticleTest {
    @Test void delegatesOpaqueIdWithoutModification() {
        var reader = new ReadNewsArticle(id -> {
            assertEquals("provider:123", id);
            return "First paragraph.\n\nSecond paragraph.";
        });
        assertEquals("First paragraph.\n\nSecond paragraph.", reader.load("provider:123"));
    }

    @Test void rejectsMissingId() {
        var reader = new ReadNewsArticle(id -> fail("No request expected"));
        assertThrows(IllegalArgumentException.class, () -> reader.load(""));
        assertThrows(IllegalArgumentException.class, () -> reader.load(null));
    }
}
