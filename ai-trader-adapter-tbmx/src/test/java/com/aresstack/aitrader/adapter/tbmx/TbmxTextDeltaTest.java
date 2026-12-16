package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TbmxTextDeltaTest {
    private final TbmxTextDelta decoder = new TbmxTextDelta();

    @Test void appliesCopyDeleteAndUtf8Insertion() {
        assertEquals("hello grüner!", decoder.apply("hello old!", "=6\t-3\t+gr%C3%BCner\t=1"));
        assertEquals("A%2B%2FC", decoder.apply("AC", "=1\t+%2B%2F\t=1"));
    }

    @Test void countsUtf16CodeUnitsLikeTheWorker() {
        assertEquals("A🙂C", decoder.apply("A🙂B", "=3\t-1\t+C"));
    }

    @Test void rejectsInvalidDeltasAndEncoding() {
        assertThrows(IllegalArgumentException.class, () -> decoder.apply("abc", "=2"));
        assertThrows(IllegalArgumentException.class, () -> decoder.apply("abc", "=4"));
        assertThrows(IllegalArgumentException.class, () -> decoder.apply("abc", "-x"));
        assertThrows(IllegalArgumentException.class, () -> decoder.apply("abc", "=3\t+%C3"));
        assertThrows(IllegalArgumentException.class, () -> decoder.apply("abc", "=3\t+%ZZ"));
    }
}
