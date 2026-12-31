package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.NewsHeadline;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LiveNewsTest {
    @Test void delegatesNewsWithoutControllingSession() {
        NewsHeadline headline = new NewsHeadline("test", Instant.EPOCH, "Test", "Demo");
        var source = new ArrayList<>(List.of(headline));
        var news = new LiveNews(() -> source);
        var result = news.fresh();
        source.clear();
        assertEquals(List.of(headline), result);
        assertThrows(UnsupportedOperationException.class, result::clear);
        assertEquals(List.of(), news.about("DEMO"), "a provider that cannot be asked for one security has nothing on it");
    }
}
