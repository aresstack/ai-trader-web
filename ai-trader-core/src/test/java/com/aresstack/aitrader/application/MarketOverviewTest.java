package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MarketOverviewTest {
    @Test
    void delegatesSearchAndProtectsReturnedList() {
        Instrument instrument = new Instrument("TEST", "Test AG", "Test venue", "EUR");
        List<Instrument> source = new ArrayList<>(List.of(instrument));
        MarketOverview overview = new MarketOverview(query -> {
            assertEquals("Test", query);
            return source;
        }, selected -> List.of(), List::of);
        List<Instrument> result = overview.search("Test");
        source.clear();
        assertEquals(List.of(instrument), result);
        assertThrows(UnsupportedOperationException.class, () -> result.clear());
    }
}
