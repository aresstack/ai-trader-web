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
}
