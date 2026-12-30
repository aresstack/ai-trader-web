package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeasurementTest {
    private static final String LOSS = EvidenceIds.pullback("day-loss-5");

    private static EvidenceSubject subject(String id) {
        return new EvidenceSubject(id, EvidenceFamily.INDICATOR, id, Expectation.HIGHER, "");
    }

    /** Shares of an invented market with only the signals of {@link PriceSubjects}, which are quick to find. */
    private static List<ShareSignals> examine(InventedMarket market, int shares) {
        SignalCatalog catalog = new SignalCatalog(List.of(new PriceSubjects(new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine())));
        return IntStream.range(0, shares).parallel().mapToObj(share -> catalog.examine(market.share(share))).toList();
    }

    private static EvidenceReport overall(Measurement measurement, String subject) {
        return measurement.measure(subject(subject), measurement.workspace()).stream()
                .filter(report -> report.situation().equals(Situation.ANY)).findFirst().orElseThrow();
    }

    // ── A handful of shares, calculated by hand ─────────────────

    /** A share whose price rises by the same amount in percent every day, bought and sold without a gap. */
    private static ShareSignals steady(int number, int days, double percent, Map<String, int[]> signals) {
        float[] open = new float[days];
        float[] close = new float[days];
        double price = 100;
        for (int i = 0; i < days; i++) {
            open[i] = (float) price;
            price *= 1 + percent / 100;
            close[i] = (float) price;
        }
        return new ShareSignals("DEMO" + number, "", "us", number, IntStream.range(20_000, 20_000 + days).toArray(), open, close,
                new byte[days], signals);
    }

    @Test void theMoveBeginsWithTheOpenAfterTheSignalAndEndsWithTheCloseOfTheDayAskedFor() {
        List<ShareSignals> shares = new ArrayList<>();
        for (int i = 0; i < 6; i++) shares.add(steady(i, 100, 1, Map.of()));
        shares.add(steady(6, 100, 2, Map.of("a", new int[] {10})));
        EvidenceReport report = overall(new Measurement(shares, 0.7), "a");
        Outcome day = report.after(1).orElseThrow();
        assertEquals(1, day.cases());
        assertEquals(2, day.mean(), 0.001);
        assertEquals(1, day.usualMean(), 0.001);
        Outcome week = report.after(5).orElseThrow();
        assertEquals((Math.pow(1.02, 5) - 1) * 100, week.mean(), 0.001);
        assertEquals((Math.pow(1.01, 5) - 1) * 100, week.usualMean(), 0.001);
        assertEquals(100, week.higher(), 0.001);
        assertEquals(Verdict.TOO_FEW, week.verdict());
        assertEquals(7, report.securities());
    }

    @Test void aSignalTooCloseToTheEndIsNoCaseYet() {
        List<ShareSignals> shares = new ArrayList<>();
        for (int i = 0; i < 6; i++) shares.add(steady(i, 100, 1, Map.of()));
        shares.add(steady(6, 100, 2, Map.of("a", new int[] {10, 90, 99})));
        EvidenceReport report = overall(new Measurement(shares, 0.7), "a");
        assertEquals(2, report.after(1).orElseThrow().cases());
        assertEquals(2, report.after(5).orElseThrow().cases());
        assertEquals(1, report.after(10).orElseThrow().cases());
        assertEquals(1, report.after(60).orElseThrow().cases());
    }

    @Test void aDayWithoutEnoughOtherSharesSaysNothing() {
        List<ShareSignals> shares = new ArrayList<>();
        for (int i = 0; i < 7; i++) shares.add(steady(i, 100, 1, i < 4 ? Map.of("a", new int[] {10, 20}) : Map.of("a", new int[] {20})));
        // On day 20 everyone gives the signal, on day 10 three do not.
        Outcome day = overall(new Measurement(shares, 0.7), "a").after(1).orElseThrow();
        assertEquals(0, day.cases());
        assertEquals(Verdict.TOO_FEW, day.verdict());
    }

    @Test void aSignalNobodyGaveIsReportedWithoutCases() {
        List<ShareSignals> shares = List.of(steady(0, 100, 1, Map.of()), steady(1, 100, 1, Map.of()));
        List<EvidenceReport> reports = new Measurement(shares, 0.7).measure(subject("a"), new Measurement(shares, 0.7).workspace());
        assertEquals(1, reports.size());
        assertEquals(Situation.ANY, reports.get(0).situation());
        assertTrue(reports.get(0).outcomes().stream().allMatch(outcome -> outcome.cases() == 0));
        assertEquals(LocalDate.ofEpochDay(20_000), reports.get(0).from());
        assertEquals(LocalDate.ofEpochDay(20_099), reports.get(0).to());
    }

    /** The same purchases with a warrant: bought and sold on the same days, priced by what was known when it was bought. */
    @Test void aWarrantIsReckonedForThePurchasesWithEnoughPricesBeforeThem() {
        List<ShareSignals> shares = new ArrayList<>();
        for (int i = 0; i < 6; i++) shares.add(steady(i, 100, 1, Map.of()));
        shares.add(steady(6, 100, 2, Map.of("a", new int[] {59, 60, 70})));
        Outcome outcome = overall(new Measurement(shares, 0.7), "a").after(10).orElseThrow();
        assertEquals(3, outcome.cases());
        WarrantOutcome warrant = outcome.warrant().orElseThrow();
        assertEquals(2, warrant.cases(), "the first one has too few prices before it");
        TypicalWarrant typical = new TypicalWarrant(10);
        double fluctuation = Math.log(1.02) * Math.sqrt(252), usual = Math.log(1.01) * Math.sqrt(252);
        assertEquals(typical.result(outcome.mean(), fluctuation, fluctuation), warrant.mean(), 0.05);
        assertEquals(typical.result(outcome.usualMean(), usual, usual), warrant.usualMean(), 0.05);
        assertEquals(100, warrant.gains());
        assertEquals(100, warrant.usualGains());
    }

    /** A warrant is dear on the day of a crash and cheaper once the share has calmed down. */
    @Test void afterACrashTheWarrantIsPricedByWhatWasExpectedOnEitherDay() {
        List<ShareSignals> shares = new ArrayList<>();
        for (int i = 0; i < 6; i++) shares.add(steady(i, 140, 0.8, Map.of()));
        ShareSignals fallen = steady(6, 140, 0.8, Map.of("a", new int[] {100}));
        for (int i = 100; i < fallen.size(); i++) {
            fallen.close()[i] *= 0.9f;
            if (i > 100) fallen.open()[i] *= 0.9f;
        }
        shares.add(fallen);
        Outcome outcome = overall(new Measurement(shares, 0.7), "a").after(10).orElseThrow();
        WarrantOutcome warrant = outcome.warrant().orElseThrow();
        assertEquals(outcome.usualMean(), outcome.mean(), 0.01, "the share itself does as well as the others");
        float[] expected = ExpectedFluctuation.of(fallen.close());
        assertTrue(expected[110] < expected[100]);
        assertEquals(new TypicalWarrant(10).result(outcome.mean(), expected[100], expected[110]), warrant.mean(), 0.01);
        assertTrue(warrant.mean() < 0.8 * warrant.usualMean(), warrant.toString());
    }

    // ── Whole markets ───────────────────────────────────────────

    /** Prices without memory: nothing may be found, and the stated range must hold what it promises. */
    @Test void inPricesWithoutMemoryNoSignalHasAnAdvantage() {
        int statements = 0;
        int found = 0;
        int inside = 0;
        for (int seed = 1; seed <= 4; seed++) {
            InventedMarket market = new InventedMarket(seed, Situation.Market.US, 1800, 0);
            List<ShareSignals> shares = examine(market, 60);
            Measurement measurement = new Measurement(shares, 0.7);
            Measurement.Workspace workspace = measurement.workspace();
            for (String id : shares.stream().flatMap(share -> share.signals().keySet().stream()).distinct().sorted().toList()) {
                for (EvidenceReport report : measurement.measure(subject(id), workspace)) {
                    for (Outcome outcome : report.outcomes()) {
                        if (!outcome.enough()) continue;
                        statements++;
                        if (outcome.verdict() != Verdict.NO_DIFFERENCE) found++;
                        if (outcome.low() <= 0 && outcome.high() >= 0) inside++;
                    }
                }
            }
        }
        assertTrue(statements > 2000, "statements: " + statements);
        assertTrue(found <= 3, found + " advantages found by chance in " + statements);
        double share = 100.0 * inside / statements;
        assertTrue(share > 91, "only " + share + " % of the ranges hold the truth");
    }

    /** 0.2 % more on each of the ten days after a loss: that has to come out, in both parts of the time. */
    @Test void aPlantedEffectIsFoundWithItsSize() {
        InventedMarket market = new InventedMarket(3, Situation.Market.US, 1800, 0.002);
        List<ShareSignals> shares = examine(market, 80);
        EvidenceReport report = overall(new Measurement(shares, 0.7), LOSS);
        Outcome ten = report.after(10).orElseThrow();
        assertEquals(Verdict.BETTER, ten.verdict());
        assertTrue(ten.low() < 2 && ten.high() > 2, ten.toString());
        assertTrue(ten.checkAdvantage() > 0.8, ten.toString());
        assertTrue(ten.higher() > ten.usualHigher());
        WarrantOutcome warrant = ten.warrantIfEnough().orElseThrow();
        // A warrant multiplies it, but not as often as usual: after a loss it is dear and gets cheaper from then on.
        assertTrue(warrant.advantage() > 2 * ten.advantage() && warrant.gains() > warrant.usualGains() + 3, ten.advantage() + ", " + warrant);
        assertTrue(report.after(1).orElseThrow().advantage() < 1);
        // Nothing more comes on top after the ten days.
        assertTrue(report.after(20).orElseThrow().low() < 2.1);
    }

    /** The older years arrive share by share. While only a few have theirs, the others must be enough for a statement as before. */
    @Test void aFewSharesWithOlderYearsDoNotTakeTheStatementAway() {
        List<ShareSignals> whole = examine(new InventedMarket(3, Situation.Market.US, 1800, 0.002), 80);
        List<ShareSignals> shares = new ArrayList<>(whole);
        shares.replaceAll(share -> newest(share, 500));
        assertTrue(overall(new Measurement(shares, 0.7), LOSS).headline().enough());
        for (int i = 0; i < 4; i++) shares.set(i, whole.get(i));
        EvidenceReport report = overall(new Measurement(shares, 0.7), LOSS);
        assertTrue(report.headline().enough(), report.toString());
        assertEquals(LocalDate.of(2016, 1, 4), report.from());
        long before = prices(shares, 0, (int) report.checkFrom().toEpochDay()), all = prices(shares, 0, Integer.MAX_VALUE);
        assertEquals(2.0 / 3, before / (double) all, 0.01);
    }

    @Test void everyMarketIsDividedByItsOwnPrices() {
        List<ShareSignals> shares = new ArrayList<>(examine(new InventedMarket(4, Situation.Market.US, 900, 0), 25));
        for (ShareSignals share : examine(new InventedMarket(4, Situation.Market.GERMANY, 900, 0), 15)) shares.add(newest(share, 300));
        Measurement measurement = new Measurement(shares, 0.7);
        List<EvidenceReport> reports = measurement.measure(subject(EvidenceIds.pullback("day-loss-3")), measurement.workspace());
        int[] days = shares.get(0).days();
        assertEquals(LocalDate.ofEpochDay(days[600]), report(reports, new Situation(Situation.Market.US, null, null)).checkFrom());
        assertEquals(LocalDate.ofEpochDay(days[800]), report(reports, new Situation(Situation.Market.GERMANY, null, null)).checkFrom());
    }

    private static long prices(List<ShareSignals> shares, int from, int before) {
        return shares.stream().flatMapToInt(share -> Arrays.stream(share.days())).filter(day -> day >= from && day < before).count();
    }

    /** The same share with only its last trading days. */
    private static ShareSignals newest(ShareSignals share, int days) {
        int gone = share.size() - days;
        Map<String, int[]> signals = new java.util.HashMap<>();
        share.signals().forEach((id, at) -> signals.put(id, Arrays.stream(at).filter(i -> i >= gone).map(i -> i - gone).toArray()));
        return new ShareSignals(share.isin(), share.name(), share.market(), share.stamp(), Arrays.copyOfRange(share.days(), gone, share.size()),
                Arrays.copyOfRange(share.open(), gone, share.size()), Arrays.copyOfRange(share.close(), gone, share.size()),
                Arrays.copyOfRange(share.trend(), gone, share.size()), signals);
    }

    /** Signals on the eve of days on which the whole market rises look brilliant and are worth nothing. */
    @Test void theMoveOfTheWholeMarketIsNotCreditedToTheSignal() {
        int days = 1500;
        InventedMarket market = new InventedMarket(8, Situation.Market.US, days, 0);
        List<ShareSignals> plain = examine(market, 60);
        double[] ahead = new double[days];
        for (ShareSignals share : plain) for (int i = 0; i + 10 < days; i++) ahead[i] += share.close()[i + 10] / share.open()[i + 1] - 1;
        double[] best = Arrays.stream(ahead).sorted().toArray();
        double border = best[days * 9 / 10];
        Random random = new Random(1);
        List<ShareSignals> marked = plain.stream().map(share -> new ShareSignals(share.isin(), "", "us", 0, share.days(), share.open(),
                share.close(), share.trend(), Map.of("eve", IntStream.range(0, days).filter(i -> ahead[i] > border && random.nextInt(4) == 0).toArray())))
                .toList();
        Outcome ten = overall(new Measurement(marked, 0.7), "eve").after(10).orElseThrow();
        assertTrue(ten.mean() > 3, "the signal alone looks good: " + ten.mean());
        assertEquals(0, ten.advantage(), 0.5);
        assertEquals(Verdict.NO_DIFFERENCE, ten.verdict());
        assertTrue(ten.anyDay() < 2, "usual on any day: " + ten.anyDay());
    }

    @Test void situationsAddUpToTheWhole() {
        List<ShareSignals> shares = new ArrayList<>(examine(new InventedMarket(4, Situation.Market.US, 900, 0), 25));
        shares.addAll(examine(new InventedMarket(4, Situation.Market.GERMANY, 900, 0), 15));
        Measurement measurement = new Measurement(shares, 0.7);
        List<EvidenceReport> reports = measurement.measure(subject(EvidenceIds.pullback("day-loss-3")), measurement.workspace());
        int all = cases(reports, Situation.ANY);
        int us = cases(reports, new Situation(Situation.Market.US, null, null));
        int germany = cases(reports, new Situation(Situation.Market.GERMANY, null, null));
        assertTrue(us > 0 && germany > 0);
        assertEquals(all, us + germany);
        int trends = 0;
        for (Situation.Trend trend : Situation.Trend.values()) {
            if (trend != Situation.Trend.ANY) trends += cases(reports, new Situation(null, trend, null));
        }
        assertTrue(trends > 0 && trends < all, "the first year has no known trend");
        assertEquals(40, report(reports, Situation.ANY).securities());
        assertEquals(15, report(reports, new Situation(Situation.Market.GERMANY, null, null)).securities());
    }

    private static EvidenceReport report(List<EvidenceReport> reports, Situation situation) {
        return reports.stream().filter(report -> report.situation().equals(situation)).findFirst().orElseThrow();
    }

    private static int cases(List<EvidenceReport> reports, Situation situation) {
        return reports.stream().filter(report -> report.situation().equals(situation)).mapToInt(report -> report.headline().cases()).sum();
    }
}
