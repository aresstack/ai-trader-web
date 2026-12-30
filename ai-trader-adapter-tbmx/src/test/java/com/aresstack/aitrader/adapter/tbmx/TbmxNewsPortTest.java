package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class TbmxNewsPortTest {
    @Test void parsesFrameWithoutSplittingJson() {
        var frame = TbmxFrames.parse("12 A [{\"headline\":\"Test Nachricht\"}]").orElseThrow();
        assertEquals(12L, frame.id());
        assertEquals("A", frame.type());
        assertEquals("[{\"headline\":\"Test Nachricht\"}]", frame.payload());
        assertTrue(TbmxFrames.parse("connected").isEmpty());
    }

    @Test void mapsNewsAndSortsByModificationTime() {
        var port = new TbmxNewsPort(null);
        var news = port.decode("""
                [{"id":"a","createdTime":1000,"headline":"Synthetic A"},
                 {"id":"b","modifiedTime":2000,"headline":"Synthetic B","sourceId":"demo"}]
                """);
        assertEquals(2, news.size());
        assertEquals("b", news.getFirst().id());
        assertEquals(Instant.ofEpochMilli(2000), news.getFirst().time());
        assertEquals("demo", news.getFirst().source());
        assertTrue(port.decode("[]").isEmpty());
        assertThrows(IllegalStateException.class, () -> port.decode("{}"));
    }

    @Test void keepsCountryIdsVerbatimAndToleratesMissingMetadata() {
        var port = new TbmxNewsPort(null);
        var news = port.decode("""
                [{"id":"a","modifiedTime":3000,"headline":"Synthetic A","countryIds":["DE",276," ",null]},
                 {"id":"b","modifiedTime":2000,"headline":"Synthetic B"}]
                """);
        assertEquals(java.util.List.of("DE", "276"), news.getFirst().countryIds());
        assertTrue(news.get(1).countryIds().isEmpty());
        assertEquals("", news.get(1).source());
        assertEquals(com.aresstack.aitrader.domain.NewsHistoryMode.SNAPSHOT, port.historyMode());
    }

    private static final String ON_ONE = "{\"id\":\"a\",\"modifiedTime\":3000,\"headline\":\"Synthetic A\",\"instrumentIds\":[\"DEMO1\",\"DEMO2\"]}";
    private static final String ON_ANOTHER = "{\"id\":\"b\",\"modifiedTime\":2000,\"headline\":\"Synthetic B\",\"instrumentIds\":[\"DEMO2\"]}";

    @Test void asksForTheHeadlinesOfOneSecurity() {
        var asked = new java.util.ArrayList<String>();
        var port = new TbmxNewsPort(question -> {
            asked.add(question);
            return "[" + ON_ONE + "]";
        }, () -> true);
        assertEquals("a", port.about("DEMO1").getFirst().id());
        assertEquals("a", port.about("DEMO1").getFirst().id());
        assertEquals(java.util.List.of("{\"type\":\"newsItems\",\"token\":\"-\",\"instrumentIds\":[\"DEMO1\"]}"), asked.stream().distinct().toList());
        assertTrue(port.about("").isEmpty());
        assertEquals(2, asked.size());
    }

    @Test void anAnswerThatWasNotNarrowedEndsTheQuestion() {
        var asked = new java.util.concurrent.atomic.AtomicInteger();
        var port = new TbmxNewsPort(question -> {
            asked.incrementAndGet();
            return "[" + ON_ONE + "," + ON_ANOTHER + "]";
        }, () -> true);
        assertTrue(port.about("DEMO1").isEmpty(), "all headlines came, so the filter was not understood");
        assertTrue(port.about("DEMO2").isEmpty());
        assertEquals(1, asked.get());
    }

    @Test void onlyARefusalEndsTheQuestionNotALostConnection() {
        var asked = new java.util.concurrent.atomic.AtomicInteger();
        var connected = new java.util.concurrent.atomic.AtomicBoolean();
        var port = new TbmxNewsPort(question -> {
            asked.incrementAndGet();
            throw new IllegalStateException("no answer");
        }, connected::get);
        assertThrows(IllegalStateException.class, () -> port.about("DEMO1"));
        connected.set(true);
        assertThrows(IllegalStateException.class, () -> port.about("DEMO1"), "asked again once the connection is back");
        assertTrue(port.about("DEMO1").isEmpty());
        assertEquals(2, asked.get());
    }
}
