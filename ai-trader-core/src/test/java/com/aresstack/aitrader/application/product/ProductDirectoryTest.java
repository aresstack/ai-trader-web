package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ProductDirectoryTest {
    private static final Instrument SHARE = share("DEMO-A", "DEMOA1", "DE000DEMOA10");
    private static final Instrument OTHER_SHARE = share("DEMO-B", "DEMOB1", "DE000DEMOB19");
    private static final Instrument WARRANT = instrument("DEMO-W", "DEMOW1", "Optionsschein");
    private static final Instrument KNOCK_OUT = instrument("DEMO-K", "DEMOK1", "Optionsschein");
    private static final Listing VENUE = new Listing(new ListingId("DEMO-A.X"), "DEMO-A", "X", "Demo Xetra", "EUR", BigDecimal.ONE);

    private static final class Kept implements ProductDirectory.Store {
        private List<ProductLink> links = List.of();

        @Override public List<ProductLink> load() {
            return links;
        }

        @Override public void save(List<ProductLink> latest) {
            links = latest;
        }
    }

    private static final class Time extends Clock {
        private Instant now = Instant.parse("2026-03-02T09:30:00Z");

        private void pass(Duration time) {
            now = now.plus(time);
        }

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    private final Kept kept = new Kept();
    private final Time time = new Time();
    private final Queue<Runnable> later = new ArrayDeque<>();
    private final List<String> asked = new ArrayList<>();
    /** What a lookup finds by the id of the security; without an entry nobody knows. */
    private final Map<String, ProductLink> answers = new HashMap<>();
    private boolean connected = true;

    private static Instrument instrument(String id, String wkn, String type) {
        return new Instrument(id, "Demo " + id, "", "EUR", "", wkn, null, List.of(), "", type);
    }

    private static Instrument share(String id, String wkn, String isin) {
        return new Instrument(id, "Demo " + id, "", "EUR", isin, wkn, null, List.of(), "", "Aktie");
    }

    private static DerivativeTerms terms(ProductType type, LocalDate last, String strike) {
        return new DerivativeTerms(InstrumentRef.of(WARRANT), type, Optional.empty(), "EUR", "EUR", new BigDecimal(strike), null, null, null,
                last, last, null, false, false, "", null, "Test", Instant.EPOCH);
    }

    private ProductLink warrant(LocalDate last) {
        return ProductLink.searching(WARRANT).withTerms(terms(ProductType.CLASSIC_CALL, last, "90"), Optional.empty(), time.instant()).to(SHARE, Optional.of(VENUE));
    }

    private ProductLink knockOut(String strike) {
        return ProductLink.searching(KNOCK_OUT).withTerms(terms(ProductType.TURBO_LONG, null, strike), Optional.empty(), time.instant()).to(SHARE, Optional.of(VENUE));
    }

    private ProductLink look(ProductLink link) {
        asked.add(link.instrument().id());
        ProductLink answer = answers.get(link.instrument().id());
        if (answer == null) throw new IllegalStateException("no page");
        return link.known() ? link.withTerms(answer.terms().orElseThrow(), answer.lastTradingDay(), answer.asOf().orElseThrow()).to(link.subject(), answer.listing()) : answer;
    }

    private ProductDirectory directory(Executor worker) {
        return new ProductDirectory(this::look, kept, worker, time, () -> connected);
    }

    private void runLater() {
        for (Runnable task = later.poll(); task != null; task = later.poll()) task.run();
    }

    @Test void aShareIsAboutItselfWithoutAskingAnyone() {
        ProductDirectory links = directory(Runnable::run);
        assertEquals(State.ITSELF, links.find(SHARE).state());
        assertSame(SHARE, links.subject(SHARE));
        assertNull(links.subject(null));
        assertEquals(List.of(), asked);
    }

    @Test void answersAtOnceAndTellsWhenTheUnderlyingIsFound() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        ProductDirectory links = directory(later::add);
        List<ProductLink> told = new ArrayList<>();
        links.onChange(link -> { throw new IllegalStateException("a window that stumbles"); });
        var following = links.onChange(told::add);

        assertEquals(State.SEARCHING, links.find(WARRANT).state());
        assertTrue(links.find(WARRANT).product(), "its category says so already");
        assertSame(WARRANT, links.subject(WARRANT));
        runLater();

        ProductLink found = links.find(WARRANT);
        assertEquals(SHARE, links.subject(WARRANT));
        assertEquals(Optional.of(VENUE), found.listing());
        assertEquals(List.of(found), told);
        assertEquals(List.of("DEMO-W"), asked, "asked once, however often a table paints the row");
        following.close();
        links.choose(WARRANT, OTHER_SHARE);
        assertEquals(1, told.size(), "closed listeners hear nothing");
    }

    @Test void aProductIsFoundByAnyOfItsNames() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        // Asked for by its WKN first: the lookup finds the instrument with its id and category.
        answers.put("DEMOW1", answers.get("DEMO-W"));
        ProductDirectory links = directory(Runnable::run);
        assertEquals(SHARE, links.find(InstrumentRef.ofWkn("DEMOW1", "")).subject());
        assertEquals(SHARE, links.find(new InstrumentRef("DEMO-W", "", "", "")).subject());
        assertEquals(SHARE, links.find(new Listing(new ListingId("DEMO-W.X"), "DEMO-W", "X", "", "EUR", null)).subject());
        assertEquals(List.of("DEMOW1"), asked);
        assertEquals(1, links.on(SHARE).size());
    }

    @Test void twoQuestionsAboutOneProductBecomeOneAnswer() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        answers.put("DEMOW1", answers.get("DEMO-W"));
        ProductDirectory links = directory(later::add);
        links.find(InstrumentRef.ofWkn("DEMOW1", ""));
        links.find(new InstrumentRef("DEMO-W", "", "", ""));
        runLater();
        assertEquals(1, links.on(SHARE).size());
        links.choose(WARRANT, OTHER_SHARE);
        assertEquals(OTHER_SHARE, links.find(InstrumentRef.ofWkn("DEMOW1", "")).subject());
        assertEquals(List.of(), links.on(SHARE));
    }

    @Test void whatTheUserLooksAtComesFirst() {
        ProductDirectory links = directory(later::add);
        for (String id : List.of("1", "2", "3")) links.find(instrument(id, "", "Optionsschein"));
        links.focus(instrument("3", "", "Optionsschein"));
        links.focus(KNOCK_OUT);
        runLater();
        assertEquals(List.of("DEMO-K", "3", "1", "2"), asked);
    }

    @Test void questionsWaitForTheConnection() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        connected = false;
        ProductDirectory links = directory(Runnable::run);
        assertEquals(State.SEARCHING, links.find(WARRANT).state());
        connected = true;
        links.refresh();
        assertEquals(State.KNOWN, links.find(WARRANT).state());
    }

    @Test void whatIsKnownAnswersAfterTheNextStartBeforeTheLogin() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        Instrument unnamed = instrument("DEMO-A", "", "");
        answers.put("DEMO-A", ProductLink.itself(SHARE));
        ProductDirectory first = directory(Runnable::run);
        first.find(WARRANT);
        assertEquals(State.ITSELF, first.find(unnamed).state());

        connected = false;
        ProductDirectory next = directory(Runnable::run);
        assertEquals(SHARE, next.subject(WARRANT));
        assertEquals(State.ITSELF, next.find(unnamed).state(), "a share of a watchlist without its category is looked up only once");
        connected = true;
        next.refresh();
        assertEquals(List.of("DEMO-W", "DEMO-A"), asked);
    }

    @Test void anOlderListNeverReplacesANewerOne() throws Exception {
        CountDownLatch writing = new CountDownLatch(1), both = new CountDownLatch(2);
        List<List<ProductLink>> written = new ArrayList<>();
        ProductDirectory.Store slow = new ProductDirectory.Store() {
            @Override public List<ProductLink> load() { return List.of(); }
            @Override public void save(List<ProductLink> latest) {
                writing.countDown();
                both.countDown();
                await(both, 300);
                synchronized (written) {
                    written.add(latest);
                }
            }
        };
        ExecutorService workers = Executors.newFixedThreadPool(2);
        connected = false;
        ProductDirectory links = new ProductDirectory(this::look, slow, workers, time, () -> connected);
        links.choose(WARRANT, SHARE);
        assertTrue(writing.await(10, TimeUnit.SECONDS));
        links.choose(KNOCK_OUT, SHARE);
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(List.of(1, 2), written.stream().map(List::size).toList());
    }

    private static void await(CountDownLatch latch, long millis) {
        try {
            latch.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    @Test void anUnansweredQuestionIsAskedAgainAfterGrowingPauses() {
        ProductDirectory links = directory(Runnable::run);
        assertEquals(State.UNKNOWN, links.find(WARRANT).state());
        links.refresh();
        assertEquals(1, asked.size());
        time.pass(Duration.ofMinutes(2));
        links.refresh();
        assertEquals(2, asked.size());
        time.pass(Duration.ofMinutes(2));
        links.refresh();
        assertEquals(2, asked.size(), "the second pause is longer");
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        time.pass(Duration.ofMinutes(8));
        links.refresh();
        assertEquals(State.KNOWN, links.find(WARRANT).state());
        assertEquals(1, kept.links.size(), "only answers are kept");
    }

    @Test void theBarrierOfAnEndlessProductIsReadAgainEveryDay() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        answers.put("DEMO-K", knockOut("90"));
        ProductDirectory links = directory(Runnable::run);
        links.find(WARRANT);
        links.find(KNOCK_OUT);
        time.pass(Duration.ofDays(1));
        answers.remove("DEMO-K");
        links.refresh();
        assertEquals("90", links.find(KNOCK_OUT).terms().orElseThrow().strike().toPlainString(), "a page that cannot be read takes nothing away");
        answers.put("DEMO-K", knockOut("90.02"));
        time.pass(Duration.ofMinutes(2));
        links.refresh();
        assertEquals("90.02", links.find(KNOCK_OUT).terms().orElseThrow().strike().toPlainString());
        assertEquals(List.of("DEMO-W", "DEMO-K", "DEMO-K", "DEMO-K"), asked);
    }

    /** Without it neither ratings nor company figures are found. */
    @Test void aShareWithoutItsIsinIsLookedUpAgainTheNextDay() {
        Instrument bare = instrument("DEMO-A", "DEMOA1", "Aktie");
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)).to(bare, Optional.of(VENUE)));
        ProductDirectory links = directory(Runnable::run);
        assertEquals("", links.subject(WARRANT).isin());
        links.refresh();
        assertEquals(1, asked.size(), "not every few minutes");
        time.pass(Duration.ofDays(1));
        links.refresh();
        assertEquals(2, asked.size());
        assertEquals(1, links.on(SHARE).size(), "found by the share with its ISIN too");
    }

    @Test void aProductThatHasEndedIsLeftAlone() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 3, 6)));
        ProductDirectory links = directory(Runnable::run);
        links.find(WARRANT);
        time.pass(Duration.ofDays(30));
        assertEquals(SHARE, links.find(WARRANT).subject());
        assertEquals(1, asked.size());
    }

    @Test void theUsersAnswerIsNeverOverruled() {
        answers.put("DEMO-W", ProductLink.searching(WARRANT).withTerms(terms(ProductType.CLASSIC_CALL, LocalDate.of(2026, 6, 19), "90"), Optional.empty(), time.instant())
                .between(List.of(SHARE, OTHER_SHARE)));
        ProductDirectory links = directory(Runnable::run);
        assertEquals(List.of(SHARE, OTHER_SHARE), links.find(WARRANT).candidates());
        links.choose(WARRANT, OTHER_SHARE);
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        time.pass(Duration.ofDays(8));
        ProductLink link = links.find(WARRANT);
        assertEquals(OTHER_SHARE, link.subject());
        assertTrue(link.chosen());
        links.learn(WARRANT, SHARE, null);
        assertEquals(OTHER_SHARE, links.subject(WARRANT));
        assertTrue(directory(Runnable::run).find(WARRANT).chosen(), "remembered");
    }

    @Test void anAnswerGivenWhileTheLookupRunsWins() {
        ProductDirectory[] links = new ProductDirectory[1];
        links[0] = new ProductDirectory(link -> {
            if (!link.known()) links[0].choose(WARRANT, OTHER_SHARE);
            return link.known() ? link : warrant(LocalDate.of(2026, 6, 19));
        }, kept, Runnable::run, time, () -> true);
        assertEquals(OTHER_SHARE, links[0].find(WARRANT).subject());
    }

    @Test void whatASearchTeachesIsKnownAtOnceAndCompletedLater() {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        ProductDirectory links = directory(later::add);
        links.learn(WARRANT, SHARE, terms(ProductType.DISCOUNT_CALL, null, "88"));
        ProductLink learned = links.find(WARRANT);
        assertEquals(SHARE, learned.subject());
        assertEquals(ProductType.DISCOUNT_CALL, learned.type());
        assertEquals(Optional.empty(), learned.listing());
        runLater();
        assertEquals(Optional.of(VENUE), links.find(WARRANT).listing());
        assertEquals(ProductType.CLASSIC_CALL, links.find(WARRANT).type(), "the page of the product knows better than a row of a search");
    }

    @Test void aToolMayWaitForTheAnswerButNotForever() throws Exception {
        answers.put("DEMO-W", warrant(LocalDate.of(2026, 6, 19)));
        ProductDirectory links = directory(task -> new Thread(task).start());
        assertEquals(SHARE, links.await(WARRANT, Duration.ofSeconds(20)).subject());
        connected = false;
        assertEquals(State.SEARCHING, links.await(KNOCK_OUT, Duration.ofMillis(20)).state());
    }
}
