package com.aresstack.aitrader.analysis.contribution;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustryPulseTest {
    private static ContributionMatrix matrix(MemberSeries... members) {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        IndexSeries index = new IndexSeries(new Instant[] {start, start.plusSeconds(60)}, new double[] {1_000, 1_001}, Duration.ofMinutes(1));
        Map<String, Double> weights = new java.util.LinkedHashMap<>();
        for (MemberSeries member : members) weights.put(member.id(), 0.1);
        return IndexContributionCalculator.compute(index, List.of(members), new IndexWeights(weights, 0, IndexWeights.Quality.PUBLISHED, "Test", null));
    }

    private static MemberSeries member(String id, String group, double from, double to) {
        return new MemberSeries(id, id, group, new double[] {from, to}, null, null, "");
    }

    private static IndustryPulse pulse(List<IndustryPulse> pulses, String group) {
        return pulses.stream().filter(pulse -> pulse.group().equals(group)).findFirst().orElseThrow();
    }

    /** Angelo's example: three energy shares rise together, so the industry moves. */
    @Test void anIndustryMovesWhenItsMembersGoTheSameWay() {
        List<IndustryPulse> pulses = IndustryPulse.of(matrix(member("E1", "Energie", 100, 101), member("E2", "Energie", 50, 50.4),
                member("E3", "Energie", 20, 20.3), member("B1", "Banken", 10, 9.9), member("B2", "Banken", 10, 9.95)), 1, 1, 0.15);
        IndustryPulse energy = pulse(pulses, "Energie");
        assertEquals(IndustryPulse.Direction.UP, energy.direction());
        assertEquals(3, energy.rising());
        assertEquals(IndustryPulse.Direction.DOWN, pulse(pulses, "Banken").direction());
        assertEquals("Energie", pulses.get(0).group(), "largest influence first");
    }

    /** One share jumping while the others stand still is not the industry. */
    @Test void oneLargeMoverAloneIsNotAnIndustryMove() {
        List<IndustryPulse> pulses = IndustryPulse.of(matrix(member("S1", "Software", 100, 104), member("S2", "Software", 50, 50),
                member("S3", "Software", 20, 19.99)), 1, 1, 0.15);
        IndustryPulse software = pulse(pulses, "Software");
        assertEquals(IndustryPulse.Direction.FLAT, software.direction());
        assertTrue(software.mixed(0.15));
    }

    @Test void aSmallWobbleIsUnchanged_andASingleShareIsMarked() {
        List<IndustryPulse> pulses = IndustryPulse.of(matrix(member("C1", "Chemie", 100, 100.05), member("C2", "Chemie", 100, 100.08),
                member("T1", "Telekom", 10, 10.1), member("X", "", 10, 12)), 1, 1, 0.15);
        assertEquals(IndustryPulse.Direction.FLAT, pulse(pulses, "Chemie").direction());
        assertFalse(pulse(pulses, "Chemie").mixed(0.15));
        assertTrue(pulse(pulses, "Telekom").single());
        assertEquals(IndustryPulse.Direction.UP, pulse(pulses, "Telekom").direction());
        assertEquals(2, pulses.size(), "a member without an industry forms none");
    }
}
