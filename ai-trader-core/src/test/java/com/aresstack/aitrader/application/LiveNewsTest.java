package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.NewsHeadline;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LiveNewsTest {
    @Test void delegatesNewsWithoutControllingSession() {
        var headline = new NewsHeadline("test", Instant.EPOCH, "Test", "Demo");
        var source = new ArrayList<>(List.of(headline));
        var news = new LiveNews(() -> source);
        var result = news.load();
        source.clear();
        assertEquals(List.of(headline), result);
        assertThrows(UnsupportedOperationException.class, result::clear);
    }
}
