package com.aresstack.aitrader.application.research.history;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Daily bars are read completely once and topped up afterwards; invented security and prices. */
class CachedDailyHistoryTest {
    private static final String ISIN = "US0000000A11";

    /** A clock the test moves forward. */
    private static final class Ticking extends Clock {
        private Instant now = Instant.parse("2031-03-10T21:30:00Z");

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    /** A broker with one security: weekdays only, close = 100 + day number, scaled by a factor. */
    private static final class Broker implements CachedDailyHistory.Source {
        final List<LocalDate> requestedFrom = new ArrayList<>();
        int resolved;
        boolean known = true;
        boolean homeReachable = true;
        BigDecimal factor = BigDecimal.ONE;
        LocalDate lastSession = LocalDate.of(2031, 3, 10);
        Runnable whileReading = () -> { };

        @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
            resolved++;
            if (!known) return Optional.empty();
            Listing listing = homeReachable ? new Listing(new ListingId("i-a@NYSE"), "i-a", "NYSE", "NYSE", "USD", BigDecimal.ONE)
                    : new Listing(new ListingId("i-a@TGT"), "i-a", "TGT", "Tradegate", "EUR", BigDecimal.ONE);
            return Optional.of(new CachedDailyHistory.Target("i-a", "AAAT", "Alphatest Corp", "", listing, homeReachable));
        }

        @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
            requestedFrom.add(from);
            Runnable hook = whileReading;
            whileReading = () -> { };
            hook.run();
            List<DailyBar> bars = new ArrayList<>();
            for (LocalDate day = from; !day.isAfter(lastSession); day = day.plusDays(1)) {
                if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                BigDecimal close = BigDecimal.valueOf(100 + day.toEpochDay() % 50).multiply(factor);
                bars.add(new DailyBar(day, close, close, close, close, BigDecimal.valueOf(1_000_000)));
            }
            return bars;
        }
    }

    private static final class Memory implements CachedDailyHistory.Store {
        final Map<String, DailySeries> saved = new HashMap<>();

        @Override public Optional<DailySeries> load(String marketId, String isin) {
            return Optional.ofNullable(saved.get(marketId + isin));
        }

        @Override public void save(String marketId, DailySeries series) {
            saved.put(marketId + series.isin(), series);
        }
    }

    private final Ticking clock = new Ticking();
    private final Broker broker = new Broker();
    private final Memory store = new Memory();
    private boolean online = true;
    private final CachedDailyHistory history = new CachedDailyHistory(broker, store, () -> online, clock);

    @Test void readsCompletelyOnceThenReusesAndTopsUp() {
        DailySeries first = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(1, broker.requestedFrom.size());
        assertEquals(LocalDate.of(2031, 3, 10).minusDays(260 * 7 / 5 + 20), broker.requestedFrom.get(0));
        assertTrue(first.bars().size() >= 260, "a complete read covers the wanted sessions: " + first.bars().size());
        assertEquals(LocalDate.of(2031, 3, 10), first.last().orElseThrow().session());
        assertTrue(first.homeListing());

        // Within the reuse time the broker is not asked again.
        clock.now = clock.now.plus(Duration.ofMinutes(5));
        history.series(ISIN, "Alphatest", HomeMarket.US, 260);
        assertEquals(1, broker.requestedFrom.size());

        // The next day only the last days are read, and the instrument is not searched again.
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = LocalDate.of(2031, 3, 11);
        DailySeries next = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(2, broker.requestedFrom.size());
        assertEquals(LocalDate.of(2031, 3, 10).minusDays(CachedDailyHistory.OVERLAP_DAYS), broker.requestedFrom.get(1));
        assertEquals(1, broker.resolved);
        assertEquals(first.bars().size() + 1, next.bars().size());
        assertEquals(LocalDate.of(2031, 3, 11), next.last().orElseThrow().session());
        assertEquals(first.since(), next.since());
    }

    @Test void aNewStartContinuesFromTheStoredSeries() {
        history.series(ISIN, "Alphatest", HomeMarket.US, 260);
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = LocalDate.of(2031, 3, 11);
        CachedDailyHistory restarted = new CachedDailyHistory(broker, store, () -> true, clock);
        DailySeries series = restarted.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(1, broker.resolved, "the stored listing is used");
        assertEquals(LocalDate.of(2031, 3, 3), broker.requestedFrom.get(1));
        assertEquals(LocalDate.of(2031, 3, 11), series.last().orElseThrow().session());
    }

    @Test void adjustedPricesLeadToACompleteNewRead() {
        DailySeries before = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = LocalDate.of(2031, 3, 11);
        // A two-for-one split: the source now states every earlier price halved.
        broker.factor = new BigDecimal("0.5");
        DailySeries after = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(3, broker.requestedFrom.size(), "top-up, then the complete read");
        DailyBar old = before.bars().get(10);
        DailyBar adjusted = after.bars().stream().filter(bar -> bar.session().equals(old.session())).findFirst().orElseThrow();
        assertEquals(0, old.close().multiply(new BigDecimal("0.5")).compareTo(adjusted.close()));
    }

    @Test void theNewestStoredBarMayChangeWithoutANewRead() {
        history.series(ISIN, "Alphatest", HomeMarket.US, 260);
        DailySeries stored = store.saved.values().iterator().next();
        // The stored newest bar was taken during the session at another price.
        List<DailyBar> bars = new ArrayList<>(stored.bars());
        DailyBar last = bars.remove(bars.size() - 1);
        bars.add(new DailyBar(last.session(), last.open(), last.high(), last.low(), last.close().multiply(new BigDecimal("0.97")), last.volume()));
        store.saved.replaceAll((key, value) -> new DailySeries(value.isin(), value.instrumentId(), value.symbol(), value.name(), value.wkn(),
                value.listing(), value.homeListing(), value.since(), bars, value.checkedAt()));
        clock.now = clock.now.plus(Duration.ofHours(2));
        CachedDailyHistory restarted = new CachedDailyHistory(broker, store, () -> true, clock);
        DailySeries series = restarted.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(2, broker.requestedFrom.size(), "one top-up, no complete read");
        assertEquals(0, last.close().compareTo(series.last().orElseThrow().close()), "the closing price replaces the intraday one");
    }

    @Test void withoutConnectionTheStoredSeriesIsReturnedAsItIs() {
        online = false;
        assertTrue(history.series(ISIN, "Alphatest", HomeMarket.US, 260).isEmpty());
        assertEquals(0, broker.resolved);
        online = true;
        history.series(ISIN, "Alphatest", HomeMarket.US, 260);
        online = false;
        clock.now = clock.now.plus(Duration.ofDays(3));
        DailySeries stale = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(LocalDate.of(2031, 3, 10), stale.last().orElseThrow().session());
        assertEquals(1, broker.requestedFrom.size());
    }

    @Test void anUnknownSecurityIsNotSearchedAgainRightAway() {
        broker.known = false;
        assertTrue(history.series(ISIN, "Alphatest", HomeMarket.US, 260).isEmpty());
        assertTrue(history.series(ISIN, "Alphatest", HomeMarket.US, 260).isEmpty());
        assertEquals(1, broker.resolved);
        clock.now = clock.now.plus(Duration.ofHours(1));
        broker.known = true;
        assertTrue(history.series(ISIN, "Alphatest", HomeMarket.US, 260).isPresent());
    }

    @Test void aForeignStopgapListingIsReplacedOnceTheHomeListingIsBack() {
        broker.homeReachable = false;
        DailySeries stopgap = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertFalse(stopgap.homeListing());
        assertEquals("TGT", stopgap.listing().exchangeId());

        // Still not reachable: the stored series is topped up, nothing is read completely again.
        clock.now = clock.now.plus(Duration.ofHours(1));
        assertFalse(history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow().homeListing());
        assertEquals(2, broker.resolved);
        assertEquals(LocalDate.of(2031, 3, 3), broker.requestedFrom.get(1));

        // Reachable again, also after a restart: the series is read anew at the home venue.
        clock.now = clock.now.plus(Duration.ofHours(1));
        broker.homeReachable = true;
        CachedDailyHistory restarted = new CachedDailyHistory(broker, store, () -> true, clock);
        DailySeries home = restarted.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertTrue(home.homeListing());
        assertEquals("NYSE", home.listing().exchangeId());
        assertEquals(broker.requestedFrom.get(0), broker.requestedFrom.get(2), "a complete read at the new listing");
        // A home listing is kept: no further search.
        clock.now = clock.now.plus(Duration.ofHours(1));
        restarted.series(ISIN, "Alphatest", HomeMarket.US, 260);
        assertEquals(3, broker.resolved);
    }

    @Test void aLongerWishReadsCompletelyAgain() {
        history.series(ISIN, "Alphatest", HomeMarket.US, 30);
        clock.now = clock.now.plus(Duration.ofHours(1));
        DailySeries longer = history.series(ISIN, "Alphatest", HomeMarket.US, 260).orElseThrow();
        assertEquals(2, broker.requestedFrom.size());
        assertTrue(longer.bars().size() >= 260);
    }

    @Test void theHomeListingIsTheKnownVenueOrTheHomeCurrency() {
        Listing tradegate = new Listing(new ListingId("a@TGT"), "a", "TGT", "Tradegate", "EUR", BigDecimal.ONE);
        Listing xetra = new Listing(new ListingId("a@ETR"), "a", "ETR", "Xetra", "EUR", BigDecimal.ONE);
        Listing nasdaq = new Listing(new ListingId("a@Q1"), "a", "Q1", "Nasdaq Global Select", "USD", BigDecimal.ONE);
        Listing dollar = new Listing(new ListingId("a@Z9"), "a", "Z9", "Handelsplatz 9", "USD", BigDecimal.ONE);
        Listing nyse = new Listing(new ListingId("a@NYSE"), "a", "NYSE", "New York", "USD", BigDecimal.ONE);
        assertEquals(nyse, HomeMarket.US.choose(List.of(tradegate, dollar, nasdaq, nyse)).orElseThrow());
        assertEquals(nasdaq, HomeMarket.US.choose(List.of(tradegate, dollar, nasdaq)).orElseThrow());
        assertEquals(dollar, HomeMarket.US.choose(List.of(tradegate, dollar)).orElseThrow());
        assertTrue(HomeMarket.US.choose(List.of(tradegate, xetra)).isEmpty(), "a German venue is no home listing of an American share");
        assertEquals(xetra, HomeMarket.GERMANY.choose(List.of(tradegate, xetra, nyse)).orElseThrow());
    }

    @Test void aShortWishAfterAdjustedPricesKeepsTheLongSeries() {
        DailySeries first = history.series(ISIN, "Alphatest Corp", HomeMarket.US, 260).orElseThrow();
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = broker.lastSession.plusDays(1);
        broker.factor = new BigDecimal("0.5");

        DailySeries second = history.series(ISIN, "Alphatest Corp", HomeMarket.US, 30).orElseThrow();

        assertEquals(first.since(), second.since());
        assertEquals(first.since(), broker.requestedFrom.get(broker.requestedFrom.size() - 1));
        assertTrue(second.bars().size() >= first.bars().size());
    }

    @Test void aSecondRequestForTheSameSecurityWaitsInsteadOfReadingAgain() throws Exception {
        List<DailySeries> shortAnswer = new java.util.concurrent.CopyOnWriteArrayList<>();
        Thread[] other = new Thread[1];
        broker.whileReading = () -> {
            other[0] = new Thread(() -> shortAnswer.add(history.series(ISIN, "Alphatest Corp", HomeMarket.US, 30).orElseThrow()));
            other[0].start();
            try {
                other[0].join(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        DailySeries longAnswer = history.series(ISIN, "Alphatest Corp", HomeMarket.US, 260).orElseThrow();
        other[0].join(5000);

        assertEquals(1, broker.resolved);
        assertEquals(1, broker.requestedFrom.size());
        assertEquals(1, shortAnswer.size());
        assertEquals(longAnswer.since(), shortAnswer.get(0).since());
        assertEquals(longAnswer.since(), store.saved.get("us" + ISIN).since());
    }

    @Test void theCompleteSeriesStaysOnDiskAndIsReadWithoutTheSource() {
        history.series(ISIN, "Alphatest Corp", HomeMarket.US, CachedDailyHistory.KEPT_BARS);
        assertEquals(1, broker.requestedFrom.size());
        DailySeries stored = history.stored(ISIN, HomeMarket.US).orElseThrow();
        assertTrue(stored.bars().size() > 2_500, "ten years of trading days: " + stored.bars().size());
        assertTrue(history.stored(ISIN, HomeMarket.GERMANY).isEmpty());

        // A small wish is answered from memory with the newest bars, a large one completely.
        clock.now = clock.now.plus(Duration.ofMinutes(5));
        assertEquals(CachedDailyHistory.RECENT_BARS, history.series(ISIN, "", HomeMarket.US, 30).orElseThrow().bars().size());
        assertEquals(stored.bars().size(), history.series(ISIN, "", HomeMarket.US, 2_000).orElseThrow().bars().size());

        // Neither the time nor a missing connection keeps anyone from what is stored.
        online = false;
        clock.now = clock.now.plus(Duration.ofDays(30));
        assertEquals(stored, history.stored(ISIN, HomeMarket.US).orElseThrow());
        assertEquals(stored.bars().size(), history.series(ISIN, "", HomeMarket.US, 2_000).orElseThrow().bars().size());
        assertEquals(1, broker.requestedFrom.size());

        // A top-up keeps the years before.
        online = true;
        broker.lastSession = LocalDate.of(2031, 4, 9);
        history.series(ISIN, "", HomeMarket.US, 30);
        assertEquals(LocalDate.of(2031, 3, 3), broker.requestedFrom.get(1));
        assertTrue(history.stored(ISIN, HomeMarket.US).orElseThrow().bars().size() >= stored.bars().size());
        assertEquals(stored.since(), history.stored(ISIN, HomeMarket.US).orElseThrow().since());
    }

    @Test void aLostFileIsReadAgainInsteadOfReturningLess() {
        history.series(ISIN, "Alphatest Corp", HomeMarket.US, CachedDailyHistory.KEPT_BARS);
        store.saved.clear();
        assertTrue(history.series(ISIN, "", HomeMarket.US, 2_000).orElseThrow().bars().size() > 2_500);
        assertEquals(2, broker.requestedFrom.size());
        assertEquals(broker.requestedFrom.get(0), broker.requestedFrom.get(1));
    }

    @Test void everyAnswerOfTheSourceIsReportedWithWhatItChanged() {
        List<CachedDailyHistory.Change> changes = new ArrayList<>();
        history.onChecked((market, series, change) -> {
            assertEquals(HomeMarket.US, market);
            assertEquals(ISIN, series.isin());
            changes.add(change);
        });
        history.series(ISIN, "", HomeMarket.US, 30);
        history.series(ISIN, "", HomeMarket.US, 30);
        assertEquals(List.of(CachedDailyHistory.Change.REWRITTEN), changes, "an answer from memory is no news");
        clock.now = clock.now.plus(Duration.ofHours(1));
        history.series(ISIN, "", HomeMarket.US, 30);
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = LocalDate.of(2031, 3, 11);
        history.series(ISIN, "", HomeMarket.US, 30);
        // The newest day was taken during the session.
        store.saved.replaceAll((key, value) -> {
            List<DailyBar> bars = new ArrayList<>(value.bars());
            DailyBar last = bars.remove(bars.size() - 1);
            bars.add(new DailyBar(last.session(), last.open(), last.high(), last.low(), last.close().add(BigDecimal.ONE), last.volume()));
            return new DailySeries(value.isin(), value.instrumentId(), value.symbol(), value.name(), value.wkn(), value.listing(),
                    value.homeListing(), value.since(), bars, value.checkedAt());
        });
        clock.now = clock.now.plus(Duration.ofHours(1));
        history.series(ISIN, "", HomeMarket.US, 30);
        clock.now = clock.now.plus(Duration.ofHours(1));
        history.series(ISIN, "", HomeMarket.US, 260);
        assertEquals(List.of(CachedDailyHistory.Change.REWRITTEN, CachedDailyHistory.Change.NOTHING, CachedDailyHistory.Change.NEW_DAYS,
                CachedDailyHistory.Change.LAST_DAY, CachedDailyHistory.Change.REWRITTEN), changes);
    }
}
