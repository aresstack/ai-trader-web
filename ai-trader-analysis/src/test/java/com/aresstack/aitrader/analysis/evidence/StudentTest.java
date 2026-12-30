package com.aresstack.aitrader.analysis.evidence;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StudentTest {
    @Test void agreesWithThePrintedTables() {
        assertEquals(12.706, Student.limit(0.025, 1), 0.001);
        assertEquals(4.303, Student.limit(0.025, 2), 0.001);
        assertEquals(2.262, Student.limit(0.025, 9), 0.001);
        assertEquals(2.042, Student.limit(0.025, 30), 0.001);
        assertEquals(1.660, Student.limit(0.05, 100), 0.001);
        assertEquals(1.960, Student.limit(0.025, 1_000_000), 0.001);
    }

    @Test void bothSidesAddUpToOne() {
        assertEquals(0.5, Student.above(0, 7), 1e-12);
        assertEquals(1, Student.above(1.3, 7) + Student.above(-1.3, 7), 1e-12);
        assertEquals(0.25, Student.above(1, 1), 1e-12);
    }

    @Test void saysNothingWithoutObservations() {
        assertEquals(1, Student.above(3, 0));
        assertEquals(1, Student.above(Double.NaN, 5));
    }
}
