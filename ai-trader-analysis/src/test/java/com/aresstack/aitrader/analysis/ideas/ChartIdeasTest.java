package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sources that hand the rules' findings out, as a run sees them. */
class ChartIdeasTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 2);

    private static IdeaSecurity share(int number, String sector) {
        return new IdeaSecurity("XX00000000" + String.format("%02d", number), "", "D" + number, "Demo " + number + " AG", "EUR", "de", sector);
    }

    private static IdeaStock stock(IdeaSecurity security, List<DailyBar> bars) {
        return IdeaStock.of(security, bars, true, now(bars));
    }

    /** The evening of the last day. */
    private static Instant now(List<DailyBar> bars) {
        return bars.getLast().session().atTime(21, 0).toInstant(ZoneOffset.UTC);
    }

    private static List<Candidate> run(IdeaSource source, IdeaStock... stocks) {
        IdeaSource.Search search = source.begin(new IdeaRun(now(stocks[0].bars()), IdeaPreferences.of(List.of("demo")), note -> {
        }));
        for (IdeaStock stock : stocks) search.look(stock);
        return search.finish();
    }

    /** A rule that fires whenever it is told to. */
    private static final class Told implements ChartRule {
        private final boolean alone;
        private final Function<Course, List<Integer>> days;
        private int asked;

        Told(boolean alone, Function<Course, List<Integer>> days) {
            this.alone = alone;
            this.days = days;
        }

        @Override public String id() {
            return "told";
        }

        @Override public String name() {
            return "Erfundene Regel";
        }

        @Override public List<Signal> signals(Course course) {
            asked++;
            return days.apply(course).stream().map(i -> new Signal(i, course.close[i] * 0.95, course.close[i] * 1.11, Horizon.WEEKS, i, null)).toList();
        }

        @Override public void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
            idea.because(new IdeaReason("told", ReasonOrigin.CHART, "Signal vom " + course.day(signal.index()), "Tageskurse", 20)).lapses("nie");
        }

        @Override public boolean standsAlone() {
            return alone;
        }

        @Override public boolean supportsUnproven() {
            return true;
        }
    }

    private static List<Integer> every(int step, int from, int to) {
        List<Integer> days = new ArrayList<>();
        for (int i = from; i <= to; i += step) days.add(i);
        return days;
    }

    @Test void whatWasComputedForAShareIsKeptUntilItsPricesChange() {
        Told rule = new Told(true, course -> List.of(course.last()));
        RuleSource source = new RuleSource("told", "Erfunden", "", List.of(rule));
        List<DailyBar> bars = Prices.random(5, 300, START);
        IdeaSecurity share = share(1, "");

        assertEquals(1, run(source, stock(share, bars.subList(0, 299))).size());
        run(source, stock(share, bars.subList(0, 299)));
        assertEquals(1, rule.asked);
        run(source, stock(share, bars));
        assertEquals(2, rule.asked, "ein neuer Handelstag");
        List<DailyBar> split = bars.stream().map(bar -> new DailyBar(bar.session(), bar.open().movePointLeft(1), bar.high().movePointLeft(1),
                bar.low().movePointLeft(1), bar.close().movePointLeft(1), bar.volume())).toList();
        run(source, stock(share, split));
        assertEquals(3, rule.asked, "nach einem Split gelten andere Kurse");
    }

    @Test void onlyASignalOfTheLastDaysIsAnIdea() {
        List<DailyBar> bars = Prices.random(5, 300, START);
        assertEquals(1, run(new RuleSource("told", "", "", List.of(new Told(true, course -> List.of(course.last() - 2)))), stock(share(1, ""), bars)).size());
        assertEquals(0, run(new RuleSource("told", "", "", List.of(new Told(true, course -> List.of(course.last() - 3)))), stock(share(1, ""), bars)).size());
    }

    @Test void aSignalWhoseStopWasReachedSinceIsOver() {
        List<DailyBar> bars = Prices.from(START).to(100, 80).to(90, 1).to(94, 1).bars();
        assertEquals(0, run(new RuleSource("told", "", "", List.of(new Told(true, course -> List.of(79)))), stock(share(1, ""), bars)).size());
    }

    /** Prices that rise after every signal and fall before it: the rule is right every time. */
    private static List<DailyBar> waves() {
        Prices prices = Prices.from(LocalDate.of(2019, 1, 2)).to(100, 60);
        for (int i = 0; i < 45; i++) prices.to(114, 8).to(100, 24);
        return prices.bars();
    }

    @Test void aRuleThatHasToProveItselfLeadsOnlyWithAMeasuredAdvantage() {
        List<DailyBar> bars = waves();
        Told clever = new Told(false, course -> every(32, 59, course.last()));
        Candidate proven = run(new RuleSource("told", "", "", List.of(clever)), stock(share(1, ""), bars)).getFirst();
        assertEquals(Candidate.Role.LEAD, proven.role());
        assertTrue(proven.record().proven(3), proven.record().toString());
        assertEquals("Erfundene Regel", proven.record().rule());
        assertEquals(20, proven.points());

        // Fires on the way down, just before the low: nothing gained.
        Told blind = new Told(false, course -> {
            List<Integer> days = every(32, 69, course.last());
            days.add(course.last());
            return days;
        });
        List<Candidate> judged = run(new RuleSource("told", "", "", List.of(blind)), stock(share(1, ""), bars));
        assertEquals(0, judged.size(), "schlechter als üblich, also kein Wort: " + judged);
    }

    @Test void withoutEnoughCasesAFormationOnlySupportsAtHalfWeight() {
        Told rare = new Told(false, course -> List.of(100, course.last()));
        Candidate candidate = run(new RuleSource("told", "", "", List.of(rare)), stock(share(1, ""), waves())).getFirst();
        assertEquals(Candidate.Role.SUPPORT, candidate.role());
        assertEquals(10, candidate.points());
        assertNull(candidate.record());
        assertNull(candidate.levels());
    }

    // ---- branches

    /** So many percent over the last four weeks, after so many in the two months before. */
    private static List<DailyBar> moved(double before, double month) {
        double quarter = 100 * (1 + before / 100);
        return Prices.from(START).to(100, 30).to(quarter, 42).to(quarter * (1 + month / 100), 21).bars();
    }

    @Test void aBranchIsComparedWithItsMarket() {
        List<IdeaStock> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) all.add(stock(share(i, "Chemie"), moved(-6, 7 + i * 0.1)));
        for (int i = 10; i < 15; i++) all.add(stock(share(i, "Banken"), moved(0, -4)));
        for (int i = 20; i < 35; i++) all.add(stock(share(i, "Handel"), moved(0, 1)));
        for (int i = 40; i < 43; i++) all.add(stock(share(i, "Software"), moved(0, 20)));

        List<Candidate> found = run(new SectorSource(), all.toArray(IdeaStock[]::new));

        Candidate chemicals = found.stream().filter(one -> one.security().sector().equals("Chemie")).findFirst().orElseThrow();
        assertEquals(Candidate.Role.SUPPORT, chemicals.role());
        assertEquals("Die Branche Chemie dreht nach einer schwachen Phase nach oben: +7,2 % in vier Wochen, der Markt +1,0 %.",
                chemicals.reasons().getFirst().text());
        assertEquals(ReasonOrigin.SECTOR, chemicals.reasons().getFirst().origin());
        assertTrue(chemicals.points() >= 14, "Punkte " + chemicals.points());

        Candidate banks = found.stream().filter(one -> one.security().sector().equals("Banken")).findFirst().orElseThrow();
        assertEquals(List.of(), banks.reasons());
        assertEquals("Die Branche Banken läuft schlechter als der Markt: −4,0 % in vier Wochen, der Markt +1,0 %.", banks.objections().getFirst().text());

        assertEquals(10, found.size(), "der Handel läuft wie der Markt, drei Softwarewerte sind keine Branche");
    }

    // ---- the wider picture

    private static final class Index implements IdeaMarkets {
        private final List<DailyBar> bars;

        Index(List<DailyBar> bars) {
            this.bars = bars;
        }

        @Override public List<Market> choices() {
            return List.of();
        }

        @Override public List<IdeaSecurity> securities(IdeaPreferences preferences) {
            return List.of();
        }

        @Override public Optional<Bars> bars(IdeaSecurity security) {
            return Optional.empty();
        }

        @Override public List<DailyBar> index(String homeMarket) {
            return bars;
        }

        @Override public String indexName(String homeMarket) {
            return "Demo-Index";
        }
    }

    @Test void theWiderPictureNamesWhatSpeaksAgainst() {
        List<DailyBar> hot = Prices.from(START).to(50, 1).to(80, 240).to(110, 15).bars();
        List<DailyBar> falling = Prices.from(START).to(200, 1).to(120, 255).bars();
        ChartPicture picture = new ChartPicture(new Index(falling));
        assertEquals(IdeaSource.Stage.NARROW, picture.stage());

        Candidate candidate = run(picture, stock(share(1, ""), hot)).getFirst();
        assertEquals(Candidate.Role.SUPPORT, candidate.role());
        assertTrue(candidate.reasons().getFirst().text().startsWith("Langfristig geht es aufwärts"), candidate.reasons().toString());
        List<String> objections = candidate.objections().stream().map(IdeaReason::text).toList();
        assertTrue(objections.stream().anyMatch(text -> text.startsWith("Die Aktie ist schon heiß gelaufen")), objections.toString());
        assertTrue(objections.stream().anyMatch(text -> text.startsWith("Der Kurs ist weit über seinem Schnitt der letzten 50 Tage")), objections.toString());
        assertTrue(objections.stream().anyMatch(text -> text.equals("Der ganze Markt fällt: Der Demo-Index steht unter seinem fallenden 200-Tage-Schnitt.")), objections.toString());
    }

    @Test void aShareInAFreeFallIsNamed() {
        List<DailyBar> crash = Prices.from(START).to(100, 260).to(55, 21).bars();
        List<String> objections = run(new ChartPicture(new Index(List.of())), stock(share(1, ""), crash)).getFirst().objections().stream().map(IdeaReason::text).toList();
        assertTrue(objections.stream().anyMatch(text -> text.startsWith("Die Aktie hat in vier Wochen 45,0 % verloren")), objections.toString());
        assertTrue(objections.stream().anyMatch(text -> text.startsWith("Vom Jahreshoch bei 100,50 € fehlen 45,3 %")), objections.toString());
    }

    // ---- stop and target

    @Test void thePlanTakesTheLastLowAndAnOldHigh() {
        List<DailyBar> bars = Prices.from(START).to(100, 40).to(112, 10).to(97, 20).to(101, 6).bars();
        IdeaStock stock = stock(share(1, ""), bars);
        var plan = new ChartPlanner().plan(stock, IdeaDirection.RISING, Horizon.WEEKS).orElseThrow();

        assertEquals("101.00", plan.levels().entry().toPlainString());
        assertTrue(plan.levels().stop().doubleValue() < 97 * 0.995 && plan.levels().stop().doubleValue() > 95, plan.levels().toString());
        assertEquals(112.56, plan.levels().target().doubleValue(), 0.01);
        assertTrue(plan.lapses().contains("ist das Tief vom"), plan.lapses());

        var falling = new ChartPlanner().plan(stock, IdeaDirection.FALLING, Horizon.WEEKS).orElseThrow();
        assertEquals(IdeaDirection.FALLING, falling.levels().direction());
        assertTrue(new ChartPlanner().plan(stock(share(1, ""), bars.subList(0, 10)), IdeaDirection.RISING, Horizon.WEEKS).isEmpty());
    }

    @Test void aLongerHoldingTimeLeavesMoreRoom() {
        IdeaStock stock = stock(share(1, ""), Prices.random(9, 400, START));
        double days = new ChartPlanner().plan(stock, IdeaDirection.RISING, Horizon.DAYS).orElseThrow().levels().riskPercent();
        double months = new ChartPlanner().plan(stock, IdeaDirection.RISING, Horizon.MONTHS).orElseThrow().levels().riskPercent();
        assertTrue(days < months, days + " gegen " + months);
    }
}
