package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loading a page: what is kept appears first and never vanishes, every part comes in its own time. */
class StockBriefingsTest {
    private Instant now = Market.AT;
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    };
    /** Jobs wait here until the test lets them run, so every state in between can be looked at. */
    private final Deque<Runnable> jobs = new ArrayDeque<>();
    private final StockBriefings briefings = new StockBriefings(clock, () -> Market.MAP, jobs::add);
    private final Subject chip = Subject.of(Market.share(Market.CHIP, "Demo Chip Corp"), null, Market.MAP);
    private final List<BriefingFacts> seen = new ArrayList<>();

    private static final DailySeries OLD = Market.series(Market.CHIP, "Demo Chip Corp", "USD", Market.quiet(30, 100, 0));
    private static final DailySeries NEW = Market.series(Market.CHIP, "Demo Chip Corp", "USD", Market.quiet(30, 100, 4));

    private void runAll() {
        while (!jobs.isEmpty()) jobs.poll().run();
    }

    private BriefingFacts last() {
        return seen.getLast();
    }

    private <T> void source(BriefingFacts.Part<T> part, Function<Subject, T> stored, Consumer<StockBriefings.Answer<T>> read) {
        briefings.source(part, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.allOf(SecurityForm.class), new StockBriefings.Source<>() {
            @Override public T stored(Subject subject) { return stored.apply(subject); }
            @Override public void read(Subject subject, StockBriefings.Answer<T> answer) { read.accept(answer); }
        });
    }

    @Test void whatIsKeptAppearsFirstAndStaysWhileTheSourceIsAsked() {
        source(BriefingFacts.PRICES, subject -> OLD, answer -> answer.found(NEW));
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        assertTrue(last().fact(BriefingFacts.PRICES).loading());
        assertFalse(last().fact(BriefingFacts.PRICES).known());
        jobs.poll().run();
        assertEquals(OLD, last().value(BriefingFacts.PRICES).orElseThrow());
        assertTrue(last().fact(BriefingFacts.PRICES).loading(), "der alte Stand steht schon da, während neu gelesen wird");
        runAll();
        assertEquals(NEW, last().value(BriefingFacts.PRICES).orElseThrow());
        assertFalse(last().loading());
        assertEquals(now, last().fact(BriefingFacts.PRICES).at());
    }

    @Test void aFailingSourceSaysWhyAndTheOldStateStays() {
        source(BriefingFacts.PRICES, subject -> OLD, answer -> { throw new IllegalStateException("Keine Verbindung."); });
        source(BriefingFacts.NEWS, subject -> null, answer -> { throw new IllegalArgumentException(); });
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        runAll();
        assertEquals(OLD, last().value(BriefingFacts.PRICES).orElseThrow());
        assertEquals("Keine Verbindung.", last().fact(BriefingFacts.PRICES).problem());
        assertEquals("Nachrichten konnten nicht geladen werden.", last().fact(BriefingFacts.NEWS).problem());
        assertFalse(last().loading());
    }

    @Test void nothingIsReadAgainBeforeItIsOldExceptWhatIsMissing() {
        int[] reads = new int[2];
        source(BriefingFacts.PRICES, subject -> null, answer -> { reads[0]++; answer.found(NEW); });
        source(BriefingFacts.NEWS, subject -> null, answer -> { reads[1]++; throw new IllegalStateException("Keine Verbindung."); });
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        runAll();
        briefings.tick();
        runAll();
        assertEquals(1, reads[0]);
        assertEquals(1, reads[1]);
        briefings.retry();
        runAll();
        assertEquals(1, reads[0], "bekannt, also kein neuer Versuch");
        assertEquals(2, reads[1], "fehlt, also nach dem Verbinden gleich noch einmal");
        now = now.plus(Duration.ofMinutes(6));
        briefings.tick();
        assertTrue(last().fact(BriefingFacts.PRICES).loading());
        assertTrue(last().fact(BriefingFacts.PRICES).known(), "beim Nachladen verschwindet nichts");
        runAll();
        assertEquals(2, reads[0]);
    }

    @Test void nobodyWatchingMeansNobodyIsAsked() {
        int[] reads = new int[1];
        source(BriefingFacts.PRICES, subject -> null, answer -> { reads[0]++; answer.found(NEW); });
        Subscription watching = briefings.watch(chip, (subject, facts) -> seen.add(facts));
        watching.close();
        runAll();
        assertEquals(0, reads[0]);
        briefings.tick();
        assertTrue(jobs.isEmpty());
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        runAll();
        assertEquals(1, reads[0], "der nächste Blick fragt wieder");
    }

    @Test void aSecondWindowGetsWhatIsKnownAtOnce() {
        int[] reads = new int[1];
        source(BriefingFacts.PRICES, subject -> null, answer -> { reads[0]++; answer.found(NEW); });
        briefings.watch(chip, (subject, facts) -> { });
        runAll();
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        assertEquals(NEW, seen.getFirst().value(BriefingFacts.PRICES).orElseThrow());
        runAll();
        assertEquals(1, reads[0]);
        assertEquals(1, briefings.watched().size());
        assertTrue(briefings.watched(Market.CHIP).isPresent());
    }

    @Test void whatAnotherWindowReadIsTakenOver() {
        DailySeries[] kept = {null};
        source(BriefingFacts.PRICES, subject -> kept[0], answer -> { });
        briefings.watch(chip, (subject, facts) -> seen.add(facts));
        runAll();
        assertTrue(last().value(BriefingFacts.PRICES).isEmpty());
        kept[0] = NEW;
        briefings.changed(BriefingFacts.PRICES, subject -> subject.key().equals("ANDERE"));
        runAll();
        assertTrue(last().value(BriefingFacts.PRICES).isEmpty());
        briefings.changed(BriefingFacts.PRICES, subject -> subject.key().equals(Market.CHIP));
        runAll();
        assertEquals(NEW, last().value(BriefingFacts.PRICES).orElseThrow());
    }

    @Test void aDerivativesPageTellsTheStoryOfItsUnderlying() {
        Instrument chipShare = Market.share(Market.CHIP, "Demo Chip Corp");
        Instrument call = new Instrument("P1", "Demo Call", "", "EUR", "DE000DEMO123", "DEMO12", BigDecimal.ONE, List.of(), "", "Optionsschein", "");
        List<Subject> subjects = new ArrayList<>();
        List<Instrument> askedFor = new ArrayList<>();
        source(BriefingFacts.PRICES, subject -> null, answer -> answer.found(NEW));
        briefings.source(BriefingFacts.COMPANY, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.of(SecurityForm.DERIVATIVE), new StockBriefings.Source<>() {
            @Override public List<com.aresstack.aitrader.domain.SecurityFundamentals> stored(Subject subject) { return null; }
            @Override public void read(Subject subject, StockBriefings.Answer<List<com.aresstack.aitrader.domain.SecurityFundamentals>> answer) {
                askedFor.add(subject.company());
            }
        });
        ProductState state = new ProductState(terms(), chipShare, new BigDecimal("104"), new BigDecimal("1.5"));
        source(BriefingFacts.PRODUCT, subject -> null, answer -> answer.found(state));
        Subject product = Subject.of(call, null, Market.MAP);
        assertNull(product.company());
        briefings.watch(product, (subject, facts) -> { subjects.add(subject); seen.add(facts); });
        assertFalse(last().fact(BriefingFacts.PRICES).loading(), "ohne Basiswert gibt es noch nichts zu fragen");
        runAll();
        assertEquals(chipShare, subjects.getLast().company());
        assertEquals("us", subjects.getLast().home().id());
        assertEquals(List.of(chipShare), askedFor);
        assertEquals(NEW, last().value(BriefingFacts.PRICES).orElseThrow());
    }

    /** Common and preferred shares have the same name; the user says once which one the product refers to. */
    @Test void theUserNamesAnotherUnderlying() {
        Instrument first = Market.share(Market.CHIP, "Demo Chip Corp"), second = Market.share(Market.BANK, "First Demo Bank");
        Instrument call = new Instrument("P1", "Demo Call", "", "EUR", "DE000DEMO123", "DEMO12", BigDecimal.ONE, List.of(), "", "Optionsschein", "");
        List<Instrument> askedFor = new ArrayList<>();
        source(BriefingFacts.PRICES, subject -> null, answer -> answer.found(NEW));
        briefings.source(BriefingFacts.COMPANY, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.of(SecurityForm.DERIVATIVE), new StockBriefings.Source<>() {
            @Override public List<com.aresstack.aitrader.domain.SecurityFundamentals> stored(Subject subject) { return null; }
            @Override public void read(Subject subject, StockBriefings.Answer<List<com.aresstack.aitrader.domain.SecurityFundamentals>> answer) {
                askedFor.add(subject.company());
            }
        });
        Subject open = Subject.of(call, null, Market.MAP);
        var unknown = briefings.watch(open, (subject, facts) -> seen.add(facts));
        runAll();
        assertEquals(List.of(), askedFor, "solange niemand den Basiswert kennt");
        unknown.close();
        var common = briefings.watch(open.withCompany(first, Market.MAP), (subject, facts) -> seen.add(facts));
        runAll();
        assertEquals(List.of(first), askedFor);
        assertEquals(NEW, last().value(BriefingFacts.PRICES).orElseThrow());
        common.close();
        List<Subject> subjects = new ArrayList<>();
        briefings.watch(open.withCompany(second, Market.MAP), (subject, facts) -> { subjects.add(subject); seen.add(facts); });
        assertTrue(last().value(BriefingFacts.PRICES).isEmpty(), "die Kurse gehörten zum falschen Basiswert");
        runAll();
        assertEquals(List.of(first, second), askedFor);
        assertEquals(second, subjects.getLast().company());
    }

    @Test void aCallerWithoutAWindowWaitsForEverythingAtOnce() {
        try (StockBriefings real = new StockBriefings(clock, () -> Market.MAP)) {
            real.source(BriefingFacts.PRICES, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.allOf(SecurityForm.class), new StockBriefings.Source<>() {
                @Override public DailySeries stored(Subject subject) { return OLD; }
                @Override public void read(Subject subject, StockBriefings.Answer<DailySeries> answer) {
                    sleep(60);
                    answer.found(NEW);
                }
            });
            real.source(BriefingFacts.PEERS, StockBriefings.LAST, Duration.ofMinutes(5), EnumSet.allOf(SecurityForm.class), new StockBriefings.Source<>() {
                @Override public BriefingFacts.Neighbourhood stored(Subject subject) { return null; }
                @Override public void read(Subject subject, StockBriefings.Answer<BriefingFacts.Neighbourhood> answer) {
                    while (answer.wanted()) sleep(5);
                }
            });
            StockBriefings.Known known = real.complete(chip, Duration.ofSeconds(20));
            assertEquals(NEW, known.facts().value(BriefingFacts.PRICES).orElseThrow(), "auf die Vergleichsfirmen wartet niemand");
            StockBriefings.Known impatient = real.complete(Subject.of(Market.share(Market.BANK, "First Demo Bank"), null, Market.MAP), Duration.ZERO);
            assertEquals(Optional.empty(), impatient.facts().value(BriefingFacts.PRICES).filter(NEW::equals));
        }
    }

    /** The reader tells the watchers while it holds the page; exactly then the waiting caller wants to look at the page. */
    @Test void theWaitingCallerAndTheReaderNeverWaitForEachOther() throws Exception {
        try (StockBriefings real = new StockBriefings(clock, () -> Market.MAP)) {
            AtomicReference<StockBriefings.Known> known = new AtomicReference<>();
            Thread caller = new Thread(() -> known.set(real.complete(chip, Duration.ofSeconds(20))), "Aufrufer");
            caller.setDaemon(true);
            real.source(BriefingFacts.PRICES, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.allOf(SecurityForm.class), new StockBriefings.Source<>() {
                @Override public DailySeries stored(Subject subject) { return null; }
                @Override public void read(Subject subject, StockBriefings.Answer<DailySeries> answer) {
                    until(caller, Thread.State.TIMED_WAITING);
                    answer.found(NEW);
                }
            });
            AtomicBoolean held = new AtomicBoolean();
            real.watch(chip, (subject, facts) -> {
                if (facts.value(BriefingFacts.PRICES).isPresent() && held.compareAndSet(false, true)) until(caller, Thread.State.BLOCKED);
            });
            caller.start();
            caller.join(10_000);
            assertFalse(caller.isAlive(), "Aufrufer und Leser warten aufeinander");
            assertTrue(held.get());
            assertEquals(NEW, known.get().facts().value(BriefingFacts.PRICES).orElseThrow());
        }
    }

    private static void until(Thread other, Thread.State state) {
        for (int tries = 0; tries < 1000 && other.getState() != state; tries++) sleep(2);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException stopped) {
            throw new IllegalStateException(stopped);
        }
    }

    static DerivativeTerms terms() {
        return new DerivativeTerms(new InstrumentRef("P1", "", "", "Demo Call"), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR", new BigDecimal("100"), null, null,
                new BigDecimal("0.1"), java.time.LocalDate.of(2026, 6, 19), null, null, false, false, "Demo Bank", java.util.Set.of(), "Demo", Market.AT);
    }

    @Test void aWindowThatShowsOnlySomePartsHasOnlyThoseRead() {
        List<String> read = new ArrayList<>();
        source(BriefingFacts.PRICES, subject -> OLD, answer -> {
            read.add("Kurse");
            answer.found(NEW);
        });
        source(BriefingFacts.NEWS, subject -> null, answer -> read.add("Nachrichten"));
        Subscription small = briefings.watch(chip, java.util.Set.of(BriefingFacts.PRICES), (subject, facts) -> seen.add(facts));
        runAll();
        assertEquals(List.of("Kurse"), read);
        assertFalse(last().loading());
        Subscription page = briefings.watch(chip, (subject, facts) -> { });
        runAll();
        assertEquals(List.of("Kurse", "Nachrichten"), read, "was schon gelesen ist, wird nicht noch einmal gelesen");
        page.close();
        now = now.plus(Duration.ofMinutes(6));
        briefings.tick();
        runAll();
        assertEquals(List.of("Kurse", "Nachrichten", "Kurse"), read, "Nachrichten zeigt kein Fenster mehr");
        briefings.refresh(chip);
        runAll();
        assertEquals(4, read.size());
        small.close();
        now = now.plus(Duration.ofMinutes(6));
        briefings.tick();
        runAll();
        assertEquals(4, read.size());
    }
}
