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
        /** The exchange in Germany the security trades on; null for one from New York. */
        String venue;
        BigDecimal factor = BigDecimal.ONE;
        LocalDate lastSession = LocalDate.of(2031, 3, 10);
        /** First day in new shares, four for one; the source goes on stating the days before in old ones. */
        LocalDate split = LocalDate.MAX;
        /** From this day on the price is a quarter as well, but nobody has got more shares. */
        LocalDate crash = LocalDate.MAX;
        /** Whether the running quote is to be had, which gives the close before in the shares of the day. */
        boolean quoted;
        int quotesAsked;
        double rush = 1;
        Runnable whileReading = () -> { };

        @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
            resolved++;
            if (!known) return Optional.empty();
            if (venue != null) {
                Listing german = new Listing(new ListingId("i-a@" + venue), "i-a", venue, venue, "EUR", BigDecimal.ONE);
                return Optional.of(new CachedDailyHistory.Target("i-a", "", "Alphatest AG", "", german, true));
            }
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
                boolean newShares = !day.isBefore(split);
                BigDecimal close = close(day, newShares || !day.isBefore(crash));
                bars.add(new DailyBar(day, close, close, close, close, BigDecimal.valueOf(newShares ? 4_000_000 * rush : 1_000_000)));
            }
            return bars;
        }

        private BigDecimal close(LocalDate day, boolean quarter) {
            BigDecimal close = BigDecimal.valueOf(100 + day.toEpochDay() % 50).multiply(factor);
            return quarter ? close.divide(BigDecimal.valueOf(4)) : close;
        }

        @Override public Optional<BigDecimal> previousClose(CachedDailyHistory.Target target, LocalDate day, HomeMarket market) {
            quotesAsked++;
            return quoted ? Optional.of(close(day.minusDays(1), !day.isBefore(split))) : Optional.empty();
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

    @Test void aSeriesFromFrankfurtMovesToXetraOnce() {
        broker.venue = "FRA";
        assertEquals("FRA", history.series(ISIN, "Alphatest", HomeMarket.GERMANY, 260).orElseThrow().listing().exchangeId());

        // Not traded on Xetra: looked for once after a start, not with every new day.
        clock.now = clock.now.plus(Duration.ofHours(1));
        CachedDailyHistory second = new CachedDailyHistory(broker, store, () -> true, clock);
        for (int hour = 0; hour < 3; hour++) {
            second.series(ISIN, "Alphatest", HomeMarket.GERMANY, 260);
            clock.now = clock.now.plus(Duration.ofHours(1));
        }
        assertEquals(2, broker.resolved);
        assertEquals(LocalDate.of(2031, 3, 3), broker.requestedFrom.getLast(), "only the last days");

        broker.venue = "XTR";
        CachedDailyHistory third = new CachedDailyHistory(broker, store, () -> true, clock);
        DailySeries series = third.series(ISIN, "Alphatest", HomeMarket.GERMANY, 260).orElseThrow();
        assertEquals("XTR", series.listing().exchangeId());
        assertTrue(series.homeListing());
        assertEquals(broker.requestedFrom.getFirst(), broker.requestedFrom.getLast(), "all days are read at Xetra");
        clock.now = clock.now.plus(Duration.ofHours(1));
        new CachedDailyHistory(broker, store, () -> true, clock).series(ISIN, "Alphatest", HomeMarket.GERMANY, 260);
        assertEquals(3, broker.resolved, "Xetra is the main venue, nobody looks for a better one");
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
                CachedDailyHistory.Change.LAST_DAY, CachedDailyHistory.Change.EARLIER_DAYS), changes);
        // Further back, and a new day as well: now even the latest days look different.
        clock.now = clock.now.plus(Duration.ofDays(1));
        broker.lastSession = LocalDate.of(2031, 3, 12);
        history.series(ISIN, "", HomeMarket.US, 1_000);
        assertEquals(CachedDailyHistory.Change.REWRITTEN, changes.getLast());
    }

    /** The largest loss from one close to the next. */
    private static double worst(DailySeries series) {
        double worst = 0;
        for (int i = 1; i < series.bars().size(); i++) {
            worst = Math.min(worst, series.bars().get(i).close().doubleValue() / series.bars().get(i - 1).close().doubleValue() - 1);
        }
        return worst;
    }

    @Test void aSplitTheSourceDoesNotKnowIsWorkedInOnceTheDayIsOver() {
        List<CachedDailyHistory.Change> changes = new ArrayList<>();
        history.onChecked((market, series, change) -> changes.add(change));
        broker.split = LocalDate.of(2031, 3, 11);
        double usual = worst(history.series(ISIN, "", HomeMarket.US, 260).orElseThrow());
        assertEquals(-49 / 149.0, usual, 1e-9);

        // During the first day in new shares nobody can tell it from a crash.
        clock.now = Instant.parse("2031-03-11T15:00:00Z");
        broker.lastSession = LocalDate.of(2031, 3, 11);
        assertTrue(worst(history.series(ISIN, "", HomeMarket.US, 260).orElseThrow()) < -0.7);
        // In the evening the days before are given in new shares, and everybody hears that the series is a new one.
        clock.now = Instant.parse("2031-03-11T21:30:00Z");
        DailySeries evening = history.series(ISIN, "", HomeMarket.US, 260).orElseThrow();
        assertEquals(usual, worst(evening), 1e-6);
        assertEquals(0, evening.bars().get(evening.bars().size() - 2).volume().compareTo(BigDecimal.valueOf(4_000_000)));
        assertEquals(3, broker.requestedFrom.size(), "topped up twice, not read completely");

        // The next days the source still states the days before in old shares; that is no reason to read ten years again.
        clock.now = Instant.parse("2031-03-13T21:30:00Z");
        broker.lastSession = LocalDate.of(2031, 3, 13);
        DailySeries later = history.series(ISIN, "", HomeMarket.US, 260).orElseThrow();
        assertEquals(4, broker.requestedFrom.size());
        assertEquals(evening.bars().size() + 2, later.bars().size());
        assertEquals(usual, worst(later), 1e-6);
        assertEquals(List.of(CachedDailyHistory.Change.REWRITTEN, CachedDailyHistory.Change.NEW_DAYS, CachedDailyHistory.Change.REWRITTEN,
                CachedDailyHistory.Change.NEW_DAYS), changes);
    }

    @Test void aQuoteTellsASplitFromACrashOnItsFirstMorning() {
        double usual = -49 / 149.0;
        history.series(ISIN, "", HomeMarket.US, 260);
        broker.split = LocalDate.of(2031, 3, 11);
        broker.quoted = true;
        // Traded far more than the split explains: by its prices alone the day would stay a crash for good.
        broker.rush = 9;
        for (String at : List.of("2031-03-11T15:00:00Z", "2031-03-11T17:00:00Z", "2031-03-11T21:30:00Z", "2031-03-13T21:30:00Z")) {
            clock.now = Instant.parse(at);
            broker.lastSession = clock.now.atZone(HomeMarket.US.zone()).toLocalDate();
            assertEquals(usual, worst(history.series(ISIN, "", HomeMarket.US, 260).orElseThrow()), 1e-6, at);
        }
        assertEquals(5, broker.requestedFrom.size(), "never read completely again");
        assertEquals(1, broker.quotesAsked, "only the jump itself is worth a question");
    }

    @Test void aCrashTheQuoteConfirmsStaysACrash() {
        history.series(ISIN, "", HomeMarket.US, 260);
        broker.crash = LocalDate.of(2031, 3, 11);
        broker.quoted = true;
        clock.now = Instant.parse("2031-03-11T15:00:00Z");
        broker.lastSession = broker.crash;
        assertTrue(worst(history.series(ISIN, "", HomeMarket.US, 260).orElseThrow()) < -0.7);
        assertEquals(1, broker.quotesAsked);
    }

    @Test void aSplitInACompleteReadIsWorkedInToo() {
        broker.split = LocalDate.of(2030, 11, 5);
        DailySeries series = history.series(ISIN, "", HomeMarket.US, 260).orElseThrow();
        assertEquals(-49 / 149.0, worst(series), 1e-6);
        assertEquals(series, store.saved.get("us" + ISIN));
    }

    @Test void aSeriesStoredWithASplitIsRepairedAtTheNextTopUp() {
        broker.split = LocalDate.of(2030, 11, 5);
        history.series(ISIN, "", HomeMarket.US, 260);
        DailySeries repaired = store.saved.get("us" + ISIN);
        // As it was stored before the application knew splits.
        store.saved.replaceAll((key, value) -> new DailySeries(value.isin(), value.instrumentId(), value.symbol(), value.name(), value.wkn(),
                value.listing(), value.homeListing(), value.since(), broker.bars(null, value.since(), HomeMarket.US), value.checkedAt()));
        assertTrue(worst(store.saved.get("us" + ISIN)) < -0.7);
        clock.now = clock.now.plus(Duration.ofHours(1));
        List<CachedDailyHistory.Change> changes = new ArrayList<>();
        CachedDailyHistory restarted = new CachedDailyHistory(broker, store, () -> true, clock);
        restarted.onChecked((market, series, change) -> changes.add(change));
        assertEquals(repaired.bars(), restarted.series(ISIN, "", HomeMarket.US, 260).orElseThrow().bars());
        assertEquals(repaired.bars(), store.saved.get("us" + ISIN).bars());
        assertEquals(List.of(CachedDailyHistory.Change.REWRITTEN), changes);
    }
}
