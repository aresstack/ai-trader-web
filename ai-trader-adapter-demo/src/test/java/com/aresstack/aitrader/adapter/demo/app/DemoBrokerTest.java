package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The application-wide demo sources: complete, consistent with each other, repeatable, and offline. */
class DemoBrokerTest {
    private static DemoBroker connected() {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()));
        broker.connect();
        return broker;
    }

    private static Listing xetra(Instrument instrument) {
        return DemoMarket.listing(instrument, "XETRA");
    }

    @Test void nothingAnswersBeforeTheSessionIsConnectedAndEverythingAfterwards() {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()));
        assertFalse(broker.isConnected());
        assertThrows(IllegalStateException.class, () -> broker.instrumentSearchPort().search("Demo"));
        broker.connect();
        assertTrue(broker.isConnected());
        assertFalse(broker.instrumentSearchPort().search("Demo").isEmpty());
        assertFalse(broker.accountDataPort().accounts().isEmpty());
        broker.shutdown();
    }

    @Test void companiesCarryWellFormedInventedIsinsAndAreFoundByThem() {
        DemoBroker broker = connected();
        Set<String> isins = new HashSet<>();
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            assertTrue(company.isin().startsWith("XX"), "an unassigned country code marks the ISIN as invented");
            assertTrue(Isin.valid(company.isin()), company.isin());
            assertTrue(isins.add(company.isin()));
            List<Instrument> byIsin = broker.instrumentSearchPort().search(company.isin());
            assertEquals(List.of(company.instrument().id()), byIsin.stream().map(Instrument::id).toList());
            assertEquals(company.isin(), broker.instrumentSearchPort().resolve(company.instrument().id()).orElseThrow().isin());
            assertFalse(broker.listingPort().findListings(byIsin.getFirst()).isEmpty());
        }
        // A stored watchlist knows an instrument only by id and name.
        assertFalse(broker.listingPort().findListings(new Instrument("DEMO-B", "Demo Technologie AG", "", "EUR")).isEmpty());
        broker.shutdown();
    }

    @Test void inventedFundsAreFoundByNameAndIsinAndCarryMasterDataForThemselvesOnly() {
        DemoBroker broker = connected();
        List<Instrument> world = broker.instrumentSearchPort().search("MSCI World");
        assertEquals(5, world.size());
        assertTrue(world.stream().allMatch(fund -> fund.name().matches("(Demo|Muster) .*UCITS.*")));
        for (DemoEtfs.Fund fund : DemoEtfs.all()) {
            String isin = fund.instrument().isin();
            assertTrue(isin.startsWith("XX") && Isin.valid(isin), isin);
            assertEquals(List.of(fund.instrument().id()), broker.instrumentSearchPort().search(isin).stream().map(Instrument::id).toList());
            assertFalse(broker.listingPort().findListings(fund.instrument()).isEmpty());
        }
        var port = DemoEtfs.masterData(TradingFixtures.clock());
        String known = DemoEtfs.all().getFirst().instrument().isin();
        var batch = port.read(List.of(known, "DE0000000001"));
        assertEquals(java.util.Set.of(known), batch.facts().keySet());
    }

    @Test void quotesCarryTheDayFiguresAndEveryCompanyHasItsOwnPriceLevel() {
        DemoBroker broker = connected();
        Set<String> prices = new HashSet<>();
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            MarketDataSnapshot quote = broker.marketDataPort().load(xetra(company.instrument()));
            assertTrue(quote.last().isPresent() && quote.bid().isPresent() && quote.ask().isPresent());
            assertTrue(quote.previousClose().isPresent() && quote.open().isPresent() && quote.high().isPresent() && quote.low().isPresent());
            assertTrue(quote.bid().get().price().compareTo(quote.ask().get().price()) < 0);
            assertTrue(quote.last().get().price().doubleValue() > 5, company.instrument().name() + " is a share, not a penny product");
            prices.add(quote.last().get().price().toPlainString());
        }
        assertTrue(prices.size() >= DemoCompanies.all().size() - 1);
        int days = broker.historicalDataPort().load(xetra(DemoCompanies.all().get(4).instrument()),
                new HistoryRequest(LocalDate.of(2025, 1, 1), AggregationPeriod.ONE_DAY)).candles().size();
        assertTrue(days > 250, "more than a year of daily candles, got " + days);
        // The fixture clock is frozen in the past; a chart still asks from the real date.
        assertFalse(broker.historicalDataPort().load(xetra(DemoMarket.UNDERLYING), HistoryRequest.recentDays(30, AggregationPeriod.ONE_DAY))
                .candles().isEmpty(), "a frozen clock must not leave the chart empty");
        assertFalse(broker.historicalDataPort().load(xetra(DemoMarket.UNDERLYING), HistoryRequest.recentDays(2, AggregationPeriod.FIVE_MINUTES))
                .candles().isEmpty());
        broker.shutdown();
    }

    @Test void theSameClockGivesTheSameNumbers() {
        DemoBroker first = connected();
        DemoBroker second = connected();
        Listing listing = xetra(DemoCompanies.all().get(3).instrument());
        assertEquals(first.marketDataPort().load(listing), second.marketDataPort().load(listing));
        assertEquals(first.newsPort().loadNews(), second.newsPort().loadNews());
        assertEquals(first.securityInfoPort().collectFundamentals(DemoCompanies.all().get(3).isin()),
                second.securityInfoPort().collectFundamentals(DemoCompanies.all().get(3).isin()));
        first.shutdown();
        second.shutdown();
    }

    @Test void chartAndTradingDeskReadOneMarket() {
        DemoBroker broker = connected();
        broker.supply().market().quote(TradingFixtures.PRODUCT_LISTING, "2.50", "2.52");
        assertEquals("2.50", broker.marketDataPort().load(TradingFixtures.PRODUCT_LISTING).bid().orElseThrow().price().toPlainString());
        assertEquals(0, broker.tradingData().quote(TradingFixtures.PRODUCT_LISTING).bid().value().compareTo(new java.math.BigDecimal("2.50")));
        AccountPortfolio portfolio = broker.accountDataPort().portfolio(TradingFixtures.ACCOUNT);
        assertFalse(portfolio.positions().isEmpty(), "the depot window shows the position the desk plans with");
        assertTrue(broker.tradingData().account().positionsKnown());
        broker.shutdown();
    }

    @Test void orderBookAndSingleTradesFollowTheQuote() {
        DemoBroker broker = connected();
        Listing listing = xetra(DemoMarket.UNDERLYING);
        AtomicReference<MarketDepthUpdate> depth = new AtomicReference<>();
        broker.marketDataPort().subscribeDepth(listing, 5, depth::set, error -> { });
        MarketDepthUpdate.Snapshot book = assertInstanceOf(MarketDepthUpdate.Snapshot.class, depth.get());
        MarketDataSnapshot quote = broker.marketDataPort().load(listing);
        assertEquals(5, book.bids().size());
        assertEquals(5, book.asks().size());
        assertEquals(quote.bid().orElseThrow().price(), book.bids().getFirst().price().orElseThrow());
        assertEquals(quote.ask().orElseThrow().price(), book.asks().getFirst().price().orElseThrow());
        AtomicReference<MarketDepthUpdate> quiet = new AtomicReference<>();
        broker.marketDataPort().subscribeDepth(DemoMarket.listing(DemoMarket.UNDERLYING, DemoMarket.QUIET_VENUE), 5, quiet::set, error -> { });
        assertInstanceOf(MarketDepthUpdate.NotProvided.class, quiet.get(), "one venue shows how a missing book is reported");

        AtomicReference<TickHistorySnapshot> trades = new AtomicReference<>();
        broker.tickHistoryPort().subscribe(listing, new TickHistoryRequest(TradingFixtures.NOW.minus(Duration.ofHours(1)), 30), trades::set,
                error -> { });
        assertEquals(30, trades.get().ticks().size(), "the request's limit holds");
        for (int i = 1; i < trades.get().ticks().size(); i++) {
            assertTrue(trades.get().ticks().get(i - 1).time().isBefore(trades.get().ticks().get(i).time()), "oldest trade first");
        }
        assertFalse(trades.get().ticks().getLast().time().isAfter(TradingFixtures.NOW));
        assertEquals(4, broker.market().openStreams() - broker.supply().market().openStreams() + 1, "two books, one trade list");
        broker.shutdown();
    }

    @Test void newsAreMarkedAsSimulatedNewestFirstAndReadable() {
        DemoBroker broker = connected();
        List<NewsHeadline> news = broker.newsPort().loadNews();
        assertTrue(news.size() >= 10);
        for (int i = 0; i < news.size(); i++) {
            NewsHeadline headline = news.get(i);
            assertTrue(headline.headline().startsWith("Simulierte Meldung"), headline.headline());
            assertFalse(headline.time().isAfter(TradingFixtures.NOW));
            if (i > 0) assertFalse(headline.time().isAfter(news.get(i - 1).time()));
            assertTrue(broker.newsArticlePort().loadBody(headline.id()).contains("frei erfunden"), headline.id());
        }
        assertTrue(news.stream().anyMatch(headline -> headline.mentions("DEMO-A") || headline.mentions("DEMO-B")));
        assertFalse(broker.newsPort().loadNews(java.time.Instant.now().minus(Duration.ofDays(3))).isEmpty(),
                "the last three days, counted from the real time, are the demo's last three days");
        broker.shutdown();
    }

    /** Whoever tries the program without a login sees every kind of rating, and the reason behind each. */
    @Test void everyRatingHasAReasonAndMostHousesARecord() {
        DemoBroker broker = connected();
        java.util.Set<com.aresstack.aitrader.domain.Trend> verdicts = new java.util.HashSet<>(), targets = new java.util.HashSet<>();
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            AnalystOpinions opinions = broker.securityInfoPort().collectAnalysts(company.isin());
            for (var rating : opinions.ratings()) {
                verdicts.add(rating.ratingTrend());
                targets.add(rating.targetTrend());
                assertTrue(rating.note().contains(company.instrument().name()), rating.note());
                var report = broker.securityInfoPort().collectReport(company.isin(), rating);
                assertTrue(report.of(rating) && report.text().endsWith("frei erfunden.") && !report.disclosure().isEmpty(), rating.note());
                assertEquals(5, report.house().others().size());
                assertTrue(report.house().others().stream().allMatch(other -> DemoCompanies.byIsin(other.code()).isPresent() && !other.code().equals(company.isin())),
                        "a click on another call opens another invented share");
            }
        }
        assertTrue(verdicts.containsAll(List.of(com.aresstack.aitrader.domain.Trend.UP, com.aresstack.aitrader.domain.Trend.DOWN, com.aresstack.aitrader.domain.Trend.SAME,
                com.aresstack.aitrader.domain.Trend.NEW)), verdicts.toString());
        assertTrue(targets.containsAll(List.of(com.aresstack.aitrader.domain.Trend.UP, com.aresstack.aitrader.domain.Trend.DOWN, com.aresstack.aitrader.domain.Trend.SAME)),
                targets.toString());
        DemoCompanies.Company company = DemoCompanies.all().getFirst();
        var houses = broker.securityInfoPort().compareHouses(company.isin(), broker.securityInfoPort().collectAnalysts(company.isin()).ratings().getFirst());
        assertEquals(7, houses.houses().size(), "one of the eight is not counted, as it happens");
        assertFalse(houses.explanation().isEmpty());
        broker.shutdown();
    }

    @Test void companyFiguresAndAnalystsExistForDemoCompaniesOnly() {
        DemoBroker broker = connected();
        DemoCompanies.Company company = DemoCompanies.byInstrumentId("DEMO-A").orElseThrow();
        SecurityFundamentals fundamentals = broker.securityInfoPort().collectFundamentals(company.isin());
        assertTrue(fundamentals.available());
        assertTrue(fundamentals.profile().description().contains("frei erfunden"));
        assertTrue(fundamentals.labels().containsAll(List.of("Umsatz", "Ergebnis je Aktie", "KGV", "Dividendenrendite")));
        assertEquals(7, fundamentals.periods().size(), "five reported years, the running one and the next");
        assertEquals(5, fundamentals.dividends().size());
        assertTrue(fundamentals.sections().stream().map(com.aresstack.aitrader.domain.InfoSection::title).toList().containsAll(SecurityFundamentals.OWN_SECTIONS),
                "owners, people, holdings and how the estimates moved");
        AnalystOpinions analysts = broker.securityInfoPort().collectAnalysts(company.isin());
        assertTrue(analysts.available());
        assertEquals(8, analysts.ratings().size());
        assertEquals(analysts.derived().orElseThrow().averageTarget(), analysts.provider().orElseThrow().averageTarget());

        SecurityFundamentals unknown = broker.securityInfoPort().collectFundamentals("DE0007164600");
        assertFalse(unknown.available(), "a real security is never filled with invented figures");
        assertTrue(unknown.figures().isEmpty());
        assertFalse(broker.securityInfoPort().collectAnalysts("DE0007164600").available());
        broker.shutdown();
    }

    @Test void finderHitsAreInstrumentsTheSearchKnows() {
        DemoBroker broker = connected();
        for (FinderKind kind : FinderKind.values()) {
            FinderForm form = broker.derivativeFinderPort().form(kind, "");
            assertTrue(form.underlyingField().isPresent());
            FinderResultPage all = broker.derivativeFinderPort().search(new FinderQuery(kind, form.productType(), Map.of(), 1, ""));
            assertFalse(all.failed());
            assertFalse(all.hits().isEmpty(), kind.label());
            for (DerivativeHit hit : all.hits()) {
                assertEquals(hit.wkn(), broker.instrumentSearchPort().search(hit.identifier()).getFirst().wkn());
                assertFalse(hit.cell("Geld").isEmpty());
                for (String column : all.columns()) assertTrue(hit.cells().containsKey(column), column);
            }
        }
        List<FinderOption> underlyings = broker.derivativeFinderPort().underlyings(FinderKind.CERTIFICATES,
                DemoCompanies.byInstrumentId("DEMO-US").orElseThrow().isin());
        assertEquals(1, underlyings.size());
        FinderQuery onUs = new FinderQuery(FinderKind.CERTIFICATES, "EXPRESS", Map.of("ID_NOTATION_UNDERLYING", underlyings.getFirst().value()), 1, "");
        FinderResultPage first = broker.derivativeFinderPort().search(onUs);
        assertEquals(first.totalHits(), first.hits().size(), "all of them on one page");
        for (DerivativeHit hit : first.hits()) {
            assertTrue(broker.instrumentSearchPort().search(hit.wkn()).getFirst().name().contains("Demo US Corp"));
        }
        // The finder window sends the column's key with a direction.
        String wkn = first.sortKeys().get("WKN");
        List<String> down = broker.derivativeFinderPort().search(onUs.withSort(wkn + ":DESCENDING")).hits().stream().map(DerivativeHit::wkn).toList();
        List<String> up = broker.derivativeFinderPort().search(onUs.withSort(wkn + ":ASCENDING")).hits().stream().map(DerivativeHit::wkn).toList();
        assertEquals(up.reversed(), down);
        assertEquals(up.stream().sorted().toList(), up);
        broker.shutdown();
    }

    @Test void indexesCoverEveryCompanyAndCompareCompleteSnapshots() {
        DemoBroker broker = connected();
        IndexCatalog catalog = broker.indexCatalogPort().collectCatalog(IndexCatalogPort.Progress.NONE);
        assertTrue(catalog.indexes().size() > 3);
        IndexComposition all = broker.indexMembersPort().collectMembers(catalog.byIsin(DemoIndexes.ALL_ISIN).orElseThrow());
        assertTrue(all.complete());
        assertEquals(DemoCompanies.all().size(), all.members().size());
        Set<String> inSectors = new HashSet<>();
        List<IndexComposition> sectors = new ArrayList<>();
        for (var index : catalog.indexes()) {
            assertTrue(Isin.valid(index.isin()));
            if (index.isin().equals(DemoIndexes.ALL_ISIN) || index.isin().equals(DemoIndexes.US_ISIN)) continue;
            assertEquals(1, index.sectors().size());
            IndexComposition members = broker.indexMembersPort().collectMembers(index);
            assertEquals(index.constituentCount(), members.members().size());
            members.members().forEach(member -> inSectors.add(member.isin()));
            sectors.add(members);
        }
        assertEquals(DemoCompanies.everywhere().size(), inSectors.size(), "every company belongs to exactly one sector index");
        IndexComposition.Change change = broker.indexMembersPort().compare(sectors.get(0), sectors.get(1));
        assertEquals(sectors.get(1).members().size(), change.added().size());
        assertEquals(sectors.get(0).members().size(), change.removed().size());
        assertTrue(broker.indexMembersPort().compare(all, all).empty());
        broker.shutdown();
    }

    @Test void oneShareShowsAPullbackAScreenerFindsOnAnyDay() {
        DemoBroker broker = connected();
        Listing listing = xetra(DemoCompanies.byInstrumentId(DemoPullback.INSTRUMENT_ID).orElseThrow().instrument());
        var days = broker.historicalDataPort().load(listing, new HistoryRequest(LocalDate.of(2025, 1, 1), AggregationPeriod.ONE_DAY)).candles();
        assertTrue(days.size() >= 225);
        double last = days.getLast().close().doubleValue();
        double before = days.get(days.size() - 2).close().doubleValue();
        double average200 = days.subList(days.size() - 200, days.size()).stream().mapToDouble(day -> day.close().doubleValue()).average().orElseThrow();
        double averageVolume = days.subList(days.size() - 50, days.size()).stream().mapToDouble(day -> day.volume().doubleValue()).average().orElseThrow();
        assertTrue(last > average200, "still above the 200-day average: " + last + " vs " + average200);
        assertTrue(last / before - 1 < -0.02, "more than two percent down on the last day: " + (last / before - 1));
        assertTrue(averageVolume > 2_000_000);
        int down = 0;
        for (int i = days.size() - 10; i < days.size(); i++) if (days.get(i).close().compareTo(days.get(i - 1).close()) < 0) down++;
        assertTrue(down >= 7, "mostly falling over the last ten days: " + down);
        // Quote and chart tell the same story, and so does the trading desk.
        MarketDataSnapshot quote = broker.marketDataPort().load(listing);
        assertEquals(days.getLast().close(), quote.last().orElseThrow().price());
        assertEquals(0, broker.tradingData().quote(listing).last().value().compareTo(days.getLast().close()));
        broker.shutdown();
    }

    @Test void beforeTheOpeningTheFallIsStillThatOfTheLastTradingDay() {
        for (String moment : List.of("2026-12-30T05:30:00Z", "2026-12-28T06:00:00Z", "2026-12-27T12:00:00Z")) {
            DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse(moment), ZoneOffset.UTC)));
            broker.connect();
            Listing listing = xetra(DemoCompanies.byInstrumentId(DemoPullback.INSTRUMENT_ID).orElseThrow().instrument());
            var days = broker.historicalDataPort().load(listing, new HistoryRequest(LocalDate.of(2026, 1, 1), AggregationPeriod.ONE_DAY)).candles();
            double last = days.getLast().close().doubleValue(), before = days.get(days.size() - 2).close().doubleValue();
            assertTrue(last / before - 1 < -0.02, moment + ": " + (last / before - 1));
            MarketDataSnapshot quote = broker.marketDataPort().load(listing);
            assertEquals(last, quote.last().orElseThrow().price().doubleValue(), 0.011, moment);
            assertEquals(before, quote.previousClose().orElseThrow().doubleValue(), 0.011, moment);
            broker.shutdown();
        }
    }

    @Test void insiderReportsExistForDemoCompaniesOnlyAndNeverLieInTheFuture() {
        DemoInsiderTrades insider = new DemoInsiderTrades(TradingFixtures.clock());
        var symbol = DemoInsiderTrades.symbols().symbolOf(DemoMarket.UNDERLYING);
        assertTrue(symbol.known() && symbol.certain());
        var lines = insider.load(symbol.symbol(), Set.of());
        assertEquals(6, lines.size());
        assertEquals(lines, insider.load(symbol.symbol(), Set.of()), "repeatable");
        assertEquals(6, lines.stream().map(line -> line.filingId()).distinct().count());
        for (var line : lines) {
            assertFalse(line.publishedAt().isAfter(TradingFixtures.NOW));
            assertTrue(line.sourceUrl().startsWith("demo://"));
        }
        assertEquals(List.of(), insider.load("AAPL", Set.of()), "a real symbol gets no invented reports");
        assertFalse(DemoInsiderTrades.symbols().symbolOf(DemoMarket.PRODUCT).known());
    }

    @Test void aDisconnectBreaksTheStreamsAndAReconnectBringsEverythingBack() {
        DemoBroker broker = connected();
        Listing listing = xetra(DemoMarket.UNDERLYING);
        List<Throwable> errors = new ArrayList<>();
        List<MarketDataSnapshot> quotes = new ArrayList<>();
        broker.marketDataPort().subscribe(listing, quotes::add, errors::add);
        broker.marketDataPort().subscribeDepth(listing, 3, update -> { }, errors::add);
        assertEquals(1, quotes.size());
        broker.close();
        assertFalse(broker.isConnected());
        assertEquals(com.aresstack.aitrader.application.port.DisconnectReason.USER_REQUESTED, broker.disconnectReason());
        assertEquals(1, errors.size(), "the quote stream reports the loss");
        assertEquals(0, broker.market().openStreams());
        assertThrows(IllegalStateException.class, () -> broker.marketDataPort().load(listing));
        broker.connect();
        assertEquals(quotes.getFirst(), broker.marketDataPort().load(listing));
        broker.market().tick();
        broker.shutdown();
    }
}
