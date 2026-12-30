package com.aresstack.aitrader.application.workspace;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SnapLayoutTest {
    @Test void presetsCoverTheUsualGridsAndTheDefaultIsTwoByTwo() {
        assertEquals(7, SnapLayout.presets().size());
        SnapLayout grid = SnapLayout.defaultLayout();
        assertEquals("grid-2x2", grid.id());
        assertEquals(4, grid.zones().size());
        assertEquals(new SnapZone(0.5, 0.5, 0.5, 0.5), grid.zones().get(3), "row-major order, bottom-right last");
        assertEquals(3, SnapLayout.preset("one-plus-two").orElseThrow().zones().size());
        assertEquals(9, SnapLayout.preset("grid-3x3").orElseThrow().zones().size());
        assertTrue(SnapLayout.preset("nope").isEmpty());
        assertEquals(6, SnapLayout.custom(2, 3).zones().size());
        assertEquals(36, SnapLayout.custom(9, 9).zones().size(), "grids are capped at six by six");
    }

    @Test void findsTheZoneUnderAPointAndMapsItToPixelsWithAGap() {
        SnapLayout grid = SnapLayout.defaultLayout();
        SnapZone bottomRight = grid.zoneAt(0.9, 0.7).orElseThrow();
        assertEquals(3, grid.indexOf(bottomRight));
        assertEquals(0, grid.indexOf(grid.zoneAt(0.0, 0.0).orElseThrow()));
        assertTrue(grid.zoneAt(1.2, 0.5).isEmpty(), "outside the area");
        PanelBounds bounds = bottomRight.bounds(1000, 600, 4);
        assertEquals(new PanelBounds(504, 304, 492, 292, 1000, 600), bounds);
        WorkspaceCommand.SnapPanel snap = new WorkspaceCommand.SnapPanel("chart-1", bottomRight, 1000, 600, 4);
        assertEquals(bounds, snap.bounds());
        assertEquals(new PanelBounds(500, 300, 500, 300, 1000, 600), new WorkspaceCommand.SnapPanel("chart-1", bottomRight, 1000, 600).bounds(),
                "without a gap the zones touch, the default");
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.SnapPanel("chart-1", bottomRight, 0, 600));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceCommand.SnapPanel("chart-1", bottomRight, 1000, 600, -1));
        assertThrows(IllegalArgumentException.class, () -> new SnapZone(0, 0, 0, 1));
    }
}
