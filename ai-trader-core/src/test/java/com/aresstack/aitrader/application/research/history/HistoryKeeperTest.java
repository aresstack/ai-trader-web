package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.application.research.history.HistoryGroup.Member;
import com.aresstack.aitrader.application.research.history.HistoryKeeper.Pace;
import com.aresstack.aitrader.application.research.history.HistoryKeeper.Progress;
import com.aresstack.aitrader.application.research.history.HistoryKeeper.State;
import com.aresstack.aitrader.application.research.history.HistoryKeeper.Update;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The collector of daily bars, step by step on a clock the test moves; invented securities. */
class HistoryKeeperTest {
    /** Monday, after the American close and the time its prices take to settle. */
    private Instant now = Instant.parse("2031-03-10T21:30:00Z");
    private long tick;
    private boolean online = true;

    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    };

    /** Weekday bars for every ISIN; remembers what was asked. */
    private final class Broker implements CachedDailyHistory.Source {
        final List<String> asked = new CopyOnWriteArrayList<>();
        final Set<String> unknown = new HashSet<>();
        final Set<String> failing = new HashSet<>();
        double factor = 1;
        /** Runs once, in the middle of the next request. */
        Runnable meanwhile;

        @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
            if (unknown.contains(isin)) {
                asked.add(isin + " ?");
                return Optional.empty();
            }
            return Optional.of(new CachedDailyHistory.Target("i-" + isin, "", name, "",
                    new Listing(new ListingId("i-" + isin + "@H"), "i-" + isin, "H", "Heimat", market.currency(), BigDecimal.ONE), true));
        }

        @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
            String isin = target.instrumentId().substring(2);
            LocalDate today = now.atZone(market.zone()).toLocalDate();
            long days = java.time.temporal.ChronoUnit.DAYS.between(from, today);
            asked.add(isin + (days > 1000 ? " deep" : days > 100 ? " year" : " top-up"));
            if (failing.contains(isin)) throw new IllegalStateException("Zeitüberschreitung");
            Runnable other = meanwhile;
            meanwhile = null;
            if (other != null) other.run();
            List<DailyBar> bars = new ArrayList<>();
            for (LocalDate day = from; !day.isAfter(today); day = day.plusDays(1)) {
                if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                BigDecimal close = BigDecimal.valueOf((100 + day.toEpochDay() % 50) * factor);
                bars.add(new DailyBar(day, close, close, close, close, BigDecimal.TEN));
            }
            return bars;
        }

        List<String> take() {
            List<String> all = List.copyOf(asked);
            asked.clear();
            return all;
        }
    }

    private static final class Memory implements CachedDailyHistory.Store {
        final Map<String, DailySeries> saved = new ConcurrentHashMap<>();

        @Override public Optional<DailySeries> load(String marketId, String isin) { return Optional.ofNullable(saved.get(marketId + isin)); }
        @Override public void save(String marketId, DailySeries series) { saved.put(marketId + series.isin(), series); }
    }

    private static HistoryGroup group(String id, HomeMarket market, String... isins) {
        return new HistoryGroup(id, id.toUpperCase(), java.util.stream.Stream.of(isins).map(isin -> new Member(isin, isin, market)).toList());
    }

    private final Map<String, HistoryGroup> groups = new ConcurrentHashMap<>(Map.of(
            "big", group("big", HomeMarket.US, "US1", "US2", "US3"),
            "small", group("small", HomeMarket.US, "US2", "US4"),
            "dax", group("dax", HomeMarket.GERMANY, "DE1", "DE2")));
    private final Broker broker = new Broker();
    private final Memory store = new Memory();
    private final CachedDailyHistory history = new CachedDailyHistory(broker, store, () -> online, clock);
    private final HistoryKeeper keeper = keeper(new Pace(Duration.ZERO, Duration.ofMillis(250), Duration.ofMillis(700), Duration.ofSeconds(8), 3));

    private HistoryKeeper keeper(Pace pace) {
        return new HistoryKeeper(history, id -> Optional.ofNullable(groups.get(id)), () -> online, clock, pace, () -> tick);
    }

    private void pass(Duration time) {
        now = now.plus(time);
        tick += time.toNanos();
    }

    /** Everything there is to do, one step after the other. */
    private int work() {
        int steps = 0;
        while (keeper.step(false).isPresent()) if (++steps > 200) fail("the keeper never comes to rest: " + broker.asked);
        return steps;
    }

    private Progress progress(String id) {
        return keeper.progress(id).orElseThrow();
    }

    @Test void theMarketOnScreenComesFirstThenTheWishesInTheirOrder() {
        keeper.want("search", "dax", 300);
        keeper.want("search", "big", 300);
        keeper.show("window", "small");
        // Right after the start only the window is served.
        assertEquals(2, work());
        assertEquals(List.of("US2 year", "US4 year"), broker.take());
        assertEquals(State.READY, progress("small").state());
        assertEquals(State.LOADING, progress("big").state());
        assertEquals(1, progress("big").stored(), "one member is shared by both markets");

        pass(Duration.ofSeconds(10));
        assertEquals(Optional.of(Duration.ofMillis(250)), keeper.step(false));
        work();
        assertEquals(List.of("DE1 year", "DE2 year", "US1 year", "US3 year"), broker.take());
        assertEquals(new Progress("big", "BIG", State.READY, 3, 3, 3, 3, 0), progress("big"));
        assertEquals(1, progress("big").share());
    }

    @Test void aYearOfEveryMarketComesBeforeTheFullDepth() {
        keeper.want("patterns", "big", HistoryKeeper.ALL_SESSIONS);
        keeper.want("patterns", "dax", HistoryKeeper.ALL_SESSIONS);
        pass(Duration.ofSeconds(10));
        for (int i = 0; i < 5; i++) assertTrue(keeper.step(false).isPresent());
        assertEquals(List.of("US1 year", "US2 year", "US3 year", "DE1 year", "DE2 year"), broker.take());
        // The same security again only after a moment.
        assertTrue(keeper.step(false).isEmpty());
        assertEquals(0, progress("big").deep());
        assertEquals(State.READY, progress("big").state());
        pass(Duration.ofMinutes(2));
        assertEquals(Optional.of(Duration.ofMillis(700)), keeper.step(false));
        work();
        assertEquals(List.of("US1 deep", "US2 deep", "US3 deep", "DE1 deep", "DE2 deep"), broker.take());
        assertEquals(3, progress("big").deep());
        assertTrue(history.stored("US1", HomeMarket.US).orElseThrow().bars().size() > 2_500);
    }

    @Test void eachTradingDayIsToppedUpOnce() {
        keeper.want("search", "big", 300);
        pass(Duration.ofSeconds(10));
        work();
        broker.take();

        // During the next session nobody looks, so nothing is asked.
        pass(Duration.ofHours(20));
        assertEquals(Instant.parse("2031-03-11T17:30:10Z"), now);
        assertEquals(0, work());

        // The American market has closed: one top-up each, then rest until the next trading day.
        pass(Duration.ofHours(3));
        assertEquals(3, work());
        assertEquals(List.of("US1 top-up", "US2 top-up", "US3 top-up"), broker.take());
        pass(Duration.ofHours(8));
        assertEquals(0, work());

        // From Friday's close over the weekend there is nothing new.
        now = Instant.parse("2031-03-14T21:00:00Z");
        tick += Duration.ofDays(3).toNanos();
        assertEquals(3, work());
        pass(Duration.ofDays(2));
        assertEquals(DayOfWeek.SUNDAY, now.atZone(ZoneOffset.UTC).getDayOfWeek());
        assertEquals(0, work());
    }

    @Test void theMarketOnScreenIsRefreshedWhileItTrades() {
        keeper.show("window", "big");
        work();
        broker.take();
        pass(Duration.ofHours(18));
        assertTrue(SessionTimes.open(HomeMarket.US, now));
        assertEquals(3, work());
        pass(Duration.ofMinutes(10));
        assertEquals(0, work());
        pass(Duration.ofMinutes(11));
        assertEquals(3, work());
        keeper.hide("window");
        pass(Duration.ofMinutes(30));
        assertEquals(0, work());
    }

    @Test void helpersOnlyFillAnEmptyMarketOnScreen() {
        keeper.want("search", "dax", 300);
        pass(Duration.ofSeconds(10));
        assertTrue(keeper.step(true).isEmpty());
        keeper.show("window", "big");
        assertEquals(Optional.of(Duration.ZERO), keeper.step(true));
        assertEquals(List.of("US1 year"), broker.take());
    }

    @Test void withoutAConnectionTheStoredStateStaysAndWorkGoesOnLater() {
        online = false;
        keeper.show("window", "big");
        assertEquals(0, work());
        assertEquals(new Progress("big", "BIG", State.OFFLINE, 3, 0, 0, 0, 0), progress("big"));
        online = true;
        assertEquals(3, work());
        assertEquals(State.READY, progress("big").state());
        // A day later without connection: everything is still there, only not up to date.
        online = false;
        pass(Duration.ofDays(1));
        assertEquals(0, work());
        assertEquals(new Progress("big", "BIG", State.OFFLINE, 3, 3, 0, 3, 0), progress("big"));
    }

    @Test void afterSeveralFailuresItWaitsLongerAndWakesWithTheConnection() {
        broker.failing.addAll(List.of("US1", "US2", "US3", "US4"));
        keeper.show("window", "big");
        keeper.show("other", "small");
        assertEquals(3, work(), "after three failures in a row it stops asking");
        assertEquals(State.WAITING, progress("big").state());
        pass(Duration.ofSeconds(5));
        assertEquals(0, work());
        broker.failing.clear();
        broker.take();
        pass(Duration.ofSeconds(6));
        assertEquals(1, work(), "the ones that failed have a rest of their own");
        pass(Duration.ofMinutes(5));
        assertEquals(3, work());
        assertEquals(State.READY, progress("big").state());

        broker.failing.addAll(List.of("US1", "US2", "US3", "US4"));
        pass(Duration.ofDays(1));
        assertEquals(3, work());
        assertEquals(State.WAITING, progress("big").state());
        broker.failing.clear();
        keeper.wake();
        assertEquals(1, work(), "the fourth one is tried at once");
    }

    @Test void anUnknownSecurityDoesNotHoldUpItsMarket() {
        broker.unknown.add("US2");
        keeper.show("window", "big");
        work();
        assertEquals(new Progress("big", "BIG", State.READY, 3, 2, 2, 2, 1), progress("big"));
        broker.take();
        pass(Duration.ofHours(2));
        work();
        assertFalse(broker.take().contains("US2 ?"), "it is not searched again every time");
    }

    @Test void itSaysWhichSecuritiesHaveChangedAndHow() {
        List<Update> updates = new ArrayList<>();
        List<Progress> steps = new ArrayList<>();
        keeper.listen(new HistoryKeeper.Listener() {
            @Override public void updated(Update update) { updates.add(update); }
            @Override public void progressed(Progress progress) { steps.add(progress); }
        });
        keeper.show("window", "big");
        keeper.want("search", "small", 300);
        pass(Duration.ofSeconds(10));
        work();
        Update first = updates.stream().filter(update -> update.groupId().equals("big")).findFirst().orElseThrow();
        assertEquals(Set.of("US1"), first.rewritten(), "the first message does not wait for the rest");
        assertEquals(Set.of("US1", "US2", "US3"), all(updates, "big", Update::rewritten));
        assertEquals(Set.of("US2", "US4"), all(updates, "small", Update::rewritten));
        assertEquals(List.of(0, 1, 2, 3), steps.stream().filter(step -> step.groupId().equals("big")).map(Progress::stored).distinct().toList());

        updates.clear();
        pass(Duration.ofDays(1));
        work();
        assertEquals(Set.of("US1", "US2", "US3"), all(updates, "big", Update::newDays));
        assertEquals(Set.of(), all(updates, "big", Update::rewritten));

        // Prices adjusted after a split: read completely, everything derived from the old ones is void.
        updates.clear();
        broker.factor = 0.5;
        pass(Duration.ofDays(1));
        work();
        assertEquals(Set.of("US1", "US2", "US3"), all(updates, "big", Update::rewritten));

        // A series another part of the application asked for counts as well.
        updates.clear();
        broker.factor = 1;
        pass(Duration.ofHours(18));
        keeper.hide("window");
        history.series("US4", "US4", HomeMarket.US, 30);
        keeper.step(false);
        assertEquals(Set.of("US4"), all(updates, "small", Update::all));

        // Read further back, for a chart over years: nothing new about the latest days.
        updates.clear();
        history.series("US4", "US4", HomeMarket.US, 1_000);
        keeper.step(false);
        assertEquals(Set.of("US4"), all(updates, "small", Update::earlier));
        assertEquals(Set.of(), all(updates, "small", Update::rewritten));
        assertEquals(Set.of("US4"), all(updates, "small", Update::all));
    }

    private static Set<String> all(List<Update> updates, String group, java.util.function.Function<Update, Set<String>> part) {
        Set<String> all = new HashSet<>();
        for (Update update : updates) if (update.groupId().equals(group)) all.addAll(part.apply(update));
        return all;
    }

    @Test void aChangedWatchlistIsNoticed() {
        keeper.show("window", "small");
        work();
        broker.take();
        groups.put("small", group("small", HomeMarket.US, "US4", "US5"));
        assertEquals(0, work());
        keeper.regroup();
        assertEquals(1, work());
        assertEquals(List.of("US5 year"), broker.take());
        assertEquals(2, progress("small").total());
    }

    @Test void whatOthersReadWhileTheMarketsAreLookedUpAnewIsToldAsWell() {
        keeper.want("lab", "big", 300);
        keeper.want("lab", "dax", 300);
        pass(Duration.ofSeconds(10));
        work();
        List<Update> told = new ArrayList<>();
        keeper.listen(new HistoryKeeper.Listener() {
            @Override public void updated(Update update) {
                told.add(update);
            }
        });

        // While the new member of one market is read, somebody asks for the earlier years of a share in another.
        groups.put("big", group("big", HomeMarket.US, "US1", "US2", "US3", "US5"));
        keeper.regroup();
        broker.meanwhile = () -> history.series("DE1", "DE1", HomeMarket.GERMANY, 2600);
        pass(Duration.ofSeconds(10));
        work();

        assertEquals(Set.of("US5"), told.stream().filter(update -> update.groupId().equals("big")).findFirst().orElseThrow().all());
        assertEquals(Set.of("DE1"), told.stream().filter(update -> update.groupId().equals("dax")).findFirst().orElseThrow().earlier());
    }

    @Test void anOldStateIsNeverToldAfterANewerOne() throws Exception {
        CountDownLatch heldUp = new CountDownLatch(1), goOn = new CountDownLatch(1);
        List<State> told = Collections.synchronizedList(new ArrayList<>());
        keeper.listen(new HistoryKeeper.Listener() {
            @Override public void progressed(Progress progress) {
                if (progress.current() != 1) return;
                heldUp.countDown();
                try {
                    goOn.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        keeper.listen(new HistoryKeeper.Listener() {
            @Override public void progressed(Progress progress) {
                told.add(progress.state());
            }
        });

        // One lane is held up while it says that one of two securities is there. Meanwhile the other lane finishes the market.
        keeper.show("window", "small");
        Thread slow = new Thread(() -> keeper.step(true));
        slow.start();
        assertTrue(heldUp.await(20, TimeUnit.SECONDS));
        work();
        goOn.countDown();
        slow.join(20_000);

        assertEquals(List.of("US2 year", "US4 year"), broker.take());
        assertEquals(State.READY, told.getLast(), "told: " + told);
        assertEquals(State.READY, progress("small").state());
    }

    @Test void itsOwnThreadsFillEverything() throws Exception {
        try (HistoryKeeper running = new HistoryKeeper(history, id -> Optional.ofNullable(groups.get(id)), () -> online, clock, Pace.immediate())) {
            running.want("search", "big", 300);
            running.want("search", "dax", 300);
            running.start();
            running.show("window", "small");
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (System.nanoTime() < deadline && !List.of("big", "small", "dax").stream()
                    .allMatch(id -> running.progress(id).map(progress -> progress.state() == State.READY).orElse(false))) Thread.sleep(10);
            assertEquals(6, store.saved.size());
            assertEquals(6, broker.asked.size(), "no security is read twice: " + broker.asked);
        }
    }

    @Test void theLastFinalDayKnowsHolidaysAndTheTimeAfterTheBell() {
        int year = LocalDate.now().getYear();
        LocalDate thanksgiving = LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(4, DayOfWeek.THURSDAY));
        assertEquals(thanksgiving.minusDays(1), SessionTimes.lastFinalDay(HomeMarket.US, thanksgiving.atTime(23, 0).toInstant(ZoneOffset.UTC)));
        assertEquals(thanksgiving, SessionTimes.lastFinalDay(HomeMarket.GERMANY, thanksgiving.atTime(17, 30).toInstant(ZoneOffset.UTC)));
        // Monday 16:00 in New York is 20:00 UTC; the day counts half an hour later.
        assertEquals(LocalDate.of(2031, 3, 7), SessionTimes.lastFinalDay(HomeMarket.US, Instant.parse("2031-03-10T20:29:00Z")));
        assertEquals(LocalDate.of(2031, 3, 10), SessionTimes.lastFinalDay(HomeMarket.US, Instant.parse("2031-03-10T20:31:00Z")));
        assertEquals(Instant.parse("2031-03-10T20:30:00Z"), SessionTimes.finalSince(HomeMarket.US, Instant.parse("2031-03-11T12:00:00Z")));
    }
}
