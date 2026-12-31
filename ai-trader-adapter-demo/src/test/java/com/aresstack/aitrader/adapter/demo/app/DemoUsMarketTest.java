package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.SplitRepair;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invented American market: complete, repeatable, ten years deep, and with something to find on any day. */
class DemoUsMarketTest {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static DemoBroker at(String instant) {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse(instant), ZoneId.of("UTC"))));
        broker.connect();
        return broker;
    }

    private static Listing home(DemoUsCompanies.Share share) {
        Instrument instrument = share.company().instrument();
        return DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
    }

    private static List<Candle> days(DemoBroker broker, DemoUsCompanies.Share share, LocalDate from) {
        return candles(broker, home(share), from, AggregationPeriod.ONE_DAY);
    }

    /** With a frozen clock the demo answers from an earlier day on (see DemoAppMarket); the test wants none of those. */
    private static List<Candle> candles(DemoBroker broker, Listing listing, LocalDate from, AggregationPeriod period) {
        return broker.market().load(listing, new HistoryRequest(from, period)).candles().stream()
                .filter(candle -> !candle.time().atZone(NEW_YORK).toLocalDate().isBefore(from)).toList();
    }

    @Test void everyCompanyIsInventedUniqueAndFoundByNameTickerAndIsin() {
        DemoBroker broker = at("2026-12-30T17:00:00Z");
        assertEquals(60, DemoUsCompanies.shares().size());
        assertEquals(11, DemoUsCompanies.sectors().size());
        Set<String> isins = new HashSet<>(), ids = new HashSet<>(), names = new HashSet<>(), wkns = new HashSet<>();
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            assertTrue(isins.add(company.isin()) && ids.add(company.instrument().id()) && names.add(company.instrument().name())
                    && wkns.add(company.instrument().wkn()), company.instrument().name());
        }
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            Instrument instrument = share.company().instrument();
            assertTrue(instrument.isin().startsWith("XX") && Isin.valid(instrument.isin()), instrument.isin());
            assertTrue(instrument.id().startsWith("DEMO"));
            assertEquals("USD", instrument.currency());
            assertEquals(List.of(instrument.id()), broker.instrumentSearchPort().search(instrument.isin()).stream().map(Instrument::id).toList());
            assertTrue(broker.instrumentSearchPort().search(instrument.name()).contains(instrument));
            assertTrue(broker.instrumentSearchPort().search(instrument.symbol()).contains(instrument));
            assertEquals(instrument.exchangeIds().getFirst(), broker.listingPort().findListings(instrument).getFirst().exchangeId());
        }
        broker.shutdown();
    }

    @Test void everyIndexHasPricesToCompareWith() {
        DemoBroker broker = at("2026-12-30T17:00:00Z");
        LocalDate from = LocalDate.of(2026, 11, 2);
        Set<String> isins = new HashSet<>();
        for (DemoIndexes.Basket index : DemoIndexes.priced()) {
            Instrument instrument = index.instrument();
            assertTrue(instrument.isIndex() && isins.add(instrument.isin()), instrument.name());
            assertEquals(List.of(instrument.id()), broker.instrumentSearchPort().search(instrument.isin()).stream().map(Instrument::id).toList());
            Listing listing = broker.listingPort().findListings(instrument).getFirst();
            assertTrue(candles(broker, listing, from, AggregationPeriod.ONE_DAY).size() > 30, instrument.name());
        }
        assertEquals(2 + 4 + 9, isins.size());

        // An index of a line of business moves with its shares: its change is between the smallest and the greatest of theirs.
        DemoIndexes.Basket technology = DemoIndexes.priced().stream().filter(index -> index.instrument().name().equals("Demo US Technologie")).findFirst().orElseThrow();
        double sector = change(candles(broker, broker.listingPort().findListings(technology.instrument()).getFirst(), from, AggregationPeriod.ONE_DAY));
        List<Double> members = technology.companies().stream().map(company -> change(candles(broker,
                DemoMarket.listing(company.instrument(), company.instrument().exchangeIds().getFirst()), from, AggregationPeriod.ONE_DAY))).toList();
        assertTrue(members.size() > 2 && sector > members.stream().min(Double::compare).orElseThrow() && sector < members.stream().max(Double::compare).orElseThrow(),
                sector + " among " + members);
        broker.shutdown();
    }

    private static double change(List<Candle> candles) {
        return candles.getLast().close().doubleValue() / candles.getFirst().close().doubleValue() - 1;
    }

    @Test void tenYearsOfDailyBarsThatNeverChangeAfterwards() {
        DemoBroker earlier = at("2026-09-04T21:00:00Z");
        DemoBroker later = at("2026-12-30T21:30:00Z");
        for (DemoUsCompanies.Share share : List.of(DemoUsCompanies.shares().get(3), DemoUsCompanies.shares().get(41))) {
            List<Candle> then = days(earlier, share, LocalDate.of(2016, 9, 1));
            List<Candle> now = days(later, share, LocalDate.of(2016, 9, 1));
            assertTrue(then.size() > 2_500, "ten years: " + then.size());
            assertEquals(then, now.subList(0, then.size()), "a day keeps its prices for good");
            for (Candle day : now) {
                assertTrue(day.high().compareTo(day.open().max(day.close())) >= 0 && day.low().compareTo(day.open().min(day.close())) <= 0);
                assertTrue(day.low().signum() > 0 && day.volume().signum() > 0);
                assertTrue(DemoUsPrices.tradingDay(day.time().atZone(NEW_YORK).toLocalDate()));
            }
            assertEquals(share.company().open(), now.getLast().close().toPlainString(), "the price the company was given");
        }
        earlier.shutdown();
        later.shutdown();
    }

    /** The market has its crashes, and whoever stores its days must not take one for a split. */
    @Test void noCrashLooksLikeASplit() {
        DemoBroker broker = at("2026-12-30T21:30:00Z");
        double worst = 0;
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            List<DailyBar> bars = days(broker, share, LocalDate.of(2016, 9, 1)).stream().map(day -> new DailyBar(day.time().atZone(NEW_YORK).toLocalDate(),
                    day.open(), day.high(), day.low(), day.close(), day.volume())).toList();
            assertEquals(List.of(), SplitRepair.of(bars, LocalDate.MAX).splits(), share.company().instrument().name());
            for (int i = 1; i < bars.size(); i++) worst = Math.min(worst, bars.get(i).close().doubleValue() / bars.get(i - 1).close().doubleValue() - 1);
        }
        assertTrue(worst < -0.15, "the worst day lost " + worst);
        broker.shutdown();
    }

    @Test void theMarketKeepsNewYorksHours() {
        DemoUsCompanies.Share share = DemoUsCompanies.shares().getFirst();
        DemoBroker before = at("2026-12-29T13:00:00Z");
        MarketDataSnapshot early = before.market().load(home(share));
        assertEquals(Instant.parse("2026-12-28T21:00:00Z"), early.last().orElseThrow().time(), "before the bell the last close is the price");
        assertEquals(days(before, share, LocalDate.of(2026, 12, 1)).getLast().close(), early.last().get().price());
        before.shutdown();

        DemoBroker during = at("2026-12-29T17:00:00Z");
        MarketDataSnapshot noon = during.market().load(home(share));
        assertEquals(Instant.parse("2026-12-29T17:00:00Z"), noon.last().orElseThrow().time());
        Candle running = days(during, share, LocalDate.of(2026, 12, 1)).getLast();
        assertEquals(Instant.parse("2026-12-29T14:30:00Z"), running.time());
        assertEquals(running.close(), noon.last().get().price());
        List<Candle> minutes = candles(during, home(share), LocalDate.of(2026, 12, 29), AggregationPeriod.FIVE_MINUTES);
        assertEquals(31, minutes.size(), "from the bell until now");
        during.shutdown();

        DemoBroker after = at("2026-12-29T23:00:00Z");
        Candle whole = days(after, share, LocalDate.of(2026, 12, 1)).getLast();
        assertTrue(running.volume().compareTo(whole.volume()) < 0, "the pieces of the day add up");
        List<Candle> all = candles(after, home(share), LocalDate.of(2026, 12, 29), AggregationPeriod.FIVE_MINUTES);
        assertEquals(78, all.size());
        assertEquals(whole.close(), all.getLast().close());
        assertTrue(all.stream().allMatch(candle -> candle.high().compareTo(whole.high()) <= 0 && candle.low().compareTo(whole.low()) >= 0),
                "no minute leaves the range of its day");
        assertEquals(0, all.stream().map(Candle::high).max(java.math.BigDecimal::compareTo).orElseThrow().compareTo(whole.high()));
        assertEquals(whole.volume().doubleValue(), all.stream().mapToDouble(candle -> candle.volume().doubleValue()).sum(), 60);
        after.shutdown();
        assertFalse(DemoUsPrices.tradingDay(LocalDate.of(2026, 12, 25)));
        assertFalse(DemoUsPrices.tradingDay(LocalDate.of(2018, 7, 4)));
    }

    @Test void theIndexIsTheSumOfItsMembersAndComesWithOthersForLinesOfBusiness() {
        DemoBroker broker = at("2026-12-29T17:00:00Z");
        var catalog = broker.indexCatalogPort().collectCatalog(null);
        IndexComposition members = broker.indexMembersPort().collectMembers(catalog.byIsin(DemoIndexes.US_ISIN).orElseThrow());
        assertEquals(60, members.members().size());
        // As in the real catalogue not every line of business has one, and what an index says of itself is one the overview knows.
        Set<String> lines = new HashSet<>();
        for (var index : catalog.indexes()) {
            if (!index.regions().contains("USA") || index.sectors().isEmpty()) continue;
            index.sectors().forEach(line -> assertTrue(BranchGuide.bundled().named(line).isPresent() && lines.add(line), line));
            assertTrue(broker.indexMembersPort().collectMembers(index).members().size() >= 2, index.name());
        }
        assertTrue(lines.contains("Lebensmittel und Getränke") && !lines.contains("Halbleiter"), lines.toString());

        Listing listing = broker.listingPort().findListings(DemoIndexes.US_INSTRUMENT).getFirst();
        List<Candle> tenYears = candles(broker, listing, LocalDate.of(2016, 12, 29), AggregationPeriod.ONE_DAY);
        List<Candle> month = candles(broker, listing, LocalDate.of(2026, 12, 1), AggregationPeriod.ONE_DAY);
        assertTrue(tenYears.size() > 2_500);
        assertEquals(tenYears.subList(tenYears.size() - month.size(), tenYears.size()), month);
        double level = 0;
        DemoIndexes.Basket basket = DemoIndexes.basket(DemoIndexes.US_ISIN).orElseThrow();
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            level += basket.pointsPerPrice(share.company()).doubleValue() * broker.market().load(home(share)).last().orElseThrow().price().doubleValue();
        }
        MarketDataSnapshot quote = broker.market().load(listing);
        assertEquals(level, quote.last().orElseThrow().price().doubleValue(), 0.02);
        assertEquals(month.getLast().close(), quote.last().get().price());
        assertEquals(month.get(month.size() - 2).close(), quote.previousClose().orElseThrow());
        broker.shutdown();
    }

    @Test void companyFiguresMoveWithThePrice() {
        DemoBroker broker = at("2026-12-30T21:30:00Z");
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            var figures = broker.securityInfoPort().collectFundamentals(share.company().isin());
            assertTrue(figures.available());
            assertEquals(share.company().sector(), figures.profile().sector());
            boolean paysDividend = share.yield() > 0;
            assertEquals(paysDividend, !figures.dividends().isEmpty(), share.company().instrument().name());
        }
        assertFalse(broker.securityInfoPort().collectFundamentals("US0378331005").available());
        broker.shutdown();
    }

    /** The conditions of the ready searches in short, on every trading day of a year and a half. */
    @Test void onAlmostAnyDaySomeShareIsFallenOversoldBusyLowOrHigh() {
        LocalDate from = LocalDate.of(2025, 1, 2), to = LocalDate.of(2027, 6, 30);
        int fallen = 0, busy = 0, low = 0, high = 0, reporting = 0, days = 0;
        List<List<DemoMarket.Course.Day>> market = DemoUsCompanies.shares().stream().map(share -> DemoUsPrices.course(share).days(from, to)).toList();
        for (int t = 252; t < market.getFirst().size(); t++) {
            days++;
            boolean isFallen = false, isBusy = false, isLow = false, isHigh = false;
            for (List<DemoMarket.Course.Day> share : market) {
                DemoMarket.Course.Day day = share.get(t);
                isFallen |= day.close() / share.get(t - 1).close() <= 0.96;
                double volume = 0, lowest = Double.MAX_VALUE, highest = 0, recent = 0;
                for (int i = t - 251; i <= t; i++) {
                    lowest = Math.min(lowest, share.get(i).low());
                    highest = Math.max(highest, share.get(i).high());
                    if (i >= t - 63 && i < t) volume += share.get(i).volume() / 63d;
                    if (i > t - 3) recent = Math.max(recent, share.get(i).high());
                }
                isBusy |= day.volume() >= 2.5 * volume;
                isLow |= day.close() <= lowest * 1.05;
                isHigh |= recent >= highest;
            }
            LocalDate today = market.getFirst().get(t).day();
            if (DemoUsCompanies.shares().stream().anyMatch(share -> !DemoUsPrices.reports(share, today, today.plusDays(6)).isEmpty())) reporting++;
            if (isFallen) fallen++;
            if (isBusy) busy++;
            if (isLow) low++;
            if (isHigh) high++;
        }
        assertEquals(days, reporting);
        String found = days + " days: fallen " + fallen + ", busy " + busy + ", low " + low + ", high " + high;
        assertTrue(fallen > 0.97 * days && busy > 0.97 * days && low > 0.9 * days && high > 0.9 * days, found);
    }
}
