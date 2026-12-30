package com.aresstack.aitrader.adapter.local.watchlist;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonFiguresStoreTest {
    @TempDir Path folder;

    @Test void bringsBackWhatItWasGiven() {
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = LocalDate.of(2026, 11, 2);
        for (int i = 0; i < 30; i++) {
            BigDecimal close = new BigDecimal("90").add(BigDecimal.valueOf(i));
            bars.add(new DailyBar(day.plusDays(i), close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close, new BigDecimal("1200")));
        }
        WatchFigures figures = WatchFigures.of(bars, List.of(new WatchFigures.Pattern("Doppelboden", "Oft folgt ein Anstieg.", day.plusDays(29), "pattern:double-bottom")),
                Instant.parse("2026-12-01T19:00:00Z")).orElseThrow();
        Path file = folder.resolve("watchlist/figures.json");
        new JsonFiguresStore(file).save(Map.of("DEMO.ETR", figures));
        assertEquals(Map.of("DEMO.ETR", figures), new JsonFiguresStore(file).load());
    }

    @Test void nothingStoredAndOneDamagedEntryAreNoReasonToFail() {
        Path file = folder.resolve("figures.json");
        assertTrue(new JsonFiguresStore(file).load().isEmpty());
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.putObject("BROKEN.ETR").put("newest", "yesterday");
        new VersionedJsonFile(file, 1, "1.0.0", null).write(data);
        assertTrue(new JsonFiguresStore(file).load().isEmpty());
    }
}
