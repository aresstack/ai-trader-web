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

    @Test void passesPeriodOnlyToProvidersWithServerHistory() {
        var since = new java.util.ArrayList<Instant>();
        var snapshot = new LiveNews(() -> List.of());
        assertEquals(com.aresstack.aitrader.domain.NewsHistoryMode.SNAPSHOT, snapshot.historyMode());
        assertTrue(snapshot.load(Instant.EPOCH).isEmpty());
        var server = new LiveNews(new com.aresstack.aitrader.application.port.NewsPort() {
            @Override public List<NewsHeadline> loadNews() { since.add(null); return List.of(); }
            @Override public List<NewsHeadline> loadNews(Instant value) { since.add(value); return List.of(); }
            @Override public com.aresstack.aitrader.domain.NewsHistoryMode historyMode() {
                return com.aresstack.aitrader.domain.NewsHistoryMode.SERVER_HISTORY;
            }
        });
        server.load(Instant.EPOCH);
        server.load(null);
        assertEquals(java.util.Arrays.asList(Instant.EPOCH, null), since);
    }
}
