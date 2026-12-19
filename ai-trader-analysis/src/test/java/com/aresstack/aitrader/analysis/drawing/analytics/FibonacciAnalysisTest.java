package com.aresstack.aitrader.analysis.drawing.analytics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FibonacciAnalysisTest {
    @Test void retracementRunsFromFirstAnchorAtZeroToSecondAtHundredPercent() {
        List<Level> levels = FibonacciAnalysis.retracement(100, 200, FibonacciAnalysis.RETRACEMENT);
        assertEquals(7, levels.size());
        assertEquals(100, levels.get(0).position(), 1e-9);
        assertEquals(123.6, levels.get(1).position(), 1e-9);
        assertEquals(138.2, levels.get(2).position(), 1e-9);
        assertEquals(150, levels.get(3).position(), 1e-9);
        assertEquals(161.8, levels.get(4).position(), 1e-9);
        assertEquals(200, levels.get(6).position(), 1e-9);
        assertEquals("61,8 %", levels.get(4).ratio().label());
        assertEquals("100 %", levels.get(6).ratio().label());
    }

    @Test void retracementOfAFallWorksDownwardsAndExtensionsGoBeyond() {
        List<Level> levels = FibonacciAnalysis.retracement(200, 100, FibonacciAnalysis.EXTENDED);
        assertEquals(161.8, levels.get(2).position(), 1e-9, "38.2 % of the fall");
        Level extension = levels.get(7);
        assertEquals("161,8 %", extension.ratio().label());
        assertEquals(38.2, extension.position(), 1e-9);
    }

    @Test void fanRaysPassThroughTheDividedSpanAtTheSecondAnchor() {
        List<Ray> rays = FibonacciAnalysis.fan(10, 100, 20, 200, FibonacciAnalysis.FAN);
        assertEquals(FibonacciAnalysis.FAN.size(), rays.size());
        Ray golden = rays.get(3);
        assertEquals(0.618, golden.ratio().value());
        assertEquals(161.8, golden.priceAt(20), 1e-9);
        assertEquals(100, golden.priceAt(10), 1e-9, "every ray starts at the first anchor");
        assertEquals(223.6, golden.priceAt(30), 1e-9, "ray continues beyond the second anchor");
        assertEquals(1, golden.direction());
        assertEquals(200, rays.get(rays.size() - 1).priceAt(20), 1e-9, "100 % ray is the trend line");
    }

    @Test void fanToTheLeftAndDegenerateFan() {
        List<Ray> rays = FibonacciAnalysis.fan(20, 100, 10, 50, FibonacciAnalysis.FAN);
        assertEquals(-1, rays.get(0).direction());
        assertEquals(75, rays.get(2).priceAt(10), 1e-9);
        assertTrue(FibonacciAnalysis.fan(5, 1, 5, 2, FibonacciAnalysis.FAN).isEmpty());
    }

    @Test void arcRadiiScaleTheMeasuredDistance() {
        List<Level> radii = FibonacciAnalysis.arcRadii(-200, FibonacciAnalysis.FAN);
        assertEquals(47.2, radii.get(0).position(), 1e-9);
        assertEquals(100, radii.get(2).position(), 1e-9);
        assertEquals(200, radii.get(radii.size() - 1).position(), 1e-9);
    }

    @Test void timeZonesFollowTheFibonacciNumbersUpToTheLimit() {
        List<Level> zones = FibonacciAnalysis.timeZones(100, 102, 130);
        assertEquals(List.of(100.0, 102.0, 104.0, 106.0, 110.0, 116.0, 126.0),
                zones.stream().map(Level::position).toList());
        assertEquals("5", zones.get(4).ratio().label());
        List<Level> left = FibonacciAnalysis.timeZones(100, 99, 90);
        assertEquals(List.of(100.0, 99.0, 98.0, 97.0, 95.0, 92.0), left.stream().map(Level::position).toList());
        assertEquals(1, FibonacciAnalysis.timeZones(5, 5, 50).size(), "zero unit keeps only the start");
    }

    @Test void percentCaptionsAreGerman() {
        assertEquals("23,6 %", FibonacciAnalysis.percent(0.236));
        assertEquals("50 %", FibonacciAnalysis.percent(0.5));
        assertEquals("423,6 %", FibonacciAnalysis.percent(4.236));
    }
}
