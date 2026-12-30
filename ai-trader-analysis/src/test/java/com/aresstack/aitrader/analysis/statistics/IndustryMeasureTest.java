package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustryMeasureTest {
    private static PriceHistory steady(String isin, int count, double change) {
        return Days.history(isin, Days.closes(count, day -> change));
    }

    @Test void everyCompanyCountsTheSame() {
        IndustryCourse course = IndustryMeasure.of(steady("DEMO", 30, 0.01), "Halbleiter",
                List.of(steady("A", 30, 0), steady("B", 30, 0.01), steady("C", 30, 0.02))).orElseThrow();
        assertEquals("Halbleiter", course.industry());
        assertEquals(3, course.companies());
        assertEquals(30, course.days().size());
        assertEquals(Days.day(29), course.asOf());
        assertEquals(1, course.industryChange(1).orElseThrow(), 1e-9);
        assertEquals((Math.pow(1.01, 5) - 1) * 100, course.industryChange(5).orElseThrow(), 1e-9);
        assertEquals(0, course.ahead(20).orElseThrow(), 1e-9);
        assertEquals(100, course.days().get(0).industry(), 1e-12);
        assertEquals(100, course.days().get(0).share(), 1e-12);
    }

    @Test void theShareIsAheadByTheDifferenceOfBothChanges() {
        double[] closes = Days.closes(30, day -> day == 29 ? -0.08 : 0);
        IndustryCourse course = IndustryMeasure.of(Days.history("DEMO", closes), "Halbleiter",
                List.of(steady("A", 30, -0.01), steady("B", 30, -0.01), steady("C", 30, -0.01))).orElseThrow();
        assertEquals(-8, course.shareChange(1).orElseThrow(), 1e-9);
        assertEquals(-7, course.ahead(1).orElseThrow(), 1e-9);
        assertTrue(course.ahead(30).isEmpty());
        assertTrue(course.ahead(0).isEmpty());
    }

    @Test void oneCompanysJumpIsNotItsIndustrys() {
        double[] taken = Days.closes(30, day -> day == 29 ? 0.8 : 0);
        IndustryCourse course = IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter",
                List.of(steady("A", 30, 0), steady("B", 30, 0), steady("C", 30, 0), Days.history("D", taken))).orElseThrow();
        assertEquals(5, course.industryChange(1).orElseThrow(), 1e-9);
    }

    @Test void theDaysOfAMarketArriveOneShareAfterTheOther() {
        // The share and one of four have today's bar already: the course ends the day before.
        List<PriceHistory> others = List.of(steady("A", 30, 0.01), steady("B", 29, 0.01), steady("C", 29, 0.01), steady("D", 29, 0.01));
        IndustryCourse course = IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter", others).orElseThrow();
        assertEquals(Days.day(28), course.asOf());
        assertEquals(1, course.industryChange(1).orElseThrow(), 1e-9);
        // Three of four are enough, the fourth is left out for that day instead of counting as unchanged.
        others = List.of(steady("A", 30, 0.01), steady("B", 30, 0.01), steady("C", 30, 0.01), steady("D", 29, 0.01));
        course = IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter", others).orElseThrow();
        assertEquals(Days.day(29), course.asOf());
        assertEquals(1, course.industryChange(1).orElseThrow(), 1e-9);
    }

    @Test void theCourseBeginsWhereThreeCompaniesAreKnown() {
        PriceHistory young = Days.history("C", "C", 10, Days.closes(20, day -> 0.01));
        IndustryCourse course = IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter",
                List.of(steady("A", 30, 0.01), steady("B", 30, 0.01), young)).orElseThrow();
        assertEquals(Days.day(10), course.days().get(0).day());
        assertEquals(20, course.days().size());
    }

    @Test void twoCompaniesAreNoIndustry() {
        assertTrue(IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter", List.of(steady("A", 30, 0.01), steady("B", 30, 0.01))).isEmpty());
        assertTrue(IndustryMeasure.of(steady("DEMO", 30, 0), "Halbleiter", List.of()).isEmpty());
        assertTrue(IndustryMeasure.of(steady("DEMO", 1, 0), "Halbleiter",
                List.of(steady("A", 30, 0.01), steady("B", 30, 0.01), steady("C", 30, 0.01))).isEmpty());
    }

    @Test void aYearIsShownAtMost() {
        IndustryCourse course = IndustryMeasure.of(steady("DEMO", 400, 0), "Halbleiter",
                List.of(steady("A", 400, 0.001), steady("B", 400, 0.001), steady("C", 400, 0.001))).orElseThrow();
        assertEquals(251, course.days().size());
        assertEquals((Math.pow(1.001, 250) - 1) * 100, course.industryChange(250).orElseThrow(), 1e-6);
    }
}
