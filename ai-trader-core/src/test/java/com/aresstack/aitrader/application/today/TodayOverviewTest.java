package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.PanelKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TodayOverviewTest {
    private Instant now = DayPhaseTest.berlin("2026-03-04T10:00:00");
    private final AtomicLong nanos = new AtomicLong(1);
    private final AtomicBoolean online = new AtomicBoolean(true);
    private final TodayCards cards = new TodayCards();
    private final TodayStore store = TodayStore.inMemory();
    private TodayOverview overview;

    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return TodayMoment.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    /** A card whose content and pace the test decides. */
    private static class Fake implements TodayCard {
        final String key;
        final int morning, trading;
        final boolean broker, speaks;
        final AtomicInteger loads = new AtomicInteger();
        final List<Boolean> looks = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile TodayContent content;
        volatile TodayStore.Stored without;
        volatile int room;
        volatile RuntimeException failure;

        Fake(String key, int morning, int trading, boolean broker, TodayContent content) {
            this(key, morning, trading, broker, false, content);
        }

        Fake(String key, int morning, int trading, boolean broker, boolean speaks, TodayContent content) {
            this.key = key;
            this.morning = morning;
            this.trading = trading;
            this.broker = broker;
            this.speaks = speaks;
            this.content = content;
        }

        @Override public String key() { return key; }
        @Override public String title() { return "Karte " + key; }
        @Override public TodayTarget target() { return TodayTarget.window(PanelKind.NEWS); }
        @Override public int rank(DayPhase phase) { return phase == DayPhase.MORNING ? morning : trading; }
        @Override public boolean needsBroker() { return broker; }
        @Override public boolean speaks() { return speaks; }
        @Override public void watched(boolean open) { looks.add(open); }

        @Override public Optional<TodayStore.Stored> offline(TodayMoment moment) {
            return Optional.ofNullable(without);
        }

        @Override public TodayContent load(TodayMoment moment) {
            loads.incrementAndGet();
            room = moment.lines();
            if (failure != null) throw failure;
            return content;
        }
    }

    private static TodayContent lines(String... texts) {
        return TodayContent.of(java.util.stream.Stream.of(texts).map(text -> TodayLine.of(text, text)).toList());
    }

    private TodayOverview overview() {
        overview = new TodayOverview(cards, store, clock, nanos::get, Runnable::run, online::get);
        return overview;
    }

    @AfterEach
    void close() {
        if (overview != null) overview.close();
    }

    private static List<String> keys(TodayOverview.Page page) {
        return page.cards().stream().map(TodayOverview.Shown::key).toList();
    }

    private static void until(BooleanSupplier reached) throws InterruptedException {
        for (int i = 0; i < 400 && !reached.getAsBoolean(); i++) Thread.sleep(20);
        assertTrue(reached.getAsBoolean(), "not reached in time");
    }

    @Test
    void theTimeOfDayPutsTheCardsInOrder() {
        cards.register(new Fake("a", 1, 3, false, lines("x"))).register(new Fake("b", 2, 1, false, lines("y"))).register(new Fake("c", 3, 2, false, lines("z")));
        assertEquals(List.of("b", "c", "a"), keys(overview().read(Duration.ofSeconds(2))));
        now = DayPhaseTest.berlin("2026-03-04T08:00:00");
        assertEquals(List.of("a", "b", "c"), keys(overview.page()));
    }

    @Test
    void aCardWithoutAnythingToSayDoesNotAppear() {
        cards.register(new Fake("a", 1, 1, false, TodayContent.NOTHING)).register(new Fake("b", 2, 2, false, TodayContent.nothing("Heute nichts.")));
        TodayOverview.Page page = overview().read(Duration.ofSeconds(2));
        assertEquals(List.of("b"), keys(page));
        assertEquals("Heute nichts.", page.cards().get(0).content().empty());
    }

    @Test
    void theOrderOfTheUserAppliesOnceACardWasMoved() {
        cards.register(new Fake("a", 1, 3, false, lines("x"))).register(new Fake("b", 2, 1, false, lines("y"))).register(new Fake("c", 3, 2, false, lines("z")));
        overview().read(Duration.ofSeconds(2));
        overview.move("a", "b");
        assertEquals(List.of("a", "b", "c"), keys(overview.page()));
        assertTrue(overview.page().ownOrder());
        overview.move("a", null);
        assertEquals(List.of("b", "c", "a"), keys(overview.page()));
        // A card that comes later finds its place beside its neighbour of the time of day.
        cards.register(new Fake("d", 4, 4, false, lines("w")));
        overview.read(Duration.ofSeconds(2));
        assertEquals(List.of("b", "c", "a", "d"), keys(overview.page()));
        overview.byTimeOfDay();
        assertFalse(overview.page().ownOrder());
        assertEquals(store.settings().orElseThrow(), overview.settings());
    }

    @Test
    void aHiddenCardStaysHiddenAndIsNotEvenAsked() {
        Fake hidden = new Fake("a", 1, 1, false, lines("x"));
        cards.register(hidden).register(new Fake("b", 2, 2, false, lines("y")));
        overview().hide("a");
        TodayOverview.Page page = overview.read(Duration.ofSeconds(2));
        assertEquals(List.of("b"), keys(page));
        assertEquals("Karte a", page.hidden().get(0).title());
        assertEquals(0, hidden.loads.get());
        // The next start knows it as well.
        overview.close();
        assertEquals(List.of("b"), keys(overview().read(Duration.ofSeconds(2))));
        overview.show("a");
        assertEquals(List.of("a", "b"), keys(overview.read(Duration.ofSeconds(2))));
    }

    @Test
    void theHeadOfThePageKeepsItsSentenceWhenTheMarketsAreHidden() {
        Fake markets = new Fake("m", 0, 0, false, true, lines("DAX").sentence("Europa fester."));
        cards.register(markets);
        overview().hide("m");
        TodayOverview.Page page = overview.read(Duration.ofSeconds(2));
        assertEquals("Europa fester.", page.header().market());
        assertEquals(List.of(), keys(page));
        markets.content = lines("DAX").sentence("Europa schwächer.");
        nanos.addAndGet(Duration.ofMinutes(1).toNanos());
        assertEquals("Europa schwächer.", overview.read(Duration.ofSeconds(2)).header().market());
    }

    @Test
    void whatWasShownLastIsThereBeforeAnythingIsLoaded() {
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(lines("gestern"), DayPhaseTest.berlin("2026-03-03T21:43:00")))));
        cards.register(new Fake("a", 1, 1, true, lines("heute")));
        TodayOverview.Page page = overview().page();
        assertEquals("gestern", page.cards().get(0).content().lines().get(0).text());
        assertTrue(page.cards().get(0).old());
        assertEquals(DayPhaseTest.berlin("2026-03-03T21:43:00"), page.at());
        page = overview.read(Duration.ofSeconds(2));
        assertEquals("heute", page.cards().get(0).content().lines().get(0).text());
        assertFalse(page.cards().get(0).old());
    }

    @Test
    void withoutAConnectionTheLastStateStaysAndNothingIsAsked() {
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(lines("gestern"), DayPhaseTest.berlin("2026-03-03T21:43:00")))));
        Fake broker = new Fake("a", 1, 1, true, lines("heute"));
        Fake local = new Fake("b", 2, 2, false, lines("eigenes"));
        Fake empty = new Fake("c", 3, 3, true, lines("nie gesehen"));
        cards.register(broker).register(local).register(empty);
        online.set(false);
        TodayOverview.Page page = overview().read(Duration.ofSeconds(2));
        assertFalse(page.online());
        assertEquals(List.of("a", "b"), keys(page));
        assertTrue(page.cards().get(0).old());
        assertFalse(page.cards().get(0).loading());
        assertFalse(page.cards().get(1).old());
        assertEquals(0, broker.loads.get());
    }

    @Test
    void aFailureLeavesWhatWasThere() {
        Fake card = new Fake("a", 1, 1, false, lines("x"));
        cards.register(card);
        overview().read(Duration.ofSeconds(2));
        card.failure = new IllegalStateException("Dienst antwortet nicht");
        nanos.addAndGet(Duration.ofMinutes(5).toNanos());
        TodayOverview.Page page = overview.read(Duration.ofSeconds(2));
        assertEquals("x", page.cards().get(0).content().lines().get(0).text());
        assertEquals("Dienst antwortet nicht", page.cards().get(0).problem());
    }

    @Test
    void whileThePageIsOpenACardKeepsItsPlaceUntilItGivesUp() throws Exception {
        Fake slow = new Fake("a", 1, 1, false, TodayContent.PENDING);
        cards.register(slow);
        AtomicInteger changes = new AtomicInteger();
        Subscription watching = overview().watch(changes::incrementAndGet);
        until(() -> slow.loads.get() > 0);
        assertEquals(List.of("a"), keys(overview.page()));
        assertTrue(overview.page().cards().get(0).loading());
        nanos.addAndGet(Duration.ofSeconds(21).toNanos());
        assertEquals(List.of(), keys(overview.page()));
        slow.content = lines("doch noch");
        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        until(() -> keys(overview.page()).equals(List.of("a")));
        assertEquals(List.of(true), slow.looks);
        watching.close();
        assertEquals(List.of(true, false), slow.looks);
        // What was shown last is kept for the next start.
        assertEquals("doch noch", store.contents().get("a").content().lines().get(0).text());
    }

    @Test
    void aPageThatWasFilledBeforeKeepsItsShapeAndACardWithoutNewsComesWhenItHasSome() throws Exception {
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(lines("gestern"), DayPhaseTest.berlin("2026-03-03T21:43:00")))));
        Fake quiet = new Fake("b", 2, 2, false, TodayContent.PENDING);
        // Nothing that needs the broker was ever shown: such a card tells that it is on its way.
        Fake depot = new Fake("c", 3, 3, true, TodayContent.PENDING);
        cards.register(new Fake("a", 1, 1, false, lines("heute"))).register(quiet).register(depot);
        try (var looking = overview().watch(() -> { })) {
            until(() -> depot.loads.get() > 0 && quiet.loads.get() > 0);
            assertEquals(List.of("a", "c"), keys(overview.page()));
            quiet.content = lines("doch etwas");
            overview.refresh();
            until(() -> keys(overview.page()).equals(List.of("a", "b", "c")));
        }
    }

    @Test
    void theContentOfTheLastStartStaysUntilTheNewOneIsComplete() throws Exception {
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(lines("DAX", "Dow"), DayPhaseTest.berlin("2026-03-03T21:43:00")))));
        Fake card = new Fake("a", 1, 1, false, lines("DAX").pending(true));
        cards.register(card);
        Subscription watching = overview().watch(() -> { });
        until(() -> card.loads.get() > 0);
        assertEquals(2, overview.page().cards().get(0).content().lines().size());
        assertTrue(overview.page().cards().get(0).loading());
        nanos.addAndGet(Duration.ofSeconds(9).toNanos());
        until(() -> overview.page().cards().get(0).content().lines().size() == 1);
        card.content = lines("DAX", "Dow", "Gold");
        nanos.addAndGet(Duration.ofSeconds(6).toNanos());
        until(() -> overview.page().cards().get(0).content().lines().size() == 3);
        assertFalse(overview.page().cards().get(0).loading());
        watching.close();
    }

    @Test
    void aCardThatIsLongOnItsWayIsAskedLessOften() {
        Fake slow = new Fake("a", 1, 1, true, TodayContent.PENDING);
        cards.register(slow);
        overview().read(Duration.ZERO);
        askedAfter(1, slow, 2);
        askedAfter(10, slow, 3);
        askedAfter(1, slow, 3);
        askedAfter(4, slow, 4);
        slow.content = lines("da");
        askedAfter(5, slow, 5);
        assertEquals(List.of("a"), keys(overview.page()));
    }

    private void askedAfter(int seconds, Fake card, int loads) {
        nanos.addAndGet(Duration.ofSeconds(seconds).toNanos());
        overview.read(Duration.ZERO);
        assertEquals(loads, card.loads.get());
    }

    @Test
    void hidingACardOnTheOpenPageLetsItRest() throws Exception {
        Fake card = new Fake("a", 1, 1, false, lines("x"));
        cards.register(card);
        Subscription watching = overview().watch(() -> { });
        until(() -> !card.looks.isEmpty());
        overview.hide("a");
        assertEquals(List.of(true, false), card.looks);
        overview.show("a");
        assertEquals(List.of(true, false, true), card.looks);
        watching.close();
    }

    @Test
    void anAdvisorReadsWhatTheUserSees() {
        cards.register(new Fake("m", 0, 0, true, TodayContent.of(List.of(TodayLine.of("dax", "DAX").value("24.310,55").change("+0,42 %", TodayLine.Trend.UP)
                .note("vorbörslich"))).sentence("Europa etwas fester.")));
        cards.register(new Fake("n", 1, 1, false, TodayContent.of(List.of(TodayLine.of("7", "Demo Chip hebt Prognose an").lead("9:12").past(true)
                .to(TodayTarget.in(PanelKind.NEWS, "7"))))));
        cards.register(new Fake("h", 2, 2, false, lines("x")));
        overview().hide("h");
        String text = TodayTools.text(overview.read(Duration.ofSeconds(2)));
        assertTrue(text.startsWith("Mittwoch, 4. März, 10:00 Uhr. Xetra ist geöffnet bis 17:30 Uhr."), text);
        assertTrue(text.contains("Europa etwas fester."), text);
        assertTrue(text.contains("Karte m:\n- DAX 24.310,55, +0,42 %; vorbörslich"), text);
        assertTrue(text.contains("- 9:12: Demo Chip hebt Prognose an; schon vorbei [Meldung 7]"), text);
        assertTrue(text.contains("Vom Nutzer ausgeblendet: Karte h."), text);
        online.set(false);
        assertTrue(TodayTools.text(overview.page()).contains("Keine Verbindung zu comdirect; Kurse und Depot sind vom letzten Stand, 10:00 Uhr."),
                TodayTools.text(overview.page()));
        assertEquals("today_read", TodayTools.read(overview).name());
    }

    @Test
    void theQuickQuestionsHaveTheirToolAtHand() {
        assertEquals(TodayTools.TOPIC.id(), ToolTopic.of("today_read"));
        for (String question : List.of("Was ist heute wichtig für mich?", "Warum steigt oder fällt der Markt heute?", "Fass mir den Tag zusammen", "Wie steht der Markt?")) {
            assertTrue(TodayTools.TOPIC.meant(question) > 0, question);
        }
        assertEquals(0, TodayTools.TOPIC.meant("Zeichne mir die Unterstützung in den Chart"));
    }

    @Test
    void invitationsAreShownOnceInALifetime() {
        assertEquals(Optional.empty(), store.settings());
        overview().welcomed();
        assertTrue(store.settings().orElseThrow().welcome());
    }

    @Test
    void closingTheProgramWritesTheLastContentAndTellsTheCards() throws InterruptedException {
        Fake card = new Fake("a", 1, 1, false, lines("x"));
        cards.register(card);
        overview().watch(() -> { });
        until(() -> keys(overview.page()).equals(List.of("a")) && !overview.page().cards().get(0).loading());
        // The worker of a program that ends runs nothing any more, so the content has to be written before closing returns.
        overview.close();
        assertEquals("x", store.contents().get("a").content().lines().get(0).text());
        assertEquals(List.of(true, false), card.looks);
    }

    private static String text(TodayOverview.Page page, int card) {
        return page.cards().get(card).content().lines().get(0).text();
    }

    @Test
    void withoutAConnectionACardThatShowedNothingYetSaysWhatIsKeptOnThisComputer() {
        Fake markets = new Fake("a", 1, 1, true, lines("Kurs von jetzt"));
        markets.without = new TodayStore.Stored(lines("Schlusskurs"), DayPhaseTest.berlin("2026-03-03T22:00:00"));
        cards.register(markets);
        online.set(false);
        TodayOverview.Page page = overview().read(Duration.ofSeconds(2));
        assertEquals("Schlusskurs", text(page, 0));
        assertTrue(page.cards().get(0).old());
        assertEquals(DayPhaseTest.berlin("2026-03-03T22:00:00"), page.at());
        assertEquals(0, markets.loads.get());
        // It is worked out anew at every start: "gestern" is another day then.
        overview.close();
        assertTrue(store.contents().isEmpty());
        online.set(true);
        assertEquals("Kurs von jetzt", text(overview().read(Duration.ofSeconds(2)), 0));
    }

    @Test
    void whatTheLastLoginShowedStaysUnlessSomethingOfALaterDayIsKept() {
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(lines("mit Tageslinie"), DayPhaseTest.berlin("2026-03-03T21:43:00")))));
        Fake markets = new Fake("a", 1, 1, true, lines("Kurs von jetzt"));
        markets.without = new TodayStore.Stored(lines("Schlusskurs vom Dienstag"), DayPhaseTest.berlin("2026-03-03T22:00:00"));
        cards.register(markets);
        online.set(false);
        assertEquals("mit Tageslinie", text(overview().read(Duration.ofSeconds(2)), 0));
        markets.without = new TodayStore.Stored(lines("Schlusskurs vom Mittwoch"), DayPhaseTest.berlin("2026-03-04T17:30:00"));
        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertEquals("Schlusskurs vom Mittwoch", text(overview.read(Duration.ofSeconds(2)), 0));
        markets.without = null;
        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertEquals("Schlusskurs vom Mittwoch", text(overview.read(Duration.ofSeconds(2)), 0), "content never disappears because an answer is missing");
    }

    @Test
    void nothingDisappearsWhileTheAnswerAfterTheLoginTakesLong() {
        Fake markets = new Fake("a", 1, 1, true, TodayContent.PENDING);
        markets.without = new TodayStore.Stored(lines("Schlusskurs"), DayPhaseTest.berlin("2026-03-03T22:00:00"));
        cards.register(markets);
        online.set(false);
        overview().read(Duration.ofSeconds(2));
        online.set(true);
        for (int i = 0; i < 6; i++) {
            nanos.addAndGet(Duration.ofSeconds(61).toNanos());
            assertEquals("Schlusskurs", text(overview.read(Duration.ZERO), 0));
        }
        assertTrue(markets.loads.get() > 1);
        markets.content = lines("Kurs von jetzt");
        nanos.addAndGet(Duration.ofSeconds(6).toNanos());
        assertEquals("Kurs von jetzt", text(overview.read(Duration.ZERO), 0));
    }

    @Test
    void anAnswerWithoutTheBrokerThatComesAfterTheLoginCountsForNothing() {
        Fake markets = new Fake("a", 1, 1, true, lines("Kurs von jetzt")) {
            @Override public Optional<TodayStore.Stored> offline(TodayMoment moment) {
                online.set(true);
                return super.offline(moment);
            }
        };
        markets.without = new TodayStore.Stored(lines("Schlusskurs"), DayPhaseTest.berlin("2026-03-03T22:00:00"));
        cards.register(markets);
        online.set(false);
        assertEquals("Kurs von jetzt", text(overview().read(Duration.ofSeconds(2)), 0));
    }

    @Test
    void aLargerWindowAsksForMoreLinesAtOnce() throws Exception {
        Fake card = new Fake("a", 1, 1, false, lines("x"));
        cards.register(card);
        Subscription watching = overview().watch(() -> { });
        until(() -> card.loads.get() == 1);
        assertEquals(TodayMoment.FEW, card.room);
        overview.room(9);
        assertEquals(9, card.room);
        overview.room(9);
        assertEquals(2, card.loads.get());
        watching.close();
    }

    @Test
    void whatTheWorkerDidNotGetToIsWrittenAtTheEnd() throws Exception {
        List<Runnable> stuck = new ArrayList<>();
        AtomicBoolean ending = new AtomicBoolean();
        Fake card = new Fake("a", 1, 1, false, lines("x"));
        cards.register(card);
        overview = new TodayOverview(cards, store, clock, nanos::get, task -> {
            if (ending.get()) stuck.add(task);
            else task.run();
        }, online::get);
        Subscription watching = overview.watch(() -> { });
        until(() -> card.loads.get() > 0 && !overview.page().cards().get(0).loading());
        ending.set(true);
        // The window closes first; the worker takes the content but does not get to write it.
        watching.close();
        assertTrue(store.contents().isEmpty());
        overview.close();
        assertEquals("x", store.contents().get("a").content().lines().get(0).text());
    }

    @Test
    void whatWasTodayAtTheLastLoginIsCalledYesterdayTheNextDay() {
        TodayContent depot = TodayContent.of(List.of()).head(TodayLine.of("value", "Depot").value("1.000,00 €").lead("heute"));
        store.save(new LinkedHashMap<>(Map.of("a", new TodayStore.Stored(depot, DayPhaseTest.berlin("2026-03-03T16:30:00")))));
        cards.register(new Fake("a", 1, 1, true, depot));
        online.set(false);
        assertEquals("gestern", overview().read(Duration.ofSeconds(2)).cards().get(0).content().head().lead());
        online.set(true);
        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertEquals("heute", overview.read(Duration.ofSeconds(2)).cards().get(0).content().head().lead());
    }
}
