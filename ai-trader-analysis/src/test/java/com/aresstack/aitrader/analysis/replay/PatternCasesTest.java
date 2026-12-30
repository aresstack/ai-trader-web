package com.aresstack.aitrader.analysis.replay;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.application.replay.InventedCourses;
import com.aresstack.aitrader.application.replay.ReplayLibrary;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternCasesTest {
    private static List<ReplayCase> cases(PatternCases finder) {
        List<InventedCourses.Share> companies = new ArrayList<>();
        for (int i = 1; i <= 30; i++) companies.add(new InventedCourses.Share("DEMO-" + i, "Erfundene Firma " + i, List.of(), List.of()));
        InventedCourses library = new InventedCourses(new InventedCourses.Cast(7, LocalDate.of(2016, 1, 4), 2_000, companies, List.of(), List.of(), List.of()));
        List<ReplayCase> cases = new ArrayList<>();
        for (ReplayLibrary.Entry entry : library.entries()) cases.addAll(finder.find(library.course(entry).orElseThrow(), new Random(entry.id().hashCode())));
        return cases;
    }

    @Test void asksForCleanFormationsOfManyKindsAndNowAndThenForNone() {
        Map<String, Integer> answers = new TreeMap<>();
        List<ReplayCase> cases = cases(new PatternCases());
        for (ReplayCase each : cases) answers.merge(each.answer(), 1, Integer::sum);
        assertTrue(answers.size() >= 8, answers.toString());
        assertTrue(answers.containsKey(PatternCases.NONE), answers.toString());
        assertTrue(answers.get(PatternCases.NONE) < cases.size() / 5, answers.toString());
        for (ReplayCase each : cases) {
            assertEquals(4, each.choices().size());
            assertEquals(4, each.choices().stream().map(ReplayChoice::id).distinct().count());
            assertEquals(PatternCases.NONE, each.choices().get(3).id());
            assertTrue(each.span() >= 14 && each.span() <= 100, "span " + each.span());
            assertTrue(each.hint().endsWith("."), each.hint());
        }
    }

    @Test void theFormationIsFoundAgainFromWhatTheUserSees() {
        PatternCases finder = new PatternCases();
        int looked = 0;
        for (ReplayCase each : cases(finder)) {
            double[][] seen = new double[4][];
            var bars = each.course().bars().subList(each.from(), each.moment() + 1);
            seen[0] = bars.stream().mapToDouble(bar -> bar.open()).toArray();
            seen[1] = bars.stream().mapToDouble(bar -> bar.high()).toArray();
            seen[2] = bars.stream().mapToDouble(bar -> bar.low()).toArray();
            seen[3] = bars.stream().mapToDouble(bar -> bar.close()).toArray();
            Optional<PatternMatch> shown = finder.shown(seen[0], seen[1], seen[2], seen[3], each.answer());
            if (each.answer().equals(PatternCases.NONE)) {
                assertTrue(shown.isEmpty());
                continue;
            }
            PatternMatch match = shown.orElseThrow();
            assertEquals(PatternKind.byId(each.answer()).orElseThrow(), match.kind());
            assertEquals(bars.size() - each.span(), match.startIndex());
            assertTrue(IntStream.of(match.startIndex(), match.endIndex(), match.knownIndex()).allMatch(index -> index < bars.size()));
            looked++;
        }
        assertTrue(looked > 100, "looked at " + looked);
    }
}
