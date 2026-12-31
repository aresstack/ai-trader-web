package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.EvidenceResults;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.InMemoryEvidenceStore;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceLabTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T04:00:00Z"), ZoneOffset.UTC);
    private static final Duration LONG = Duration.ofSeconds(60);
    private static final String LOSS = EvidenceIds.pullback("day-loss-3");
    private static final int DAYS = 500;

    /** Invented shares whose newest days can be held back and handed out later. */
    private static final class Archive implements PriceArchive {
        private final InventedMarket market = new InventedMarket(21, Situation.Market.US, DAYS, 0);
        private final Map<String, Situation.Market> homes = new ConcurrentHashMap<>();
        private final Map<String, Integer> days = new ConcurrentHashMap<>();
        private final AtomicInteger reads = new AtomicInteger();
        private volatile CountDownLatch gate = new CountDownLatch(0);

        Archive(int shares, int known) {
            for (int i = 0; i < shares; i++) add(i, known);
        }

        void add(int share, int known) {
            homes.put("DEMO" + share, Situation.Market.US);
            days.put("DEMO" + share, known);
        }

        @Override public List<Listed> shares() {
            return homes.entrySet().stream().map(entry -> new Listed(entry.getKey(), "Beispiel " + entry.getKey(), entry.getValue()))
                    .sorted(java.util.Comparator.comparing(Listed::isin)).toList();
        }

        @Override public Optional<PriceHistory> prices(Listed share) {
            try {
                gate.await();
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
            reads.incrementAndGet();
            int number = Integer.parseInt(share.isin().substring(4));
            return Optional.of(PriceHistory.of(share.isin(), share.name(), share.market(), market.bars(number).subList(0, days.get(share.isin())),
                    LocalDate.MAX, List.of()));
        }
    }

    /** Counts what is worked through anew. */
    private static final class Store extends Delegate {
        final List<String> saved = java.util.Collections.synchronizedList(new ArrayList<>());
        /** So many times the stored signals cannot be read. */
        final AtomicInteger damaged = new AtomicInteger();
        /** Milliseconds it takes to write one share. */
        volatile java.util.function.LongSupplier slowness = () -> 0;
        /** Writers that were interrupted in the middle of it: many a database closes its file then. */
        final AtomicInteger disturbed = new AtomicInteger();
        /** So often somebody has asked for the stored signals; he gets them when the gate is open. */
        final AtomicInteger readers = new AtomicInteger();
        volatile CountDownLatch gate = new CountDownLatch(0);

        @Override public void read(String rules, java.util.function.Consumer<ShareSignals> reader) {
            CountDownLatch closed = gate;
            readers.incrementAndGet();
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
            if (damaged.getAndUpdate(left -> Math.max(0, left - 1)) > 0) throw new IllegalStateException("damaged");
            super.read(rules, reader);
        }

        @Override public void save(String rules, ShareSignals share) {
            saved.add(share.key());
            try {
                Thread.sleep(slowness.getAsLong());
            } catch (InterruptedException interrupted) {
                disturbed.incrementAndGet();
            }
            super.save(rules, share);
        }
    }

    private static class Delegate implements com.aresstack.aitrader.application.evidence.EvidenceStore {
        private final InMemoryEvidenceStore store = new InMemoryEvidenceStore();

        @Override public Map<String, Long> stamps(String rules) {
            return store.stamps(rules);
        }

        @Override public void save(String rules, ShareSignals share) {
            store.save(rules, share);
        }

        @Override public void read(String rules, java.util.function.Consumer<ShareSignals> reader) {
            store.read(rules, reader);
        }

        @Override public Optional<ShareSignals> share(String rules, String key) {
            return store.share(rules, key);
        }

        @Override public void forget(String rules, Set<String> keys) {
            store.forget(rules, keys);
        }

        @Override public void publish(com.aresstack.aitrader.application.evidence.EvidenceResults results) {
            store.publish(results);
        }

        @Override public Optional<com.aresstack.aitrader.application.evidence.EvidenceResults> results() {
            return store.results();
        }

        @Override public void close() {
        }
    }

    private final Store store = new Store();
    private final List<EvidenceLab> open = new ArrayList<>();

    private EvidenceLab lab(PriceArchive archive) {
        return lab(archive, new SignalCatalog(List.of(new PriceSubjects(new Ta4jIndicatorEngine()))));
    }

    private static SignalCatalog patterns(PatternStrictness strictness) {
        return new SignalCatalog(List.of(new PatternSubjects(PatternSettings.of(strictness))));
    }

    private EvidenceLab lab(PriceArchive archive, SignalCatalog catalog) {
        EvidenceLab lab = new EvidenceLab(catalog, archive, store, CLOCK, EvidenceLab.COSTS, EvidenceLab.Pace.immediate());
        open.add(lab);
        lab.start();
        return lab;
    }

    @AfterEach void close() {
        open.forEach(EvidenceLab::close);
    }

    @Test void measuresWhatIsStoredAndAnswers() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(12, DAYS));
        assertTrue(lab.settled(LONG));
        EvidenceReport report = lab.report(LOSS, Situation.ANY).orElseThrow();
        assertEquals(12, report.securities());
        assertTrue(report.headline().cases() > 30);
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
        assertEquals(12, lab.status().securities());
        assertEquals(CLOCK.instant(), lab.status().measuredAt());
        assertEquals("Tagesverlust von mindestens 3 %", lab.subject(LOSS).map(EvidenceSubject::label).orElseThrow());
        assertTrue(lab.report("pattern/unknown", Situation.ANY).isEmpty());
    }

    @Test void afterARestartTheResultsAreThereAtOnceAndNothingIsWorkedThroughAgain() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab first = lab(archive);
        assertTrue(first.settled(LONG));
        assertEquals(8, store.saved.size());
        EvidenceReport before = first.report(LOSS, Situation.ANY).orElseThrow();
        first.close();

        // Nothing can be read before the gate opens, so the answers come from the store.
        archive.gate = new CountDownLatch(1);
        EvidenceLab second = lab(archive);
        for (int i = 0; i < 500 && !second.status().hasResults(); i++) Thread.sleep(10);
        assertEquals(before, second.report(LOSS, Situation.ANY).orElseThrow());
        archive.gate.countDown();
        assertTrue(second.settled(LONG));
        assertEquals(8, store.saved.size());
        assertFalse(second.signals("DEMO1", 60).isEmpty());
        assertEquals(Situation.Market.US, second.situation("DEMO1").market());
    }

    /** Stored by a program that knew nothing of warrants: the old results are shown at once, the new ones follow from the stored signals. */
    @Test void resultsFromBeforeTheWarrantsAreCompletedWithoutLookingAtTheSharesAgain() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab first = lab(archive);
        assertTrue(first.settled(LONG));
        first.close();
        EvidenceResults results = store.results().orElseThrow();
        store.publish(new EvidenceResults(results.rules(), results.measuredAt(), results.securities(), results.newestDay(), results.phases(),
                results.reports().stream().map(EvidenceLabTest::withoutWarrants).toList()));

        archive.gate = new CountDownLatch(1);
        EvidenceLab second = lab(archive);
        for (int i = 0; i < 500 && !second.status().hasResults(); i++) Thread.sleep(10);
        assertTrue(second.report(LOSS, Situation.ANY).orElseThrow().headline().warrant().isEmpty());
        assertTrue(second.current(), "they were found by the rules that hold now");
        archive.gate.countDown();
        assertTrue(second.settled(LONG));
        assertTrue(second.report(LOSS, Situation.ANY).orElseThrow().headline().warrantIfEnough().isPresent());
        assertEquals(8, store.saved.size());
    }

    private static EvidenceReport withoutWarrants(EvidenceReport report) {
        return new EvidenceReport(report.subject(), report.situation(), report.securities(), report.from(), report.checkFrom(), report.to(), report.costs(),
                report.outcomes().stream().map(one -> new Outcome(one.days(), one.cases(), one.dates(), one.mean(), one.median(), one.higher(), one.usualMean(),
                        one.usualHigher(), one.low(), one.high(), one.anyDay(), one.checkCases(), one.checkAdvantage(), one.verdict())).toList());
    }

    @Test void onlySharesWithNewPricesAreWorkedThroughAgain() throws InterruptedException {
        Archive archive = new Archive(8, DAYS - 30);
        EvidenceLab lab = lab(archive);
        assertTrue(lab.settled(LONG));
        int cases = lab.report(LOSS, Situation.ANY).orElseThrow().after(1).orElseThrow().cases();
        store.saved.clear();
        archive.days.put("DEMO3", DAYS);
        archive.days.put("DEMO5", DAYS);
        // One of the shares named has no new prices after all.
        lab.changed(List.of("DEMO3", "DEMO5", "DEMO6"));
        assertTrue(lab.settled(LONG));
        assertEquals(Set.of("us/DEMO3", "us/DEMO5"), Set.copyOf(store.saved));
        assertTrue(lab.status().newestDay().isAfter(LocalDate.ofEpochDay(0)));
        assertTrue(lab.report(LOSS, Situation.ANY).orElseThrow().after(1).orElseThrow().cases() >= cases);
    }

    @Test void theNewestSignalsCanBeAskedForByShareAndByMarket() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(12, DAYS));
        assertTrue(lab.settled(LONG));
        List<SignalDay> market = lab.signals(Situation.Market.US, 20);
        assertFalse(market.isEmpty());
        assertEquals(market, lab.signals(Situation.Market.ANY, 20));
        assertTrue(lab.signals(Situation.Market.GERMANY, 20).isEmpty());
        for (int i = 1; i < market.size(); i++) assertFalse(market.get(i).day().isAfter(market.get(i - 1).day()));
        LocalDate oldest = market.get(market.size() - 1).day();
        List<LocalDate> sessions = new InventedMarket(21, Situation.Market.US, DAYS, 0).bars(0).stream().map(bar -> bar.session()).toList();
        assertFalse(oldest.isBefore(sessions.get(DAYS - 20)));
        int single = 0;
        for (int i = 0; i < 12; i++) single += lab.signals("DEMO" + i, 20).size();
        assertEquals(market.size(), single);
        assertTrue(lab.signals("UNKNOWN", 20).isEmpty());
        assertEquals(Situation.ANY, lab.situation("UNKNOWN"));
        Situation now = lab.situation("DEMO2");
        assertTrue(now.trend() != Situation.Trend.ANY && now.phase() != Situation.Phase.ANY, now.text());
    }

    @Test void theSharesThatShowASignalNowAreFoundInEverySituation() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(12, DAYS));
        assertTrue(lab.settled(LONG));
        Situation now = lab.situation("DEMO2");
        assertEquals(now.phase(), lab.phase(Situation.Market.US));
        assertEquals(now.phase(), lab.phase(Situation.Market.ANY), "there is only one market to agree");
        assertEquals(Situation.Phase.ANY, lab.phase(Situation.Market.GERMANY));
        // The quick way has to find the same as asking for everything and sorting it out.
        Evidence plain = new Evidence() {
            @Override public List<EvidenceSubject> subjects() { return lab.subjects(); }
            @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) { return lab.report(subjectId, situation); }
            @Override public Situation situation(String isin) { return lab.situation(isin); }
            @Override public List<SignalDay> signals(String isin, int tradingDays) { return lab.signals(isin, tradingDays); }
            @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) { return lab.signals(market, tradingDays); }
            @Override public EvidenceStatus status() { return lab.status(); }
            @Override public Subscription observe(Runnable changed) { return () -> { }; }
        };
        int found = 0;
        for (Situation situation : List.of(Situation.ANY, now, new Situation(Situation.Market.US, now.trend(), null), new Situation(Situation.Market.GERMANY, null, null))) {
            for (int days : new int[] {0, 1, 3, 60}) {
                Map<String, List<SignalDay>> showing = lab.showing(situation, days);
                assertEquals(plain.showing(situation, days), showing);
                for (EvidenceSubject subject : lab.subjects()) assertEquals(showing.getOrDefault(subject.id(), List.of()), lab.showing(subject.id(), situation, days));
                found += showing.size();
            }
        }
        assertTrue(found > 0, "something was compared");
    }

    /** Others wait for the end of the measurement before they say that there is nothing to tell. */
    /** What came of a purchase at the open after a day, straight from the prices the shares are made of. */
    private static double move(List<DailyBar> bars, int day, int held) {
        return (bars.get(day + held).close().doubleValue() / bars.get(day + 1).open().doubleValue() - 1) * 100;
    }

    @Test void everyCaseCanBeLookedUp() throws InterruptedException {
        Archive archive = new Archive(12, DAYS);
        EvidenceLab lab = lab(archive);
        assertTrue(lab.settled(LONG));
        PastCases all = lab.past(LOSS, Situation.ANY, "", 10);
        assertTrue(all.finished() >= lab.report(LOSS, Situation.ANY).orElseThrow().after(10).orElseThrow().cases(), "some could not be compared with others and are not in the record");
        assertEquals(Math.min(CaseBook.MOST, all.finished()), all.newest().size());
        assertTrue(all.higher() + all.lower() <= all.finished() && all.higher() > 0 && all.lower() > 0);
        assertTrue(Double.isNaN(all.usualHits(Expectation.HIGHER)));
        for (int i = 1; i < all.newest().size(); i++) assertFalse(all.newest().get(i).day().isAfter(all.newest().get(i - 1).day()));

        int finished = 0;
        for (int number = 0; number < 12; number++) {
            String isin = "DEMO" + number;
            List<DailyBar> bars = archive.market.bars(number);
            List<LocalDate> days = bars.stream().map(bar -> bar.session()).toList();
            PastCases one = lab.past(LOSS, new Situation(Situation.Market.GERMANY, null, null), isin, 10);
            finished += one.finished();
            assertEquals(one.finished(), one.newest().stream().filter(found -> !one.running(found)).count());
            for (PastCase found : one.newest()) {
                int day = days.indexOf(found.day());
                assertEquals(isin, found.isin());
                assertTrue(bars.get(day).close().doubleValue() / bars.get(day - 1).close().doubleValue() <= 0.97 + 1e-6, "the signal is a loss of three percent");
                assertEquals(Math.min(10, DAYS - 1 - day), found.passed());
                if (found.passed() == 0) assertNull(found.move());
                else assertEquals(move(bars, day, found.passed()), found.move(), 0.01);
                assertEquals(bars.get(day).close().doubleValue(), found.closes().get(found.signal()), 0.01);
                assertEquals(bars.get(day + found.passed()).close().doubleValue(), found.closes().getLast(), 0.01);
                assertEquals(found.passed() == 10 && day >= ExpectedFluctuation.LEAST, found.warrant() != null, "a warrant can be reckoned at the end, once there are enough prices");
            }
            int higher = 0;
            for (int day = 0; day + 10 < DAYS; day++) if (move(bars, day, 10) > 0) higher++;
            assertEquals(100.0 * higher / (DAYS - 10), one.usualHigher(), 0.3);
            assertEquals(one.finished() * one.usualHigher() / 100, one.usualHits(Expectation.OPEN), 1e-9);
            // The same prices from a share nobody measures.
            assertEquals(one, lab.past(archive.prices(new PriceArchive.Listed(isin, "Beispiel " + isin, Situation.Market.US)).orElseThrow(), LOSS, Situation.ANY, 10));
        }
        assertEquals(all.finished(), finished);
        assertEquals(PastCases.none(10), lab.past(LOSS, Situation.ANY, "UNKNOWN", 10));
        assertEquals(0, lab.past("pattern/unknown", Situation.ANY, "DEMO1", 10).finished());
        assertEquals(0, lab.past(LOSS, new Situation(Situation.Market.GERMANY, null, null), "", 10).finished());
    }

    @Test void theCasesOfASituationAreThoseOfItsDays() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(12, DAYS));
        assertTrue(lab.settled(LONG));
        for (String isin : List.of("", "DEMO4")) {
            int days = 0, trends = 0, phases = 0;
            PastCases any = lab.past(LOSS, Situation.ANY, isin, 5);
            for (Situation.Trend trend : List.of(Situation.Trend.UP, Situation.Trend.SIDEWAYS, Situation.Trend.DOWN)) {
                trends += lab.past(LOSS, new Situation(null, trend, null), isin, 5).finished();
                for (Situation.Phase phase : List.of(Situation.Phase.RISING, Situation.Phase.MIXED, Situation.Phase.FALLING)) {
                    days += lab.past(LOSS, new Situation(null, trend, phase), isin, 5).finished();
                }
            }
            for (Situation.Phase phase : List.of(Situation.Phase.RISING, Situation.Phase.MIXED, Situation.Phase.FALLING)) {
                Situation there = new Situation(null, null, phase);
                int cases = lab.past(LOSS, there, isin, 5).finished();
                phases += cases;
                if (isin.isEmpty()) assertTrue(cases >= lab.report(LOSS, there).map(report -> report.after(5).orElseThrow().cases()).orElse(0), "the record counts by the same phases");
            }
            // Nothing is said about the first two hundred days, so these are missing in every part.
            assertTrue(days > 0 && days <= trends && trends < any.finished() && days <= phases && phases < any.finished(), isin + ": " + days + ", " + trends + ", " + phases + " of " + any.finished());
        }
    }

    @Test void theCasesFollowTheRulesInForce() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab lab = lab(archive, patterns(PatternStrictness.NORMAL));
        assertTrue(lab.settled(LONG));
        String signal = lab.subjects().stream().map(EvidenceSubject::id).filter(id -> lab.past(id, Situation.ANY, "", 5).finished() > 20).findFirst().orElseThrow();
        archive.gate = new CountDownLatch(1);
        lab.use(patterns(PatternStrictness.STRICT));
        assertFalse(lab.current());
        assertEquals(PastCases.none(5), lab.past(signal, Situation.ANY, "", 5), "the stored shares are being replaced");
        archive.gate.countDown();
        assertTrue(lab.settled(LONG));
        assertTrue(lab.current());
        int strict = lab.past(signal, Situation.ANY, "", 5).finished(), single = 0;
        for (int i = 0; i < 8; i++) single += lab.past(signal, Situation.ANY, "DEMO" + i, 5).finished();
        assertEquals(single, strict, "nothing of the rules before is left in memory");
    }

    @Test void itIsNotDoneBeforeTheOutcomesArePutTogether() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        archive.gate = new CountDownLatch(1);
        EvidenceLab lab = lab(archive);
        while (store.readers.get() < 1) Thread.sleep(2);
        // From here on whatever is worked through can be stored, but not be read again.
        store.gate = new CountDownLatch(1);
        List<EvidenceStatus.State> told = new CopyOnWriteArrayList<>();
        lab.observe(() -> told.add(lab.status().state()));
        archive.gate.countDown();
        while (store.readers.get() < 2) Thread.sleep(2);
        assertEquals(EvidenceStatus.State.MEASURING, lab.status().state());
        assertFalse(lab.status().hasResults());
        store.gate.countDown();
        assertTrue(lab.settled(LONG));
        assertEquals(EvidenceStatus.State.READY, told.getLast());
        assertEquals(Set.of(EvidenceStatus.State.MEASURING), Set.copyOf(told.subList(0, told.size() - 1)), told.toString());
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
    }

    @Test void aPausedMeasurementStandsStillAndGoesOnLater() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        archive.gate = new CountDownLatch(1);
        EvidenceLab lab = lab(archive);
        lab.pause();
        archive.gate.countDown();
        assertEquals(EvidenceStatus.State.PAUSED, lab.status().state());
        Thread.sleep(300);
        // Whoever was already reading a share finishes it; nobody takes another one.
        int reads = archive.reads.get();
        assertTrue(reads < 8, "read: " + reads);
        assertFalse(lab.status().hasResults());
        lab.resume();
        assertTrue(lab.settled(LONG));
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
        assertTrue(lab.status().hasResults());
    }

    @Test void afterAFailureItIsTriedAgainWhenAskedTo() throws InterruptedException {
        // The first time is the start, which has nothing to read yet.
        store.damaged.set(2);
        EvidenceLab lab = lab(new Archive(8, DAYS));
        assertTrue(lab.settled(LONG));
        assertEquals(EvidenceStatus.State.PAUSED, lab.status().state());
        assertTrue(lab.status().message().contains("gescheitert"), lab.status().message());
        assertFalse(lab.status().hasResults());
        lab.resume();
        assertTrue(lab.settled(LONG));
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
        assertEquals(8, lab.status().securities());
        assertEquals("", lab.status().message());
    }

    @Test void aShareCountsOnceEvenWhenItsHomeChanges() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        archive.homes.put("DEMO1", Situation.Market.GERMANY);
        EvidenceLab lab = lab(archive);
        assertTrue(lab.settled(LONG));
        assertEquals(8, lab.status().securities());
        assertEquals(Situation.Market.GERMANY, lab.situation("DEMO1").market());
        archive.homes.put("DEMO1", Situation.Market.US);
        lab.changed();
        assertTrue(lab.settled(LONG));
        assertEquals(8, lab.status().securities());
        assertEquals(Situation.Market.US, lab.situation("DEMO1").market());
    }

    @Test void aShareThatFellOutOfTheIndexStaysInTheMeasurement() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab lab = lab(archive);
        assertTrue(lab.settled(LONG));
        archive.homes.remove("DEMO1");
        archive.add(8, DAYS);
        lab.changed();
        assertTrue(lab.settled(LONG));
        assertEquals(9, lab.status().securities());
    }

    @Test void oneUnreadableShareDoesNotStopTheOthers() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        PriceArchive broken = new PriceArchive() {
            @Override public List<Listed> shares() {
                return archive.shares();
            }

            @Override public Optional<PriceHistory> prices(Listed share) {
                if (share.isin().equals("DEMO4")) throw new IllegalStateException("damaged");
                return archive.prices(share);
            }
        };
        EvidenceLab lab = lab(broken);
        assertTrue(lab.settled(LONG));
        assertEquals(7, lab.status().securities());
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
    }

    private static int dojis(EvidenceLab lab) {
        return lab.report(EvidenceIds.pattern(PatternKind.DOJI.id()), Situation.ANY).orElseThrow().after(1).orElseThrow().cases();
    }

    @Test void otherTolerancesAreMeasuredAnewAndTheAnswersStayUntilThen() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab lab = lab(archive, patterns(PatternStrictness.LOOSE));
        assertTrue(lab.settled(LONG));
        assertEquals("", lab.status().message());
        int loose = dojis(lab);
        assertTrue(loose > 200, "dojis: " + loose);

        archive.gate = new CountDownLatch(1);
        lab.use(patterns(PatternStrictness.STRICT));
        assertEquals(loose, dojis(lab));
        assertTrue(lab.status().message().contains("neu gemessen"), lab.status().message());
        assertEquals(EvidenceStatus.State.MEASURING, lab.status().state());
        assertFalse(lab.current());
        lab.pause();
        assertFalse(lab.current(), "also while nobody works on it");
        lab.resume();
        List<String> told = new CopyOnWriteArrayList<>();
        lab.observe(() -> told.add(lab.status().state() + (lab.current() ? " new" : " old")));
        archive.gate.countDown();
        assertTrue(lab.settled(LONG));
        assertFalse(told.contains("READY old"), told.toString());
        assertEquals("READY new", told.getLast());
        assertTrue(dojis(lab) < loose / 5, "dojis: " + dojis(lab) + " after " + loose);
        assertEquals(EvidenceStatus.State.READY, lab.status().state());
        assertEquals("", lab.status().message());
        assertEquals(8, lab.status().securities());
    }

    @Test void whoTriesTolerancesAndReturnsCausesNoWork() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(8, DAYS), patterns(PatternStrictness.NORMAL));
        assertTrue(lab.settled(LONG));
        int normal = dojis(lab);
        store.saved.clear();
        lab.use(patterns(PatternStrictness.STRICT));
        lab.use(patterns(PatternStrictness.LOOSE));
        lab.use(patterns(PatternStrictness.NORMAL));
        assertTrue(lab.settled(LONG));
        assertEquals(List.of(), store.saved);
        assertEquals(normal, dojis(lab));
        assertEquals("", lab.status().message());
    }

    @Test void newRulesInTheMiddleOfTheWorkLeaveNoMixture() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab lab = lab(archive, patterns(PatternStrictness.LOOSE));
        while (store.saved.size() < 3) Thread.sleep(5);
        lab.use(patterns(PatternStrictness.STRICT));
        assertTrue(lab.settled(LONG));
        int mixed = dojis(lab);

        EvidenceLab strict = lab(archive, patterns(PatternStrictness.STRICT));
        assertTrue(strict.settled(LONG));
        assertEquals(dojis(strict), mixed);
        assertEquals(8, lab.status().securities());
    }

    @Test void afterARestartWithOtherRulesTheOldAnswersAreShownAsSuch() throws InterruptedException {
        Archive archive = new Archive(8, DAYS);
        EvidenceLab first = lab(archive, patterns(PatternStrictness.LOOSE));
        assertTrue(first.settled(LONG));
        int loose = dojis(first);
        first.close();
        archive.gate = new CountDownLatch(1);
        EvidenceLab second = lab(archive, patterns(PatternStrictness.STRICT));
        for (int i = 0; i < 500 && !second.status().hasResults(); i++) Thread.sleep(10);
        assertEquals(loose, dojis(second));
        assertTrue(second.status().message().contains("neu gemessen"), second.status().message());
        archive.gate.countDown();
        assertTrue(second.settled(LONG));
        assertTrue(dojis(second) < loose / 5);
        assertEquals("", second.status().message());
    }

    @Test void withoutPricesItWaits() throws InterruptedException {
        EvidenceLab lab = lab(new Archive(0, 0));
        assertTrue(lab.settled(LONG));
        assertEquals(EvidenceStatus.State.WAITING, lab.status().state());
        assertFalse(lab.status().hasResults());
    }

    @Test void closingInTheMiddleOfTheWorkDoesNotHang() throws InterruptedException {
        Archive archive = new Archive(12, DAYS);
        CountDownLatch told = new CountDownLatch(1);
        EvidenceLab lab = lab(archive);
        lab.observe(told::countDown);
        assertTrue(told.await(30, TimeUnit.SECONDS));
        long start = System.nanoTime();
        lab.close();
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5));
    }

    @Test void whoeverIsWritingWhenTheProgramClosesFinishesInPeace() throws InterruptedException {
        // The first worker notices the end at once, while the others are still writing.
        store.slowness = () -> Thread.currentThread().getName().equals("evidence-1") ? 10 : 400;
        EvidenceLab lab = lab(new Archive(40, DAYS));
        while (store.saved.size() < 3) Thread.sleep(2);
        lab.close();
        assertEquals(0, store.disturbed.get());
        int written = store.saved.size();
        assertTrue(written < 40, written + " of 40 shares");
        Thread.sleep(100);
        assertEquals(written, store.saved.size(), "nobody goes on after the store was closed");
    }
}
