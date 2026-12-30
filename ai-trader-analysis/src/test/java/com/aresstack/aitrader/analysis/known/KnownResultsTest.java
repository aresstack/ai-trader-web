package com.aresstack.aitrader.analysis.known;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The check run "Stimmt das?": the program against results that were worked out without it by
 * {@code tools/known-results/recalculate.py}. Every question is a test of its own. A question the program misses is
 * settled by the definition of the figure, never by copying the program's answer into the file.
 */
class KnownResultsTest {
    private static final Map<String, Function<KnownCase, Map<String, ? extends Number>>> PROGRAM = new HashMap<>();

    static {
        PROGRAM.putAll(CostAnswers.ALL);
        PROGRAM.putAll(ProductAnswers.ALL);
        PROGRAM.putAll(DepotAnswers.ALL);
        PROGRAM.putAll(IndicatorAnswers.ALL);
    }

    @TestFactory Stream<DynamicTest> theProgramFindsTheKnownResult() {
        return KnownCase.all().stream().map(known -> DynamicTest.dynamicTest(known.toString(),
                () -> assertEquals(List.of(), known.missed(PROGRAM.get(known.calculation()).apply(known)), known::toString)));
    }

    @Test void atLeastFiftyQuestionsAndEveryCalculationIsAsked() {
        List<KnownCase> cases = KnownCase.all();
        assertTrue(cases.size() >= 50, () -> cases.size() + " questions");
        assertEquals(Set.of("Kosten", "Derivate", "Depot", "Indikatoren"), cases.stream().map(KnownCase::area).collect(Collectors.toSet()));
        assertEquals(PROGRAM.keySet(), cases.stream().map(KnownCase::calculation).collect(Collectors.toSet()));
    }
}
