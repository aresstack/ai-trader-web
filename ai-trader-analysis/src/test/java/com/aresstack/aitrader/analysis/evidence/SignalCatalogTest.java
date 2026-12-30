package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalCatalogTest {
    private final SignalCatalog catalog = SignalCatalog.standard();
    private final InventedMarket market = new InventedMarket(11, Situation.Market.US, 1100, 0);

    @Test void everySignalHasItsOwnIdANameAndARule() {
        Set<String> ids = new HashSet<>();
        Set<String> labels = new HashSet<>();
        for (EvidenceSubject subject : catalog.subjects()) {
            assertTrue(ids.add(subject.id()), subject.id());
            assertTrue(labels.add(subject.family() + subject.label()), subject.label());
            assertFalse(subject.rule().isBlank(), subject.id());
            assertFalse(subject.label().contains("_"), subject.label());
        }
    }

    /** The window that lists them leads to the glossary with these words; whether it knows them all is tested there. */
    @Test void aSignalIsExplainedByWhatItIsAbout() {
        Map<String, String> terms = catalog.subjects().stream().collect(Collectors.toMap(EvidenceSubject::id, SignalTerms::of));
        assertEquals("Doppelboden", terms.get(EvidenceIds.pattern("double-bottom")));
        assertEquals("Doppelboden", terms.get(EvidenceIds.breakout("double-bottom")));
        assertEquals("Doppelboden", terms.get(EvidenceIds.failure("double-bottom")));
        assertEquals("Rechteck", terms.get(EvidenceIds.breakout("rectangle", false)));
        assertEquals("Harami Cross (bullisch)", terms.get(EvidenceIds.pattern("harami-cross-bullish")), "not the shorter name of another pattern");
        assertEquals("Aufwärtstrend", terms.get(EvidenceIds.pattern("auto-trend", true)));
        assertEquals("Todeskreuz", terms.get(EvidenceIds.indicator("sma-50-200", false)));
        assertEquals(IndicatorType.MACD.label(), terms.get(EvidenceIds.indicator("macd", true)));
        assertEquals("Rücksetzer", terms.get(EvidenceIds.pullback("day-loss-3")));
        assertEquals("Kerzenmuster", terms.get(EvidenceIds.strategyBuy("k24-candle-patterns")));
    }

    @Test void everyPatternOfTheCatalogueIsMeasured() {
        Set<String> ids = catalog.subjects().stream().map(EvidenceSubject::id).collect(Collectors.toSet());
        for (PatternKind kind : PatternKind.values()) {
            assertTrue(ids.contains(EvidenceIds.pattern(kind.id())) || ids.contains(EvidenceIds.pattern(kind.id(), true)), kind.id());
        }
    }

    @Test void actingOnAPatternIsAMeasuredSignalOfTheExpectedDirection() {
        Map<String, Expectation> expected = catalog.subjects().stream().collect(Collectors.toMap(EvidenceSubject::id, EvidenceSubject::expectation));
        for (PatternKind kind : PatternKind.values()) {
            for (boolean upwards : new boolean[] {true, false}) {
                Expectation direction = switch (kind.direction()) {
                    case BULLISH -> Expectation.HIGHER;
                    case BEARISH -> Expectation.LOWER;
                    case NEUTRAL -> kind.category() == PatternCategory.CANDLE ? Expectation.OPEN : upwards ? Expectation.HIGHER : Expectation.LOWER;
                };
                assertEquals(direction, expected.get(PatternSubjects.acting(kind, upwards)), kind.id() + (upwards ? " upwards" : " downwards"));
            }
        }
    }

    /** What was found for a day must not change when the days after it become known. */
    @Test void noSignalLooksIntoTheFuture() {
        for (int share = 0; share < 3; share++) {
            List<DailyBar> bars = market.bars(share);
            Map<String, int[]> later = catalog.find(history(bars));
            for (int days : new int[] {300, 555, 820}) {
                Map<String, int[]> then = catalog.find(history(bars.subList(0, days)));
                Set<String> subjects = new TreeSet<>(later.keySet());
                subjects.addAll(then.keySet());
                for (String subject : subjects) {
                    int[] known = Arrays.stream(later.getOrDefault(subject, new int[0])).filter(index -> index < days).toArray();
                    assertArrayEquals(known, then.getOrDefault(subject, new int[0]), subject + " after " + days + " days");
                }
            }
        }
    }

    /** A signal that never shows is a rule that broke unnoticed; only the rarest formations may be missing in so little history. */
    @Test void everySignalIsKnownAndShowsSomewhere() {
        Set<String> ids = catalog.subjects().stream().map(EvidenceSubject::id).collect(Collectors.toCollection(TreeSet::new));
        Set<String> seen = new HashSet<>();
        for (int share = 0; share < 16; share++) seen.addAll(catalog.find(market.share(share)).keySet());
        assertTrue(ids.containsAll(seen));
        ids.removeAll(seen);
        ids.removeIf(id -> id.contains("pennant") || id.contains("kicking") || id.contains("abandoned-baby"));
        assertEquals(Set.of(), ids);
    }

    @Test void theIdOfAChartPatternLeadsToItsMeasurement() {
        PriceHistory prices = market.share(2);
        Map<String, int[]> found = catalog.find(prices);
        List<PatternMatch> matches = PatternRegistry.standard().detect(
                PatternSeries.of(prices.opens(), prices.highs(), prices.lows(), prices.closes()), EnumSet.allOf(PatternKind.class));
        assertFalse(matches.isEmpty());
        for (PatternMatch match : matches) {
            String id = PatternSubjects.of(match);
            boolean resolved = match.status() == PatternMatch.Status.CONFIRMED || match.status() == PatternMatch.Status.FAILED;
            int day = resolved && (id.contains("/breakout") || id.endsWith("/failure")) ? match.resolvedIndex() : match.knownIndex();
            assertTrue(Arrays.binarySearch(found.getOrDefault(id, new int[0]), day) >= 0, id + " at " + day);
        }
    }

    @Test void theFingerprintOfTheRulesStaysTheSame() {
        assertEquals(catalog.rules(), SignalCatalog.standard().rules());
        assertEquals(catalog.rules(), catalog.rules());
    }

    /** Not every tolerance shows in the invented history the fingerprint looks at. */
    @Test void everyToleranceChangesTheFingerprint() {
        PatternSettings normal = PatternSettings.defaults();
        Set<String> choices = new HashSet<>(Set.of(new PatternSubjects(normal).choices()));
        for (PatternTolerance tolerance : PatternTolerance.values()) {
            double other = normal.value(tolerance) == tolerance.most() ? tolerance.least() : tolerance.most();
            assertTrue(choices.add(new PatternSubjects(normal.with(tolerance, other)).choices()), tolerance.id());
        }
        assertFalse(catalog.rules().equals(SignalCatalog.standard(normal.with(PatternTolerance.TRADED_SHARE, 0.5)).rules()));
    }

    @Test void aShareKeepsWhatAnOutcomeNeeds() {
        PriceHistory prices = market.share(1);
        ShareSignals share = catalog.examine(prices);
        assertEquals(prices.size(), share.size());
        assertEquals("us/DEMO-us1", share.key());
        assertEquals(prices.stamp(), share.stamp());
        assertEquals((float) prices.open(500), share.open()[500]);
        assertEquals(0, share.trend()[100]);
        assertTrue(share.trend()[500] > 0);
        assertEquals(LocalDate.ofEpochDay(share.days()[0]), market.bars(1).get(0).session());
    }

    private static PriceHistory history(List<DailyBar> bars) {
        return PriceHistory.of("DEMO", "", Situation.Market.US, bars, LocalDate.MAX, List.of());
    }
}
