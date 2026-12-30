package com.aresstack.aitrader.analysis.pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The catalogue of tolerances, their ready sets and the one set the application uses. */
class PatternSettingsTest {
    @AfterEach void back() {
        PatternRules.use(PatternSettings.defaults());
    }

    @Test void everyToleranceIsDescribedAndItsReadyValuesAreAllowed() {
        Set<String> ids = new HashSet<>();
        for (PatternTolerance tolerance : PatternTolerance.values()) {
            assertTrue(ids.add(tolerance.id()), tolerance.id() + " twice");
            assertEquals(Optional.of(tolerance), PatternTolerance.byId(tolerance.id()));
            assertFalse(tolerance.label().isBlank());
            assertTrue(tolerance.explanation().endsWith("."), tolerance.explanation());
            assertTrue(tolerance.least() < tolerance.most() && tolerance.step() > 0, tolerance.id());
            for (PatternStrictness strictness : PatternStrictness.values()) {
                double value = tolerance.value(strictness);
                assertEquals(value, tolerance.limit(value), tolerance.id() + " " + strictness);
            }
            assertTrue(tolerance.group().tolerances().contains(tolerance));
        }
        assertEquals(PatternTolerance.values().length, java.util.Arrays.stream(PatternTolerance.Group.values())
                .mapToInt(group -> group.tolerances().size()).sum());
        assertEquals(Optional.empty(), PatternTolerance.byId("nonsense"));
    }

    @Test void aChangedValueMakesTheSetOnesOwnAndIsKeptWithinItsLimits() {
        PatternSettings normal = PatternSettings.defaults();
        assertEquals(Optional.of(PatternStrictness.NORMAL), normal.strictness());
        assertTrue(normal.differences(PatternStrictness.NORMAL).isEmpty());
        PatternSettings own = normal.with(PatternTolerance.LEAST_GAP, 0.4);
        assertEquals(Optional.empty(), own.strictness());
        assertEquals(Map.of(PatternTolerance.LEAST_GAP, 0.4), own.differences(PatternStrictness.NORMAL));
        assertEquals(0.25, normal.value(PatternTolerance.LEAST_GAP), "the other one is untouched");
        assertNotEquals(normal, own);
        assertEquals(normal, own.with(PatternTolerance.LEAST_GAP, 0.25));
        assertEquals(normal.hashCode(), own.with(PatternTolerance.LEAST_GAP, 0.25).hashCode());
        assertEquals(PatternTolerance.LEAST_GAP.most(), own.with(PatternTolerance.LEAST_GAP, 99).value(PatternTolerance.LEAST_GAP));
        assertEquals(PatternTolerance.LEAST_GAP.value(PatternStrictness.NORMAL), own.with(PatternTolerance.LEAST_GAP, Double.NaN).value(PatternTolerance.LEAST_GAP));
        assertEquals(PatternStrictness.STRICT, PatternStrictness.byId("strict"));
        assertEquals(PatternStrictness.NORMAL, PatternStrictness.byId("whatever"));
    }

    @Test void everybodyRecognisesWithTheSetInForceAndHearsOfAChange() {
        PatternSeries quiet = PatternFixtures.after(PatternFixtures.Trend.FLAT, new double[] {100, 100.6, 99.4, 100.05});
        PatternRegistry registry = PatternRegistry.standard();
        AtomicInteger heard = new AtomicInteger();
        Runnable broken = PatternRules.observe(() -> {
            throw new IllegalStateException("a window that is gone");
        });
        Runnable end = PatternRules.observe(heard::incrementAndGet);
        try {
            assertEquals(List.of(), registry.detect(quiet, EnumSet.of(PatternKind.DOJI)));
            PatternRules.use(PatternSettings.of(PatternStrictness.LOOSE));
            assertSame(PatternSettings.of(PatternStrictness.LOOSE), PatternRules.inForce());
            assertEquals(1, heard.get(), "told although the listener before it failed");
            assertEquals(1, registry.detect(quiet, EnumSet.of(PatternKind.DOJI)).size());
            PatternRules.use(PatternSettings.of(PatternStrictness.LOOSE));
            assertEquals(1, heard.get(), "nothing has changed");
        } finally {
            end.run();
            broken.run();
        }
        PatternRules.use(PatternSettings.defaults());
        assertEquals(1, heard.get(), "no longer listening");
    }
}
