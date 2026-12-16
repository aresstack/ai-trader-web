package com.aresstack.aitrader.adapter.demo;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DemoMarketDataTest {
    @Test
    void producesDeterministicValidCandlesAndNews() {
        DemoMarketData data = new DemoMarketData();
        var instrument = data.search("").getFirst();
        var candles = data.loadCandles(instrument);
        assertEquals(36, candles.size());
        assertEquals(candles, data.loadCandles(instrument));
        assertTrue(candles.stream().allMatch(c -> c.high().compareTo(c.open().max(c.close())) >= 0
                && c.low().compareTo(c.open().min(c.close())) <= 0 && c.volume().signum() > 0));
        assertFalse(data.loadNews().isEmpty());
    }
}
