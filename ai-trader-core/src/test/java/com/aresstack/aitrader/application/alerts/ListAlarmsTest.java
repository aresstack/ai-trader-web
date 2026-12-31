package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.UnknownCondition;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static com.aresstack.aitrader.application.alerts.Bench.DEMO;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER_VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One alarm for a whole list: "one of mine falls by 5 % today". */
class ListAlarmsTest {
    private static final Instrument THIRD = instrument(3);
    private static final AlertCondition FALLS = new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5));
    private static final Set<String> BOTH = Set.of(VENUE.id().value(), OTHER_VENUE.id().value());

    private final Bench bench = new Bench();

    ListAlarmsTest() {
        bench.market.previousClose = of(100);
        bench.lists.mine(DEMO, OTHER);
    }

    private static Instrument instrument(int number) {
        return new Instrument("demo-" + number, "Demo " + number + " AG", "Demo", "EUR", "", "", BigDecimal.ONE, List.of("DEMO"));
    }

    private static AlertRequest request(AlertCondition each) {
        return AlertRequest.of(null, null, new ListCondition("mine", "Meine Werte", each));
    }

    /** One price a second later. */
    private void price(Instrument instrument, double price) {
        bench.clock.set(bench.clock.instant().plusSeconds(1));
        bench.market.quote(Bench.listing(instrument), price, bench.clock.instant());
    }

    private AlertView whole() {
        return bench.desk.views().stream().filter(view -> ListMembers.whole(view.alert())).findFirst().orElseThrow();
    }

    @Test
    void everySecurityOfTheListReportsForItself() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating().note("nachkaufen?"));
        assertEquals("Jeder in „Meine Werte“ −5 % heute", alert.line());
        assertEquals(BOTH, bench.market.open.keySet());
        assertEquals(1, bench.added.size(), "the user has set one alarm");
        price(DEMO, 99);
        price(OTHER, 97);
        price(OTHER, 94.8);
        assertEquals(List.of("Demo Handel AG heute −5,2 %"), bench.told());
        Alert told = bench.hits.getFirst().getFirst();
        assertEquals(OTHER, told.instrument());
        assertEquals(alert.id(), told.partOf());
        assertEquals("nachkaufen?", told.note());
        price(DEMO, 94);
        assertEquals(List.of("Demo Handel AG heute −5,2 %", "Demo Industrie AG heute −6,0 %"), bench.told());
        Alert whole = desk.find(alert.id()).orElseThrow();
        assertTrue(whole.armed(bench.clock.instant()));
        assertEquals("Demo Industrie AG heute −6,0 %", whole.last().headline(), "it says who has reported last");
        assertFalse(whole.unseen(), "there is nothing to confirm but the notice of the security itself");
    }

    @Test
    void theUserSeesOneAlarmAndWhatHasGoneOff() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating());
        price(DEMO, 99);
        price(OTHER, 97);
        assertEquals(List.of(alert), desk.all());
        assertEquals(1, desk.views().size());
        assertEquals(AlertView.State.ARMED, whole().state());
        assertEquals("Demo Handel noch 2,1 %", whole().distance().text(), "as near as the nearest of them");
        assertEquals(List.of("Demo Handel AG", "Demo Industrie AG"), whole().parts().stream().map(part -> part.alert().name()).toList());
        assertTrue(desk.alerts(DEMO).isEmpty(), "it has none of its own");
        assertEquals(1, desk.covering(DEMO).size());

        price(DEMO, 94);
        assertEquals(List.of("Demo Industrie AG", "Jeder in „Meine Werte“"), desk.views().stream().map(view -> view.alert().name()).toList());
        assertEquals(AlertView.State.FRESH, desk.views().getFirst().state());
        assertEquals("Demo Handel noch 2,1 %", whole().distance().text(), "the one that has just reported is not the next one");
        assertEquals(1, desk.unseen().size());
        desk.seen(desk.unseen().getFirst().id());
        assertEquals(1, desk.views().size(), "seen, it goes on quietly");
        assertTrue(desk.unseen().isEmpty());
    }

    @Test
    void whatComesToTheListIsWatchedAndWhatLeavesItIsNot() {
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        price(DEMO, 97);
        String before = desk.covering(DEMO).getFirst().id();
        bench.lists.mine(DEMO, THIRD);
        assertEquals(Set.of(VENUE.id().value(), "demo-3.DEMO"), bench.market.open.keySet());
        assertEquals(before, desk.covering(DEMO).getFirst().id(), "who stays goes on");
        price(THIRD, 94);
        price(THIRD, 93);
        assertTrue(bench.told().isEmpty(), "it had fallen that far before it came to the list");
        price(THIRD, 97);
        price(THIRD, 94);
        assertEquals(List.of("Demo 3 AG heute −6,0 %"), bench.told());
        bench.lists.mine();
        assertTrue(bench.market.open.isEmpty());
        assertEquals("Liste ist leer", whole().waiting());
    }

    @Test
    void aSecurityThatStandsThereTwiceIsWatchedOnce() {
        Listing elsewhere = new Listing(new com.aresstack.aitrader.domain.ListingId("demo-a.X"), DEMO.id(), "X", "X", "EUR", BigDecimal.ONE);
        bench.lists.put(AlertLists.Listed.of("mine", "Meine Werte", List.of(new AlertLists.Member(DEMO, VENUE), new AlertLists.Member(DEMO, elsewhere))));
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        bench.pass(Duration.ofMinutes(2));
        assertEquals(1, desk.covering(DEMO).size());
        assertEquals(VENUE, desk.covering(DEMO).getFirst().listing());
        bench.lists.put(AlertLists.Listed.of("mine", "Meine Werte", List.of(new AlertLists.Member(DEMO, elsewhere))));
        assertEquals(elsewhere, desk.covering(DEMO).getFirst().listing(), "the list names another venue now");
    }

    @Test
    void aDeletedListSaysSoAndGoesOnWhenItIsBack() {
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        bench.lists.delete("mine");
        assertEquals(AlertView.State.WAITING, whole().state());
        assertEquals("Liste gibt es nicht mehr", whole().waiting());
        assertTrue(bench.market.open.isEmpty());
        bench.lists.mine(DEMO, OTHER);
        assertEquals(BOTH, bench.market.open.keySet());
    }

    @Test
    void aListThatIsCalledSomethingElseNowKeepsItsAlarm() {
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        String before = desk.covering(DEMO).getFirst().id();
        bench.lists.put(AlertLists.Listed.of("mine", "Favoriten", List.of(new AlertLists.Member(DEMO, VENUE))));
        assertEquals("Jeder in „Favoriten“", whole().alert().name());
        assertEquals(before, desk.covering(DEMO).getFirst().id());
    }

    /** Before the login nobody can say what lies in the depot of the bank. */
    @Test
    void aListThatIsNotKnownYetTakesNothingAway() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating());
        String known = "Depot erst nach der Anmeldung";
        bench.lists.put(new AlertLists.Listed("mine", "Meine Werte", List.of(), any -> true, known));
        assertEquals(BOTH, bench.market.open.keySet());
        desk.remove(alert.id());
        desk.add(request(FALLS).repeating());
        assertTrue(bench.market.open.isEmpty());
        assertEquals(known, whole().waiting());
    }

    @Test
    void whatIsDoneWithOneOfThemIsDoneWithTheWhole() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating());
        String part = desk.covering(DEMO).getFirst().id();
        desk.disarm(part);
        assertEquals(AlertView.State.OFF, whole().state());
        assertTrue(bench.market.open.isEmpty());
        desk.arm(alert.id());
        assertEquals(BOTH, bench.market.open.keySet());
        AlertCondition other = new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(3));
        desk.change(desk.covering(OTHER).getFirst().id(), request(other).repeating());
        assertEquals(List.of("−3 % heute", "−3 % heute", "−3 % heute"), List.of(whole().alert().text(), desk.covering(DEMO).getFirst().text(), desk.covering(OTHER).getFirst().text()));
        Alert removed = desk.remove(desk.covering(DEMO).getFirst().id()).orElseThrow();
        assertEquals(alert.id(), removed.id());
        assertTrue(desk.views().isEmpty());
        assertTrue(bench.market.open.isEmpty());
        desk.restore(removed);
        assertEquals(BOTH, bench.market.open.keySet());
    }

    @Test
    void anotherNoteOrEndDoesNotMakeThemBeginAgain() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating());
        price(DEMO, 94);
        price(DEMO, 97);
        price(DEMO, 95.5);
        String before = desk.covering(DEMO).getFirst().id();
        desk.change(alert.id(), request(FALLS).repeating().note("ansehen"));
        Alert part = desk.covering(DEMO).getFirst();
        assertEquals(before, part.id());
        assertEquals("ansehen", part.note());
        price(DEMO, 94);
        assertEquals("ansehen", bench.hits.getLast().getFirst().note());
    }

    @Test
    void onceMeansOnceForEachOfThem() {
        AlertDesk desk = bench.start();
        desk.add(request(FALLS));
        price(DEMO, 99);
        price(OTHER, 99);
        price(DEMO, 94);
        assertEquals(AlertView.State.ARMED, whole().state());
        desk.allSeen();
        price(DEMO, 99);
        price(DEMO, 94);
        assertEquals(1, bench.told().size());
        assertEquals(Set.of(OTHER_VENUE.id().value()), bench.market.open.keySet());
        price(OTHER, 94);
        desk.allSeen();
        assertEquals(1, desk.views().size());
        assertEquals("jeder hat sich gemeldet", whole().waiting());
    }

    @Test
    void whatHappenedWhileTheProgramWasOffIsToldForEachOfThem() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(request(FALLS).repeating());
        price(DEMO, 99);
        price(OTHER, 99);
        String before = desk.covering(DEMO).getFirst().id();
        desk.close();
        assertEquals(3, bench.store.kept.size());
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-09T00:00", new double[] {100, 100, 100, 100}, new double[] {100, 100, 94, 96});
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:30", new double[] {99, 99, 94, 94}, new double[] {94, 96, 94, 96});
        bench.clock.set("2027-03-10T12:00");
        bench.restart();
        bench.start();
        assertEquals(1, bench.hits.size(), "told in one piece");
        assertEquals(List.of("Demo Industrie AG heute −6,0 %", "Demo Handel AG heute −6,0 %"), bench.told());
        assertTrue(bench.hits.getFirst().stream().allMatch(told -> told.last().missed() && told.partOf().equals(alert.id())));
        assertEquals(before, bench.hits.getFirst().getFirst().id());
        assertTrue(bench.desk.find(alert.id()).orElseThrow().last().missed());
    }

    @Test
    void whatHappenedBeforeItsEndIsStillTold() {
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating().until(java.time.LocalDateTime.parse("2027-03-10T11:00").atZone(Bench.BERLIN).toInstant()));
        price(DEMO, 99);
        price(OTHER, 99);
        desk.close();
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-09T00:00", new double[] {100, 100, 100, 100}, new double[] {100, 100, 94, 96});
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:30", new double[] {99, 99, 94, 94}, new double[] {94, 96, 94, 96});
        bench.clock.set("2027-03-10T12:00");
        bench.restart();
        bench.start();
        assertEquals(2, bench.told().size());
        bench.desk.allSeen();
        bench.desk.tick();
        assertEquals(AlertView.State.EXPIRED, whole().state());
        assertTrue(bench.desk.covering(DEMO).isEmpty());
        assertEquals(1, bench.store.kept.size(), "nothing is left of its parts");
    }

    @Test
    void somethingIsSaidAboutThoseThatAreNotWatched() {
        Bench.Market market = bench.market;
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        assertEquals("noch kein Kurs", whole().waiting());
        price(DEMO, 99);
        assertEquals(AlertView.State.ARMED, whole().state());
        assertEquals("1 von 2: noch kein Kurs", whole().waiting());
        price(OTHER, 99);
        assertEquals("", whole().waiting());
        desk.connected(false);
        assertEquals("Verbindung getrennt", whole().waiting());
        assertEquals(AlertView.State.WAITING, whole().state());
        assertEquals(2, market.subscriptions);
    }

    @Test
    void aVeryLongListIsWatchedAsFarAsOneAlarmReaches() {
        bench.lists.mine(IntStream.range(0, 130).mapToObj(ListAlarmsTest::instrument).toArray(Instrument[]::new));
        AlertDesk desk = bench.start();
        desk.add(request(FALLS).repeating());
        assertEquals(100, bench.market.open.size());
        for (int i = 0; i < 100; i++) price(instrument(i), 99);
        assertEquals("30 von 130: höchstens 100 je Alarm", whole().waiting());
        assertEquals(AlertView.State.ARMED, whole().state());
    }

    @Test
    void aKindThatIsInstalledLaterBeginsToWatchThem() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.of(null, null, new ListCondition("mine", "Meine Werte", new UnknownCondition("extreme", Map.of("side", "low"), "fehlt noch"))));
        assertEquals("fehlt noch", desk.covering(DEMO).isEmpty() ? "" : whole().waiting());
        desk.tick();
        assertTrue(((ListCondition) whole().alert().condition()).each() instanceof ExtremeCondition);
        assertTrue(desk.covering(DEMO).getFirst().condition() instanceof ExtremeCondition);
        assertEquals(BOTH, bench.market.open.keySet());
    }

    /** A hundred securities must not ask for a hundred courses of prices at once. */
    @Test
    @Timeout(20)
    void theirCandlesAreFetchedAFewAtATime() throws Exception {
        Instrument[] many = IntStream.range(0, 20).mapToObj(ListAlarmsTest::instrument).toArray(Instrument[]::new);
        bench.lists.mine(many);
        AtomicInteger now = new AtomicInteger(), most = new AtomicInteger();
        CountDownLatch all = new CountDownLatch(many.length), busy = new CountDownLatch(6), go = new CountDownLatch(1);
        AlertMarket slow = new AlertMarket() {
            @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
                return () -> { };
            }

            @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
                most.accumulateAndGet(now.incrementAndGet(), Math::max);
                busy.countDown();
                try {
                    go.await();
                } catch (InterruptedException ending) {
                    Thread.currentThread().interrupt();
                }
                now.decrementAndGet();
                all.countDown();
                return new HistoricalDataSnapshot(listing, request.period(), List.of(), null, null);
            }

            @Override public Optional<MarketDataSnapshot.Quote> newest(Listing listing) {
                return Optional.empty();
            }

            @Override public Optional<Listing> venue(Instrument instrument) {
                return Optional.of(Bench.listing(instrument));
            }

            @Override public TradingCalendar calendar(Listing listing) {
                return bench.market.calendar(listing);
            }
        };
        ExecutorService worker = Executors.newCachedThreadPool();
        try (AlertDesk desk = new AlertDesk(new AlertKinds(), AlertStore.none(), slow, bench.clock, worker).lists(bench.lists)) {
            desk.start();
            desk.add(request(new ExtremeCondition(false)));
            assertTrue(busy.await(10, TimeUnit.SECONDS));
            Thread.sleep(100);
            assertEquals(6, most.get());
            go.countDown();
            assertTrue(all.await(10, TimeUnit.SECONDS), "every one of them has its turn");
            assertEquals(6, most.get());
        } finally {
            worker.shutdownNow();
        }
    }
}
