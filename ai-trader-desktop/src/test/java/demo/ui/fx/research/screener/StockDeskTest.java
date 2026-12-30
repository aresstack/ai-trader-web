package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.informer.IndexSeed;
import demo.ui.fx.research.alerts.AlertSearches;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From the broker's daily bars to hits and notices, on the markets of the demo mode and without any window. */
class StockDeskTest {
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long until = System.nanoTime() + PATIENCE.toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(20);
        }
    }

    private static Set<String> isins(HistoryGroup group) {
        return group.members().stream().map(HistoryGroup.Member::isin).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test void whoAsksForAMarketNobodyHasOpenedWaitsForItsPrices() {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            MarketFacts facts = demo.desk().await(DemoMarkets.US, PATIENCE).orElseThrow();
            assertTrue(facts.stocks().size() >= facts.members() * 0.7, facts.stocks().size() + " of " + facts.members());
        }
        try (DemoMarkets offline = new DemoMarkets(DemoMarkets.EVENING, null, null, false)) {
            long begun = System.nanoTime();
            assertEquals(0, offline.desk().await(DemoMarkets.US, PATIENCE).map(facts -> facts.stocks().size()).orElse(0));
            assertTrue(Duration.ofNanos(System.nanoTime() - begun).compareTo(Duration.ofSeconds(8)) < 0, "without a connection nobody waits for nothing");
        }
    }

    @Test void aWholeMarketFillsWithinSecondsAndEverySearchHasItsAnswer() throws Exception {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            long started = System.nanoTime();
            demo.searches().show("window", DemoMarkets.US, ReadySearches.PATTERN.id());
            MarketFacts facts = demo.desk().await(DemoMarkets.US, PATIENCE).orElseThrow();
            await("all sixty shares", () -> demo.desk().facts(DemoMarkets.US).orElseThrow().stocks().size() == 60);
            await("all searches", () -> demo.searches().book().all().stream()
                    .allMatch(search -> demo.searches().result(DemoMarkets.US, search.id()).filter(result -> result.members() == 60 && result.assessed() > 0).isPresent()));
            long seconds = Duration.ofNanos(System.nanoTime() - started).toSeconds();
            assertTrue(seconds < 10, "took " + seconds + " s");

            assertEquals("Demo-US-Index", facts.label());
            facts = demo.desk().facts(DemoMarkets.US).orElseThrow();
            assertEquals(LocalDate.of(2026, 12, 29), facts.session());
            for (StockFacts stock : facts.stocks()) {
                assertTrue(stock.sector().isPresent() && !stock.industry().isBlank(), stock.name());
                assertTrue(facts.value(stock, Measure.MARKET_CAP, 0) > 0, stock.name());
                assertFalse(facts.reports(stock).orElseThrow().isBefore(LocalDate.of(2026, 12, 29)), stock.name());
            }
            for (StockSearch search : ReadySearches.all()) {
                SearchResult result = demo.searches().result(DemoMarkets.US, search.id()).orElseThrow();
                assertFalse(result.hits().isEmpty() && result.nearest().isEmpty(), search.name() + " says nothing");
                result.hits().forEach(hit -> assertFalse(hit.reason().isBlank(), search.name()));
            }
        }
    }

    @Test void aWatchlistIsAMarketOfTheSharesInItAndBehindItsWarrants() throws Exception {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            Instrument american = demo.instrument("ARVX"), german = demo.instrument("Demo Bank");
            Instrument other = demo.instrument("LMOD");
            Instrument warrant = new Instrument("W1", "Call Demo Industrie", "", "EUR", "DE000DEMOW15", "DEMOW1", BigDecimal.ONE, List.of(), "", "Optionsschein");
            Instrument unknown = new Instrument("W2", "Turbo auf irgendwas", "", "EUR", "DE000DEMOW23", "DEMOW2", BigDecimal.ONE, List.of(), "", "Optionsschein");
            Instrument fund = new Instrument("F1", "Demo Welt ETF", "", "EUR", "IE000DEMOF19", "DEMOF1", BigDecimal.ONE, List.of(), "", "ETF");
            List<Consumer<ProductLink>> answers = new CopyOnWriteArrayList<>();
            boolean[] found = new boolean[1];
            demo.services.provide(ProductLinks.class, new ProductLinks() {
                @Override public ProductLink find(Instrument asked) {
                    if (asked.id().equals("W1")) return ProductLink.searching(warrant).to(demo.instrument("Demo Industrie"), Optional.empty());
                    if (asked.id().equals("W2")) return found[0] ? ProductLink.searching(unknown).to(other, Optional.empty()) : ProductLink.searching(unknown);
                    return ProductLink.itself(asked.id().equals("F1") ? fund : asked);
                }

                @Override public List<ProductLink> on(Instrument underlying) {
                    return List.of();
                }

                @Override public Subscription onChange(Consumer<ProductLink> listener) {
                    answers.add(listener);
                    return () -> { };
                }

                @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
                }

                @Override public void choose(Instrument product, Instrument underlying) {
                }
            });
            assertFalse(demo.desk().markets().all().stream().anyMatch(StockMarkets.Market::watchlist), "no list yet");
            String market = demo.watch("Meine Ideen", List.of(american, german));
            var listing = demo.overview.listings(german).getFirst();
            String list = market.substring(StockMarkets.LIST.length());
            for (Instrument product : List.of(warrant, unknown, fund)) {
                demo.watchlists.add(list, new com.aresstack.aitrader.domain.WatchlistEntry(product.name(), new com.aresstack.aitrader.domain.Listing(
                        new com.aresstack.aitrader.domain.ListingId(product.id() + "@X"), product.id(), "X", "Test", "EUR", BigDecimal.ONE), "", product.isin(), product.wkn()));
            }
            assertNotNull(listing);
            StockMarkets.Market offered = demo.desk().markets().find(market).orElseThrow();
            assertEquals("Meine Ideen", offered.label());
            assertEquals(List.of(false, false, true), demo.desk().markets().all().stream().map(StockMarkets.Market::watchlist).toList(), "indexes first, then the lists");
            HistoryGroup group = demo.desk().markets().group(market).orElseThrow();
            Instrument behind = demo.instrument("Demo Industrie");
            assertEquals(new TreeSet<>(Set.of(american.isin(), german.isin(), behind.isin())), isins(group));
            assertEquals("us", group.members().getFirst().market().id());
            assertEquals("de", group.members().get(1).market().id());

            demo.searches().show("window", market, ReadySearches.FALLEN.id());
            await("the three shares", () -> demo.desk().facts(market).filter(facts -> facts.stocks().size() == 3).isPresent());

            // The product page of the second warrant has been read: its share joins the list by itself.
            found[0] = true;
            answers.forEach(listener -> listener.accept(ProductLink.itself(unknown)));
            await("the fourth share", () -> demo.desk().facts(market).filter(facts -> facts.stocks().size() == 4 && facts.find(other.isin()).isPresent()).isPresent());
            demo.watchlists.delete(list);
            assertTrue(demo.desk().markets().find(market).isEmpty());
        }
    }

    @Test void aNewHitIsToldOnceThroughTheAlarms(@TempDir Path folder) throws Exception {
        List<Alert> told = new CopyOnWriteArrayList<>();
        StockSearch search = new StockSearch(SearchBook.newId(), "Meine Suche", "", ConditionText.readAll("change <= -2"), null, true);
        String market = DemoMarkets.US;
        try (DemoMarkets demo = new DemoMarkets(DemoMarkets.EVENING, folder, null)) {
            demo.alerts.onHit(told::addAll);
            demo.desk().await(market, PATIENCE);
            await("all shares", () -> demo.desk().facts(market).orElseThrow().stocks().size() == 60);
            demo.clock.now = demo.clock.now.plusSeconds(60);
            StockSearch kept = demo.searches().save(search, market);
            assertTrue(demo.searches().rings(market, kept.id()), "a new own search tells by itself");
            assertFalse(demo.searches().rings(DemoMarkets.GERMAN, kept.id()));
            SearchResult result = demo.searches().run(kept, market, PATIENCE).orElseThrow();
            assertTrue(result.freshHits() > 0, "somebody always falls in the demo");
            // Nobody has a window open: the bell alone keeps the search running.
            await("the search without a window", () -> demo.searches().result(market, kept.id()).filter(found -> found.assessed() == 60).isPresent());
            Thread.sleep(200);
            assertEquals(List.of(), told, "what is there already when the search is saved is no news");
        }
        // The next evening other shares have fallen; the program looks for them by itself.
        try (DemoMarkets demo = new DemoMarkets("2026-12-30T22:00:00Z", folder, null)) {
            demo.alerts.onHit(told::addAll);
            await("the next day's hits", () -> !told.isEmpty());
            assertEquals(1, told.size());
            AlertHit news = told.getFirst().last();
            assertTrue(news.headline().contains("Meine Suche"), news.headline());
            String first = demo.searches().result(market, search.id()).orElseThrow().hits().stream().filter(SearchResult.Hit::fresh).findFirst().orElseThrow().stock().name();
            assertTrue(news.toString().contains(first), news + " names " + first);
        }
        // Another start on the same evening: nothing new happened, so nothing is told again.
        try (DemoMarkets demo = new DemoMarkets("2026-12-30T22:05:00Z", folder, null)) {
            demo.alerts.onHit(told::addAll);
            await("the search again", () -> demo.searches().result(market, search.id()).filter(result -> result.assessed() == 60).isPresent());
            Thread.sleep(200);
            assertEquals(1, told.size(), "told before the restart");
            // Switched off in the list of alarms, the bell is off here too.
            demo.alerts.disarm(told.getFirst().id());
            assertFalse(demo.searches().rings(market, search.id()));
        }
        try (DemoMarkets demo = new DemoMarkets("2027-01-04T22:00:00Z", folder, null)) {
            demo.alerts.onHit(told::addAll);
            demo.searches().show("window", market, search.id());
            await("the search on screen", () -> demo.searches().result(market, search.id()).filter(result -> result.assessed() == 60 && result.freshHits() > 0).isPresent());
            Thread.sleep(200);
            assertEquals(1, told.size(), "switched off, it stays quiet");
        }
    }

    @Test void theSearchesStandAmongTheAlarmsAndFollowEachOther() throws Exception {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            SearchDesk desk = demo.searches();
            AlertSearches offered = demo.services.find(AlertSearches.class).orElseThrow();
            desk.show("window", DemoMarkets.GERMAN, ReadySearches.PULLBACK.id());
            String german = demo.desk().markets().find(DemoMarkets.GERMAN).orElseThrow().label();
            String profile = ReadySearches.FALLEN.id() + "@" + DemoMarkets.GERMAN;
            assertTrue(offered.choices().stream().anyMatch(choice -> choice.value().equals(profile) && choice.label().equals("Stark gefallen, " + german)), "for the market on screen");
            assertTrue(offered.choices().stream().noneMatch(choice -> choice.value().endsWith("@" + DemoMarkets.US)));

            // Set in the list of alarms, without the searches knowing.
            List<String> changes = new CopyOnWriteArrayList<>();
            desk.listen(new SearchDesk.Listener() {
                @Override public void searchesChanged() {
                    changes.add("changed");
                }

                @Override public void asked(SearchDesk.Request request) {
                    changes.add(request.search() + " in " + request.market());
                }
            });
            Alert alarm = demo.alerts.add(com.aresstack.aitrader.application.alerts.AlertRequest.of(null, null,
                    demo.alerts.kinds().create("screener", Map.of("profile", profile))).repeating());
            assertTrue(desk.rings(DemoMarkets.GERMAN, ReadySearches.FALLEN.id()), "the bell shows an alarm wherever it was set");
            assertTrue(changes.contains("changed"));
            desk.ring(ReadySearches.FALLEN.id(), DemoMarkets.GERMAN, false);
            assertTrue(demo.alerts.find(alarm.id()).isEmpty());

            // A renamed search is called by its new name there too, a deleted one is gone.
            StockSearch own = desk.save(new StockSearch(SearchBook.newId(), "Eins", "", ConditionText.readAll("change <= -2"), null, true), DemoMarkets.US);
            assertEquals(1, demo.alerts.all().size());
            desk.save(own.named("Zwei"), DemoMarkets.US);
            assertTrue(demo.alerts.all().getFirst().condition().settings().get("name").startsWith("Zwei, "), demo.alerts.all().toString());
            assertTrue(offered.choices().stream().anyMatch(choice -> choice.value().equals(own.id() + "@" + DemoMarkets.US)), "an own search where it was made");
            offered.open(own.id() + "@" + DemoMarkets.US);
            assertTrue(changes.contains(own.id() + " in " + DemoMarkets.US), changes.toString());
            desk.delete(own.id());
            assertEquals(List.of(), demo.alerts.all());
        }
    }

    @Test void figuresAreMergedKeptAndAskedForOnceAWeek(@TempDir Path folder) {
        Instant[] now = {Instant.parse("2026-12-29T22:00:00Z")};
        java.time.Clock clock = new java.time.Clock() {
            @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            @Override public java.time.Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0]; }
        };
        List<Collection<String>> asked = new ArrayList<>();
        boolean[] broken = new boolean[1];
        StockFiguresPort port = new StockFiguresPort() {
            @Override public Map<String, StockFigures> shipped() {
                return Map.of("A", figures("A", 1), "B", figures("B", 2));
            }

            @Override public Map<String, StockFigures> load(Collection<String> isins) {
                if (broken[0]) throw new IllegalStateException("Nicht erreichbar.");
                asked.add(List.copyOf(isins));
                return Map.of("B", figures("B", 20), "C", figures("C", 30));
            }
        };
        Path file = folder.resolve("figures.json");
        FigureBook book = new FigureBook(port, file, null, CurrencyRates.none(), clock);
        book.open();
        List<Set<String>> changes = new ArrayList<>();
        book.onChange(changes::add);
        assertEquals(2, book.of("B").orElseThrow().netIncome());
        assertTrue(book.old(), "only what was shipped");
        broken[0] = true;
        book.refresh(List.of("A", "B", "C"));
        assertEquals("Nicht erreichbar.", book.failure());
        assertFalse(book.old(), "not again at once after a failure");
        broken[0] = false;
        now[0] = now[0].plus(Duration.ofHours(7));
        assertTrue(book.old());
        book.refresh(List.of("A", "B", "C"));
        assertEquals("", book.failure());
        assertEquals(List.of(Set.of("B", "C")), changes);
        assertEquals(1, book.of("A").orElseThrow().netIncome(), "what the source does not state stays");
        assertEquals(20, book.of("B").orElseThrow().netIncome());

        FigureBook again = new FigureBook(port, file, null, CurrencyRates.none(), clock);
        again.open();
        assertEquals(30, again.of("C").orElseThrow().netIncome());
        assertEquals(book.of("B"), again.of("B"), "read back as it was written");
        assertFalse(again.old());
        now[0] = now[0].plus(Duration.ofDays(8));
        assertTrue(again.old());
    }

    private static StockFigures figures(String isin, double income) {
        return new StockFigures(isin, "USD", LocalDate.of(2026, 9, 30), 1_000, Double.NaN, income, income * 5, 3, Double.NaN, 0.5, income * 4, "Test");
    }

    @Test void everyMemberOfTheShippedIndexesHasASectorAndAnIndustry() {
        IndexSeed.Seed seed = IndexSeed.read().orElseThrow();
        Map<String, com.aresstack.aitrader.domain.IndexComposition> compositions = seed.compositions().stream()
                .collect(Collectors.toMap(com.aresstack.aitrader.domain.IndexComposition::indexIsin, composition -> composition, (one, two) -> one));
        IndexUniverses universes = new IndexUniverses(seed::catalog, isin -> Optional.ofNullable(compositions.get(isin)));
        StockMarkets markets = new StockMarkets(universes, (IndexDirectory) null, null, new StockSectors(), ProductLinks::none);
        assertTrue(markets.all().size() >= 8, markets.all().toString());
        List<String> missing = new ArrayList<>();
        for (StockMarkets.Market market : markets.all()) {
            for (HistoryGroup.Member member : markets.group(market.id()).orElseThrow().members()) {
                if (new StockSectors().find(member.isin()).filter(share -> !share.industry().isBlank()).isEmpty()) missing.add(market.id() + " " + member);
            }
        }
        assertEquals(List.of(), missing);
        assertEquals("sp500", markets.of("US0378331005").orElseThrow().id(), "the widest market of an American share comes first");
        assertEquals("dax", markets.of("DE0007164600").orElseThrow().id());
    }

    @Test void theDemoKnowsReportDays() {
        LocalDate today = LocalDate.of(2026, 12, 29);
        Map<String, LocalDate> reports = DemoStockFigures.reports(today, today.plusDays(100));
        assertEquals(60, reports.size());
        assertTrue(reports.values().stream().anyMatch(day -> !day.isAfter(today.plusDays(7))), "somebody reports within a week");
    }
}
