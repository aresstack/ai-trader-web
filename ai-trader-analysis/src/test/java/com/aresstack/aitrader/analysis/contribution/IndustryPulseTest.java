package com.aresstack.aitrader.analysis.contribution;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The industry arrows on the cases Angelo and the coordinator named. */
class IndustryPulseTest {
    private static final int CALM = 40;
    private static final int SPAN = 5;
    private static final int COLUMNS = CALM + SPAN + 1;

    private record Share(String id, String group, double weight, double drift) { }

    /** Forty calm minutes of ordinary wobble, then five minutes in which each share drifts by its own percent per minute. */
    private static ContributionMatrix matrix(Share... shares) {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        Instant[] times = new Instant[COLUMNS];
        double[] level = new double[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            times[i] = start.plusSeconds(60L * i);
            level[i] = 20_000;
        }
        List<MemberSeries> members = new ArrayList<>();
        Map<String, Double> weights = new LinkedHashMap<>();
        for (int k = 0; k < shares.length; k++) {
            double[] closes = new double[COLUMNS];
            closes[0] = 100;
            for (int i = 1; i < COLUMNS; i++) {
                double wobble = ((i + k) % 2 == 0 ? 1 : -1) * 0.05 * (1 + 0.1 * k * k);
                closes[i] = closes[i - 1] * (1 + (wobble + (i > CALM ? shares[k].drift() : 0)) / 100);
            }
            members.add(new MemberSeries(shares[k].id(), shares[k].id(), shares[k].group(), closes, null, null, ""));
            weights.put(shares[k].id(), shares[k].weight());
        }
        return IndexContributionCalculator.compute(new IndexSeries(times, level, Duration.ofMinutes(1)), members,
                new IndexWeights(weights, 0, IndexWeights.Quality.PUBLISHED, "Test", null));
    }

    private static IndustryPulse pulse(ContributionMatrix matrix, String group) {
        return IndustryPulse.of(matrix, CALM + 1, CALM + SPAN, 0.15).stream().filter(pulse -> pulse.group().equals(group)).findFirst().orElseThrow();
    }

    private static Share[] market(Share... first) {
        List<Share> all = new ArrayList<>(List.of(first));
        for (int i = 0; i < 6; i++) all.add(new Share("R" + i, "Rest" + i, 0.1, 0));
        return all.toArray(Share[]::new);
    }

    @Test void oneShareAloneGivesItsIndustryAnArrow() {
        IndustryPulse software = pulse(matrix(market(new Share("SAP", "Software", 0.15, 0.3))), "Software");
        assertEquals(IndustryPulse.Direction.UP, software.direction());
        assertTrue(software.single());
        assertTrue(software.breaksAway(), "the rest of the index stands still");
    }

    /** Angelo's example: the energy shares rise together. */
    @Test void twoSharesGoingTheSameWayMoveTheirIndustry() {
        IndustryPulse energy = pulse(matrix(market(new Share("RWE", "Energie", 0.03, 0.25), new Share("EON", "Energie", 0.04, 0.2))), "Energie");
        assertEquals(IndustryPulse.Direction.UP, energy.direction());
        assertEquals(2, energy.rising());
        assertTrue(energy.together() > 0.9);
        assertFalse(energy.divided());
        assertEquals("", energy.carriedBy());
    }

    @Test void twoSharesGoingOppositeWaysCancelOut() {
        IndustryPulse cars = pulse(matrix(market(new Share("A", "Auto", 0.05, 0.3), new Share("B", "Auto", 0.05, -0.3))), "Auto");
        assertEquals(IndustryPulse.Direction.FLAT, cars.direction());
        assertTrue(cars.divided());
    }

    @Test void oneHeavyShareCarryingTheMoveIsNamed() {
        IndustryPulse tech = pulse(matrix(market(new Share("BIG", "Technik", 0.12, 0.4), new Share("S1", "Technik", 0.01, 0),
                new Share("S2", "Technik", 0.01, 0))), "Technik");
        assertEquals(IndustryPulse.Direction.UP, tech.direction());
        assertEquals("BIG", tech.carriedBy());
    }

    @Test void whenTheWholeMarketFallsAnIndustryFallsButDoesNotBreakAway() {
        Share[] all = {new Share("B1", "Banken", 0.1, -0.3), new Share("B2", "Banken", 0.1, -0.3), new Share("C1", "Chemie", 0.1, -0.3),
                new Share("C2", "Chemie", 0.1, -0.3), new Share("P1", "Pharma", 0.1, -0.3), new Share("P2", "Pharma", 0.1, -0.3)};
        IndustryPulse banks = pulse(matrix(all), "Banken");
        assertEquals(IndustryPulse.Direction.DOWN, banks.direction());
        assertFalse(banks.breaksAway(), "it only goes with the market: " + banks);
    }

    @Test void ordinaryWobbleIsUnchanged() {
        IndustryPulse calm = pulse(matrix(market(new Share("C1", "Chemie", 0.05, 0.004), new Share("C2", "Chemie", 0.05, 0.004))), "Chemie");
        assertEquals(IndustryPulse.Direction.FLAT, calm.direction());
    }

    /** Too little history to know what is usual: a fixed threshold decides. */
    @Test void withoutHistoryAFixedThresholdDecides() {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        IndexSeries index = new IndexSeries(new Instant[] {start, start.plusSeconds(60)}, new double[] {1_000, 1_001}, Duration.ofMinutes(1));
        ContributionMatrix matrix = IndexContributionCalculator.compute(index, List.of(
                new MemberSeries("E", "E", "Energie", new double[] {100, 101}, null, null, ""),
                new MemberSeries("C", "C", "Chemie", new double[] {100, 100.05}, null, null, "")), null);
        List<IndustryPulse> pulses = IndustryPulse.of(matrix, 1, 1, 0.15);
        assertEquals(IndustryPulse.Direction.UP, pulses.stream().filter(p -> p.group().equals("Energie")).findFirst().orElseThrow().direction());
        assertEquals(IndustryPulse.Direction.FLAT, pulses.stream().filter(p -> p.group().equals("Chemie")).findFirst().orElseThrow().direction());
    }

    /** Up ten percent and down ten percent is minus one percent, not zero. */
    @Test void returnsOverSeveralIntervalsAreChained() {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        IndexSeries index = new IndexSeries(new Instant[] {start, start.plusSeconds(60), start.plusSeconds(120)}, new double[] {1_000, 1_000, 1_000},
                Duration.ofMinutes(1));
        ContributionMatrix matrix = IndexContributionCalculator.compute(index,
                List.of(new MemberSeries("E", "E", "Energie", new double[] {100, 110, 99}, null, null, "")), null);
        IndustryPulse energy = IndustryPulse.of(matrix, 1, 2, 0.15).get(0);
        assertEquals(-1, energy.move(), 1e-9);
        assertEquals(IndustryPulse.Direction.DOWN, energy.direction());
    }

    /** With weights for only some members nobody is called the carrier because the others lack a weight. */
    @Test void aMemberWithoutAWeightIsNotMistakenForTheCarrier() {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        IndexSeries index = new IndexSeries(new Instant[] {start, start.plusSeconds(60)}, new double[] {1_000, 1_001}, Duration.ofMinutes(1));
        ContributionMatrix matrix = IndexContributionCalculator.compute(index, List.of(
                new MemberSeries("A", "A", "Energie", new double[] {100, 101}, null, null, ""),
                new MemberSeries("B", "B", "Energie", new double[] {100, 101}, null, null, "")),
                new IndexWeights(Map.of("A", 0.05), 0, IndexWeights.Quality.ESTIMATED, "Test", null));
        assertEquals("", IndustryPulse.of(matrix, 1, 1, 0.15).get(0).carriedBy());
    }

    /** Two members alike, one up ten percent and one down ten percent: the industry has not moved. */
    @Test void oppositeMovesOfEqualMembersCancelOut() {
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        IndexSeries index = new IndexSeries(new Instant[] {start, start.plusSeconds(60)}, new double[] {1_000, 1_000}, Duration.ofMinutes(1));
        ContributionMatrix matrix = IndexContributionCalculator.compute(index, List.of(
                new MemberSeries("A", "A", "Energie", new double[] {100, 110}, null, null, ""),
                new MemberSeries("B", "B", "Energie", new double[] {100, 90}, null, null, "")), null);
        IndustryPulse energy = IndustryPulse.of(matrix, 1, 1, 0.15).get(0);
        assertEquals(0, energy.move(), 1e-9);
        assertEquals(IndustryPulse.Direction.FLAT, energy.direction());
    }
}
