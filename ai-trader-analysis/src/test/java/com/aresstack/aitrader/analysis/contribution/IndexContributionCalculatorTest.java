package com.aresstack.aitrader.analysis.contribution;

import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Cell;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Order;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Unit;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Acceptance cases A to G of the index contribution view; H to J are checked in the desktop module. */
class IndexContributionCalculatorTest {
    private static final Instant START = Instant.parse("2026-03-02T09:00:00Z");
    private static final Duration STEP = Duration.ofMinutes(5);
    private static final double NAN = Double.NaN;

    private static IndexSeries index(double... closes) {
        Instant[] times = new Instant[closes.length];
        for (int i = 0; i < closes.length; i++) times[i] = START.plus(STEP.multipliedBy(i));
        return new IndexSeries(times, closes, STEP);
    }

    private static MemberSeries member(String id, double... closes) {
        return new MemberSeries(id, id, closes);
    }

    /** Weights that hold at the first close, so the examples read like the specification. */
    private static IndexWeights weights(Object... idAndWeight) {
        Map<String, Double> weights = new LinkedHashMap<>();
        for (int i = 0; i < idAndWeight.length; i += 2) weights.put((String) idAndWeight[i], (Double) idAndWeight[i + 1]);
        return new IndexWeights(weights, 0, IndexWeights.Quality.PUBLISHED, "Test", START);
    }

    @Test void caseA_weightTimesReturnGivesPoints_andRankingDiffersBetweenPercentAndPoints() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(25_000, 24_957.5),
                List.of(member("A", 100, 98), member("B", 100, 95), member("C", 100, 101)),
                weights("A", 0.10, "B", 0.01, "C", 0.08));
        assertEquals(-50, matrix.rows().get(0).value(1, Unit.POINTS), 1e-9);
        assertEquals(-12.5, matrix.rows().get(1).value(1, Unit.POINTS), 1e-9);
        assertEquals(20, matrix.rows().get(2).value(1, Unit.POINTS), 1e-9);
        assertEquals(0.10, matrix.rows().get(0).startWeight(1, matrix), 1e-12);
        String byPoints = matrix.summarize(1, 1, Unit.POINTS, Order.NET).lines().get(0).row().member().id();
        String byPercent = matrix.summarize(1, 1, Unit.PERCENT, Order.NET).lines().get(0).row().member().id();
        assertEquals("A", byPoints);
        assertEquals("B", byPercent);
        assertNotEquals(byPoints, byPercent);
    }

    @Test void caseB_oppositeMoversStayVisibleWhenTheIndexIsFlat() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 10_000),
                List.of(member("UP", 100, 106), member("DOWN", 100, 94), member("FLAT", 50, 50)),
                weights("UP", 0.10, "DOWN", 0.10, "FLAT", 0.10));
        ContributionMatrix.Summary summary = matrix.summarize(1, 1, Unit.POINTS, Order.NET);
        assertEquals(0, summary.indexChange(), 1e-9);
        assertEquals(60, summary.positive(), 1e-9);
        assertEquals(-60, summary.negative(), 1e-9);
        assertEquals(0, summary.difference(), 1e-9);
        assertEquals(Set.of("UP", "DOWN"), Set.of(summary.lines().get(0).row().member().id(), summary.lines().get(1).row().member().id()));
        assertEquals(1, summary.rising());
        assertEquals(1, summary.falling());
        assertEquals(1, summary.unchanged());
        assertEquals(0, matrix.indexPercent(1), 1e-12);
        assertFalse(Double.isInfinite(summary.lines().get(2).net()));
    }

    @Test void caseC_otherMembersAndDifferenceAreKeptApart() {
        // Index -90; known contributions -85, of which the two shown members -70.
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 9_910),
                List.of(member("T1", 100, 96), member("T2", 100, 97), member("R1", 100, 99), member("R2", 100, 99.5)),
                weights("T1", 0.10, "T2", 0.10, "R1", 0.10, "R2", 0.10));
        ContributionMatrix.Summary summary = matrix.summarize(1, 1, Unit.POINTS, Order.NET);
        ContributionMatrix.Shown shown = summary.shown(2, Set.of());
        assertEquals(-90, summary.indexChange(), 1e-9);
        assertEquals(-85, summary.known(), 1e-9);
        assertEquals(-70, shown.visible().stream().mapToDouble(ContributionMatrix.Line::net).sum(), 1e-9);
        assertEquals(-15, shown.others(), 1e-9);
        assertEquals(2, shown.otherCount());
        assertEquals(-5, summary.difference(), 1e-9);
        assertEquals(-5, matrix.difference(1), 1e-9);
    }

    @Test void caseD_aMoveThatCancelsOutKeepsBothCellsAndItsLargestImpulse() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 9_970, 10_000),
                List.of(member("X", 100, 97, 100), member("Y", 100, 100, 100.5)), weights("X", 0.10, "Y", 0.10));
        ContributionMatrix.Row x = matrix.rows().get(0);
        assertEquals(-30, x.value(1, Unit.POINTS), 1e-9);
        assertEquals(30, x.value(2, Unit.POINTS), 1e-9);
        ContributionMatrix.Summary net = matrix.summarize(1, 2, Unit.POINTS, Order.NET);
        ContributionMatrix.Line line = net.lines().stream().filter(l -> l.row() == x).findFirst().orElseThrow();
        assertEquals(0, line.net(), 1e-9);
        assertEquals(30, Math.abs(line.impulse()), 1e-9);
        assertEquals("Y", net.lines().get(0).row().member().id());
        assertEquals("X", matrix.summarize(1, 2, Unit.POINTS, Order.IMPULSE).lines().get(0).row().member().id());
        assertEquals(0, matrix.cumulative(x, 1, 2, Unit.PERCENT), 1e-9);
    }

    @Test void caseE_aNewMemberContributesOnlyFromItsEffectiveDate() {
        Instant change = START.plus(STEP.multipliedBy(2));
        MemberSeries leaving = new MemberSeries("OLD", "OLD", "", new double[] {100, 101, 102, 103}, null, change, "");
        MemberSeries joining = new MemberSeries("NEW", "NEW", "", new double[] {50, 52, 54, 56}, change, null, "");
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 10_010, 10_020, 10_030),
                List.of(leaving, joining), new IndexWeights(Map.of("OLD", 0.1, "NEW", 0.1), -1, IndexWeights.Quality.PUBLISHED, "Test", null));
        ContributionMatrix.Row oldRow = matrix.rows().get(0);
        ContributionMatrix.Row newRow = matrix.rows().get(1);
        assertEquals(Cell.VALUE, oldRow.cell(1));
        assertEquals(Cell.NOT_MEMBER, oldRow.cell(2));
        assertEquals(Cell.NOT_MEMBER, oldRow.cell(3));
        assertEquals(Cell.NOT_MEMBER, newRow.cell(1));
        // The first column of membership has no previous close as a member; the price move before joining is not counted.
        assertEquals(Cell.MISSING, newRow.cell(2));
        assertEquals(Cell.VALUE, newRow.cell(3));
        assertTrue(Double.isNaN(newRow.value(1, Unit.POINTS)));
        assertEquals(2.0 / 54 * 100, newRow.value(3, Unit.PERCENT), 1e-9);
    }

    @Test void caseF_splitCausesNoCrash_andDistributionDependsOnTheIndexVariant() {
        Instant ex = START.plus(STEP.multipliedBy(2));
        IndexSeries index = index(10_000, 10_000, 10_000, 10_000);
        List<MemberSeries> members = List.of(member("S", 200, 200, 100, 100), member("D", 100, 100, 97, 97));
        IndexWeights weights = weights("S", 0.10, "D", 0.10);
        List<CorporateAction> actions = List.of(new CorporateAction("S", CorporateAction.Kind.SPLIT, ex, 2),
                new CorporateAction("D", CorporateAction.Kind.DISTRIBUTION, ex, 3));
        ContributionMatrix performance = IndexContributionCalculator.compute(index, members, weights, actions, IndexVariant.PERFORMANCE, false);
        ContributionMatrix price = IndexContributionCalculator.compute(index, members, weights, actions, IndexVariant.PRICE, false);
        assertEquals(0, performance.rows().get(0).value(2, Unit.PERCENT), 1e-9);
        assertEquals(0, performance.rows().get(0).value(2, Unit.POINTS), 1e-9);
        assertEquals(0, performance.rows().get(1).value(2, Unit.POINTS), 1e-9);
        assertEquals(-30, price.rows().get(1).value(2, Unit.POINTS), 1e-9);
        // Prices the source already adjusted are not corrected a second time.
        ContributionMatrix adjusted = IndexContributionCalculator.compute(index, List.of(member("S", 100, 100, 100, 100)), weights, actions,
                IndexVariant.PERFORMANCE, true);
        assertEquals(0, adjusted.rows().get(0).value(2, Unit.PERCENT), 1e-9);
    }

    @Test void aDistributionIsReinvested_soLaterMovesCountOnTheLargerHolding() {
        Instant ex = START.plus(STEP);
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(1_000, 1_000, 1_010),
                List.of(member("D", 100, 90, 99)), weights("D", 0.10),
                List.of(new CorporateAction("D", CorporateAction.Kind.DISTRIBUTION, ex, 10)), IndexVariant.PERFORMANCE, false);
        assertEquals(0, matrix.rows().get(0).value(1, Unit.POINTS), 1e-9);
        // 90 to 99 is 10 percent on a holding worth 100 again after the reinvestment.
        assertEquals(10, matrix.rows().get(0).value(2, Unit.POINTS), 1e-9);
        assertEquals(10, matrix.rows().get(0).value(2, Unit.PERCENT), 1e-9);
    }

    @Test void caseG_withoutWeightsThePercentViewWorks_andAMissingPriceIsNotZero() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 10_010, 10_020, 10_030),
                List.of(member("P", 100, 101, NAN, 103), member("Z", 10, 10, 10, 10), member("NONE", NAN, NAN, NAN, NAN)), null);
        assertFalse(matrix.hasPoints());
        ContributionMatrix.Row p = matrix.rows().get(0);
        assertEquals(1, p.value(1, Unit.PERCENT), 1e-9);
        assertEquals(Cell.MISSING, p.cell(2));
        assertTrue(Double.isNaN(p.value(2, Unit.PERCENT)));
        assertEquals(Cell.VALUE, matrix.rows().get(1).cell(2));
        assertEquals(0, matrix.rows().get(1).value(2, Unit.PERCENT), 1e-12);
        // The next price is compared with the last known one.
        assertEquals(2.0 / 101 * 100, p.value(3, Unit.PERCENT), 1e-9);
        ContributionMatrix.Summary summary = matrix.summarize(1, 3, Unit.PERCENT, Order.NET);
        assertTrue(Double.isNaN(summary.positive()));
        assertTrue(Double.isNaN(summary.difference()));
        assertEquals(1, summary.unknown());
        assertEquals(1, summary.unchanged());
        assertEquals(3, matrix.coverage().members());
        assertEquals(2, matrix.coverage().priced());
        assertTrue(Double.isNaN(matrix.difference(1)));
    }

    @Test void knownWeightsAreNeverScaledUpTo100Percent() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(10_000, 10_100),
                List.of(member("W", 100, 101), member("U", 100, 101)), weights("W", 0.40));
        assertEquals(40, matrix.rows().get(0).value(1, Unit.POINTS), 1e-9);
        assertTrue(Double.isNaN(matrix.rows().get(1).value(1, Unit.POINTS)));
        assertEquals(60, matrix.difference(1), 1e-9);
        assertEquals(0.40, matrix.coverage().weightSum(), 1e-12);
        assertEquals(1, matrix.coverage().weighted());
    }

    @Test void weightsAtTheEndAreCarriedBackWithThePrices_andLongSelectionsAddPointsAndChainReturns() {
        // One member is the whole index: its contributions must reproduce the index exactly.
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(1_000, 1_100, 990, 1_089),
                List.of(member("ALL", 10, 11, 9.9, 10.89)),
                new IndexWeights(Map.of("ALL", 1.0), -1, IndexWeights.Quality.ESTIMATED, "Test", null));
        ContributionMatrix.Row row = matrix.rows().get(0);
        assertEquals(100, row.value(1, Unit.POINTS), 1e-9);
        assertEquals(-110, row.value(2, Unit.POINTS), 1e-9);
        assertEquals(89, matrix.cumulative(row, 1, 3, Unit.POINTS), 1e-9);
        assertEquals(8.9, matrix.cumulative(row, 1, 3, Unit.PERCENT), 1e-9);
        assertEquals(0, matrix.summarize(1, 3, Unit.POINTS, Order.NET).difference(), 1e-9);
    }

    @Test void aColumnAfterAPauseIsMarkedAsOpeningGap() {
        Instant[] times = {START, START.plus(STEP), START.plus(Duration.ofHours(16))};
        ContributionMatrix matrix = IndexContributionCalculator.compute(new IndexSeries(times, new double[] {100, 101, 103}, STEP),
                List.of(member("A", 10, 10.1, 10.3)), null);
        assertFalse(matrix.opensAfterGap(1));
        assertTrue(matrix.opensAfterGap(2));
    }

    @Test void theStartWeightIsCarriedAlsoThroughAnUnchangedInterval() {
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(1_000, 1_100, 1_100),
                List.of(member("M", 100, 200, 200)), weights("M", 0.10));
        assertEquals(0.10, matrix.rows().get(0).startWeight(1, matrix), 1e-12);
        assertEquals(200.0 / 1_100, matrix.rows().get(0).startWeight(2, matrix), 1e-12);
    }

    @Test void aDistributionBeforeASplitIsPutOnTheSameShareCount() {
        Instant ex = START.plus(STEP);
        Instant split = START.plus(STEP.multipliedBy(2));
        // The split is listed first on purpose: the order of the actions must not matter.
        List<CorporateAction> actions = List.of(new CorporateAction("M", CorporateAction.Kind.SPLIT, split, 2),
                new CorporateAction("M", CorporateAction.Kind.DISTRIBUTION, ex, 2));
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(1_000, 1_000, 1_000), List.of(member("M", 100, 98, 49)),
                weights("M", 0.10), actions, IndexVariant.PERFORMANCE, false);
        assertEquals(0, matrix.rows().get(0).value(1, Unit.PERCENT), 1e-9);
        assertEquals(0, matrix.rows().get(0).value(2, Unit.PERCENT), 1e-9);
        assertEquals(0, matrix.rows().get(0).value(1, Unit.POINTS), 1e-9);
    }

    @Test void priceWeightingUsesThePriceShare() {
        List<MemberSeries> members = List.of(member("A", 300, 303), member("B", 100, 100));
        IndexWeights weights = IndexWeights.byPrice(members, 0, "Preisgewichtung");
        assertEquals(0.75, weights.weights().get("A"), 1e-12);
        ContributionMatrix matrix = IndexContributionCalculator.compute(index(4_000, 4_030), members, weights);
        assertEquals(30, matrix.rows().get(0).value(1, Unit.POINTS), 1e-9);
        assertEquals(0, matrix.difference(1), 1e-9);
    }
}
