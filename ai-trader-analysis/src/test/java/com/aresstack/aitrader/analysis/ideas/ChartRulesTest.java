package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyModule;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartRulesTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 2);
    private static final LocalDate TODAY = LocalDate.of(2025, 3, 10);

    static List<ChartRule> rules() {
        List<ChartRule> rules = new ArrayList<>(List.of(new PullbackRule(), new BreakoutRule()));
        rules.addAll(PatternRule.all());
        rules.addAll(StrategyRule.all(StrategyModule.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse("2026-01-02T12:00:00Z"), ZoneOffset.UTC)),
                new Ta4jIndicatorEngine())));
        return rules;
    }

    /** What a rule says about a day must not change when later days become known. */
    @Test void noRuleLooksIntoTheFuture() {
        int compared = 0;
        for (long seed = 1; seed <= 3; seed++) {
            List<DailyBar> bars = Prices.random(seed, 700, START);
            Course whole = Course.of(bars);
            for (int cut : new int[] {300, 415, 530, 611}) {
                Course then = Course.of(bars.subList(0, cut));
                for (ChartRule rule : rules()) {
                    List<String> known = rule.signals(then).stream().map(ChartRulesTest::shape).toList();
                    List<String> later = rule.signals(whole).stream().filter(signal -> signal.index() < cut).map(ChartRulesTest::shape).toList();
                    assertEquals(later, known, rule.id() + " am Tag " + cut + ", Reihe " + seed);
                    compared += known.size();
                }
            }
        }
        assertTrue(compared > 1000, "nur " + compared + " Signale verglichen");
    }

    private static String shape(Signal signal) {
        return signal.index() + " " + Math.round(signal.stop() * 1e6) + " " + Math.round(signal.target() * 1e6);
    }

    @Test void everySignalLiesBetweenItsStopAndItsTarget() {
        Course course = Course.of(Prices.random(11, 700, START));
        for (ChartRule rule : rules()) {
            for (Signal signal : rule.signals(course)) {
                double close = course.close[signal.index()];
                assertTrue(signal.stop() < close && close < signal.target(), rule.id() + ": " + signal + " bei " + close);
                assertTrue(signal.from() <= signal.index(), rule.id());
            }
        }
    }

    // ---- setback

    /** An upward trend, a fall of a tenth, and a day that closes above the high of the day before. */
    private static Prices setback() {
        return Prices.from(START).to(50, 1).to(100, 259).to(90, 6).day(90, 92.5, 89.8, 92.2, 180_000);
    }

    @Test void aSetbackThatTurnsUpIsFoundWithItsLowAsStopAndTheOldHighAsTarget() {
        Course course = Course.of(setback().bars());
        List<Signal> signals = new PullbackRule().signals(course);

        assertEquals(1, signals.size(), signals.toString());
        Signal signal = signals.getFirst();
        assertEquals(course.last(), signal.index());
        double low = course.low[course.lowest(course.last() - 8, course.last())], high = course.high[course.highest(200, course.last())];
        assertTrue(signal.stop() < low && signal.stop() > low * 0.98, "Stopp " + signal.stop() + " unter dem Tief " + low);
        assertEquals(high, signal.target(), 1e-9);

        Candidate.Builder idea = Candidate.lead("pullback", Prices.SHARE, IdeaDirection.RISING, Horizon.WEEKS);
        new PullbackRule().explain(course, signal, Prices.SHARE, idea, TODAY);
        Candidate candidate = idea.build();
        String text = candidate.reasons().getFirst().text();
        assertTrue(text.startsWith("Im Aufwärtstrend um 10,9 % vom Hoch bei 100,50 € zurückgefallen und jetzt wieder nach oben gedreht"), text);
        assertTrue(candidate.reasons().getFirst().basis().contains("Tief bei 89,55 €"), candidate.reasons().getFirst().basis());
        assertTrue(candidate.reasons().stream().anyMatch(reason -> reason.text().contains("1,8-mal so viel Umsatz")), candidate.reasons().toString());
        assertTrue(candidate.lapses().startsWith("Schließt die Aktie unter dem Tief von 89,55 €"), candidate.lapses());
    }

    @Test void aSetbackThatStillFallsIsNone() {
        assertEquals(List.of(), new PullbackRule().signals(Course.of(Prices.from(START).to(50, 1).to(100, 259).to(90, 7).bars())));
    }

    @Test void aSmallSetbackIsNone() {
        Course course = Course.of(Prices.from(START).to(50, 1).to(100, 259).to(97.5, 3).day(97.5, 99.5, 97.4, 99.2, 180_000).bars());
        assertEquals(List.of(), new PullbackRule().signals(course));
    }

    @Test void inADownwardTrendThereIsNoSetback() {
        Course course = Course.of(Prices.from(START).to(200, 1).to(100, 259).to(90, 6).day(90, 92.5, 89.8, 92.2, 180_000).bars());
        assertEquals(List.of(), new PullbackRule().signals(course));
    }

    // ---- breakout

    /** Up to 100, then two attempts that fail at that height. */
    private static Prices range() {
        return Prices.from(START).to(60, 1).to(100, 230).to(93, 6).to(99.6, 7).to(94, 5).to(99.4, 6);
    }

    @Test void theFirstCloseAboveAHighThatHeldIsABreakout() {
        Course course = Course.of(range().day(99.5, 102, 99.3, 101.6, 260_000).bars());
        List<Signal> signals = new BreakoutRule().signals(course);

        assertEquals(1, signals.size(), signals.toString());
        Signal signal = signals.getFirst();
        assertEquals(course.last(), signal.index());
        assertTrue(signal.stop() < 100.5 && signal.stop() > 97, "Stopp " + signal.stop());
        assertEquals(100.5 + (100.5 - 93 * 0.995), signal.target(), 0.01);

        Candidate.Builder idea = Candidate.lead("breakout", Prices.SHARE, IdeaDirection.RISING, Horizon.WEEKS);
        new BreakoutRule().explain(course, signal, Prices.SHARE, idea, TODAY);
        Candidate candidate = idea.build();
        assertEquals("Zum ersten Mal seit 5 Wochen über 100,50 € geschlossen, 2 Anläufe waren vorher gescheitert.", candidate.reasons().getFirst().text());
        assertTrue(candidate.reasons().get(1).text().startsWith("Beim Ausbruch wurde 2,6-mal so viel gehandelt"), candidate.reasons().toString());
        assertTrue(new BreakoutRule().waiting(course, Prices.SHARE, TODAY).isEmpty(), "was geschehen ist, wird nicht mehr beobachtet");
    }

    @Test void aBreakoutWithoutBuyersDoesNotCount() {
        assertEquals(List.of(), new BreakoutRule().signals(Course.of(range().day(99.5, 102, 99.3, 101.6, 90_000).bars())));
    }

    @Test void justBelowTheMarkTheShareIsWatched() {
        Candidate watched = new BreakoutRule().waiting(Course.of(range().bars()), Prices.SHARE, TODAY).orElseThrow();

        assertEquals(Candidate.Role.WATCH, watched.role());
        assertTrue(watched.condition().above() && watched.condition().atClose());
        assertEquals("100.50", watched.condition().mark().toPlainString());
        assertTrue(watched.levels().ratio() >= 2);
        assertTrue(watched.reasons().getFirst().text().contains("kommt die Aktie nicht über 100,50 € hinaus, 2 Anläufe sind gescheitert"), watched.reasons().toString());
    }

    @Test void farBelowTheMarkNothingIsWatched() {
        assertTrue(new BreakoutRule().waiting(Course.of(range().to(94, 4).bars()), Prices.SHARE, TODAY).isEmpty());
    }

    // ---- catalogue

    @Test void patternsAndStrategiesHaveToProveThemselves() {
        for (ChartRule rule : rules()) {
            boolean own = rule instanceof PullbackRule || rule instanceof BreakoutRule;
            assertEquals(own, rule.standsAlone(), rule.id());
            assertFalse(rule.name().isBlank());
        }
        assertTrue(rules().stream().anyMatch(rule -> rule.id().startsWith("pattern/")));
        assertTrue(rules().stream().anyMatch(rule -> rule.id().startsWith("strategy/")));
        assertEquals(rules().size(), rules().stream().map(ChartRule::id).distinct().count());
    }
}
