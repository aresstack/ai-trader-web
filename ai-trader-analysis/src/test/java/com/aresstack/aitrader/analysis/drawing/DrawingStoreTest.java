package com.aresstack.aitrader.analysis.drawing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrawingStoreTest {
    @Test void keepsDrawingsPerInstrumentAndVenue() {
        InMemoryDrawingStore store = new InMemoryDrawingStore();
        DrawingScope xetra = new DrawingScope("DE0007164600", "ETR");
        DrawingScope tradegate = new DrawingScope("DE0007164600", "TGT");
        Drawing line = Drawing.create(HorizontalLineTool.ID, List.of(new ChartPoint(DrawingFixtures.DAY_ONE, 100)), DrawingStyle.DEFAULT);
        store.save(xetra, List.of(line));
        assertEquals(List.of(line), store.load(xetra));
        assertTrue(store.load(tradegate).isEmpty());
        store.save(xetra, List.of());
        assertTrue(store.load(xetra).isEmpty());
        assertEquals("DE0007164600@ETR", xetra.key());
    }

    @Test void standardRegistryListsTheBasicToolsAndRejectsDuplicates() {
        DrawingTools tools = DrawingTools.standard();
        assertEquals(List.of(ChanceRiskTool.ID, TrendLineTool.ID, TrendChannelTool.ID, HorizontalLineTool.ID, VerticalLineTool.ID, RectangleTool.ID),
                tools.all().stream().map(DrawingTool::id).toList());
        assertThrows(IllegalArgumentException.class, () -> tools.register(new TrendLineTool()));
    }
}
