package com.aresstack.aitrader.analysis.drawing.analytics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GannFanTest {
    @Test void secondAnchorDefinesTheOneByOneLine() {
        List<Ray> rays = GannFan.rays(0, 100, 10, 120);
        assertEquals(9, rays.size());
        Ray oneByOne = rays.get(4);
        assertEquals("1x1", oneByOne.ratio().label());
        assertEquals(120, oneByOne.priceAt(10), 1e-9);
        assertEquals(2, oneByOne.slope(), 1e-9);
        assertEquals(110, rays.get(3).priceAt(10), 1e-9, "1x2 rises half as fast");
        assertEquals(140, rays.get(5).priceAt(10), 1e-9, "2x1 rises twice as fast");
        assertEquals(102.5, rays.get(0).priceAt(10), 1e-9, "1x8");
        assertEquals(260, rays.get(8).priceAt(10), 1e-9, "8x1");
    }

    @Test void fallingAndLeftwardFans() {
        List<Ray> falling = GannFan.rays(0, 100, 5, 90);
        assertEquals(80, falling.get(4).priceAt(10), 1e-9);
        List<Ray> left = GannFan.rays(10, 100, 0, 80);
        assertEquals(-1, left.get(4).direction());
        assertEquals(80, left.get(4).priceAt(0), 1e-9);
        assertTrue(GannFan.rays(3, 1, 3, 9).isEmpty());
    }
}
