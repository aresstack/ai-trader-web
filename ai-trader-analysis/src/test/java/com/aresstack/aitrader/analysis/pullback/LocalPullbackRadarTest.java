package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseWriter;
import com.aresstack.aitrader.application.pullback.PullbackCompanies;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackMarkets;
import com.aresstack.aitrader.application.pullback.PullbackQuotes;
import com.aresstack.aitrader.application.pullback.PullbackStore;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackNature;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** Thirty invented American stocks and their index, seen in the evening after the close. */
class LocalPullbackRadarTest {
    private static final HomeMarket HOME = HomeMarket.US;
    private static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));
    private static final TradingCalendar CALENDAR = SessionTimes.calendar(HOME);
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 16);
    private static final Instant EVENING = CALENDAR.sessionEnd(TODAY).plusSeconds(3_600);
    private static final int SIZE = 700, STOCKS = 30;
    private static final Duration LONG = Duration.ofSeconds(20);

    private Instant now = EVENING;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };
    private final Map<String, double[]> changes = new HashMap<>();
    private final Map<String, List<CauseCandidate>> reports = new ConcurrentHashMap<>();
    private final Map<String, Consumer<PullbackQuotes.Quote>> followed = new ConcurrentHashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final PullbackStore store = PullbackStore.inMemory();
    private volatile List<PullbackMarkets.Member> own = List.of();
    /** Whether somebody is logged in; without that the source has no answer. */
    private volatile boolean online = true;
    /** Stocks nobody has read yet: they are not stored before the source has answered. */
    private final Set<String> unread = ConcurrentHashMap.newKeySet();
    private LocalDate newest = TODAY;
    /** How far the index has come where it is not as new as the stocks. */
    private LocalDate indexUntil;
    private CauseWriter writer = CauseWriter.none();
    /** Where a test lets the collector bring the prices; without one they are there from the start. */
    private CachedDailyHistory collected;
    private HistoryKeeper keeper;
    private LocalPullbackRadar radar;

    LocalPullbackRadarTest() {
        double[] market = Invented.changes(SIZE, 0.0004, 0.007, 1);
        market[SIZE - 1] = -0.01;
        changes.put("INDEX", market);
        for (int i = 0; i < STOCKS; i++) {
            double[] stock = Invented.plus(Invented.changes(SIZE, 0, 0.009, 10 + i), 1, market);
            stock[SIZE - 1] = -0.01 + i * 0.0001;
            changes.put(isin(i), stock);
        }
        changes.get(isin(3))[SIZE - 1] = -0.09;
        changes.get(isin(7))[SIZE - 1] = -0.06;
    }

    @AfterEach void close() {
        if (radar != null) radar.close();
        if (keeper != null) keeper.close();
    }

    private static String isin(int stock) {
        return "USDEMO%05d".formatted(stock) + "0";
    }

    private static List<LocalDate> days(LocalDate newest) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = newest; days.size() < SIZE; day = day.minusDays(1)) if (CALENDAR.tradingDay(day)) days.addFirst(day);
        return days;
    }

    private Optional<DailySeries> stored(String isin, HomeMarket market) {
        double[] course = changes.get(isin);
        if (course == null) return Optional.empty();
        List<LocalDate> days = days(newest);
        List<DailyBar> bars = new ArrayList<>();
        double before = 100;
        for (int i = 0; i < SIZE; i++) {
            double close = before * (1 + course[i]);
            bars.add(Invented.bar(days.get(i), before, Math.max(before, close) * 1.004, Math.min(before, close) * 0.996, close, 1_000_000));
            before = close;
        }
        if (isin.equals("INDEX") && indexUntil != null) bars.removeIf(bar -> bar.session().isAfter(indexUntil));
        Listing listing = new Listing(new ListingId("L-" + isin), "ID-" + isin, "NYSE", "Demo NYSE", "USD", BigDecimal.ONE);
        return Optional.of(new DailySeries(isin, "ID-" + isin, "", "Demo " + isin, "", listing, true, days.getFirst(), bars, now));
    }

    private LocalPullbackRadar radar() {
        PullbackMarkets markets = new PullbackMarkets() {
            @Override public List<Member> members(PullbackUniverse universe) {
                if (universe.equals(PullbackUniverse.MINE)) return own;
                if (!universe.equals(PullbackUniverse.USA)) return List.of();
                List<Member> members = new ArrayList<>();
                for (int i = 0; i < STOCKS; i++) members.add(new Member(isin(i), "Demo " + i, HOME, "sp500"));
                return members;
            }

            @Override public List<String> groups(PullbackUniverse universe) {
                return keeper != null && universe.equals(PullbackUniverse.USA) ? List.of("sp500") : List.of();
            }

            @Override public String sector(String isin) {
                return "";
            }

            @Override public HomeMarket market(String isin, String currency) {
                return HOME;
            }

            @Override public Optional<Benchmark> benchmark(HomeMarket market) {
                return Optional.of(new Benchmark("INDEX", "Demo-Index", INDEXES));
            }
        };
        DailyHistory history = collected != null ? collected : new DailyHistory() {
            @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
                if (online) unread.remove(isin);
                return stored(isin, market);
            }

            @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
                return unread.contains(isin) ? Optional.empty() : LocalPullbackRadarTest.this.stored(isin, market);
            }
        };
        PullbackQuotes quotes = (listing, listener) -> {
            followed.put(listing.id().value(), listener);
            return () -> followed.remove(listing.id().value());
        };
        CauseSource source = new CauseSource() {
            @Override public String name() {
                return "Demo-Ticker";
            }

            @Override public Effort effort() {
                return Effort.REQUEST;
            }

            @Override public Answer reports(PullbackStock stock, Instant from, Instant until) {
                asked.add(stock.isin());
                return Answer.of(reports.getOrDefault(stock.isin(), List.of()));
            }
        };
        PullbackCompanies companies = new PullbackCompanies() {
            @Override public List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override public PullbackFacts facts(PullbackStock stock, boolean thorough) {
                return thorough ? new PullbackFacts(TODAY.plusDays(40), true, 45.0, "2025", null) : PullbackFacts.NONE;
            }
        };
        return radar = new LocalPullbackRadar(new LocalPullbackRadar.Parts(markets, history, keeper, quotes, List.of(source), companies, writer, store, () -> online, clock));
    }

    private void report(int stock, String headline) {
        reports.put(isin(stock), List.of(CauseCandidate.headline(CauseReport.at("report-" + stock, headline, "Demo-Ticker", EVENING.minusSeconds(20_000), CALENDAR.zone(),
                "https://example.org/" + stock, "de", true))));
    }

    private static <T> T until(Supplier<T> value, Predicate<T> wanted) {
        long end = System.nanoTime() + LONG.toNanos();
        while (System.nanoTime() < end) {
            T found = value.get();
            if (found != null && wanted.test(found)) return found;
            try {
                Thread.sleep(20);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        }
        return fail("not reached, last: " + value.get());
    }

    @Test void theListStandsFirstAndTheReasonsFollow() {
        report(3, "Demo 3 senkt Prognose für das laufende Jahr");
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.USA, PullbackSpan.TODAY, 10, told::add)) {
            PullbackList settled = until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> list.progress().settled());
            assertEquals(PullbackList.State.LOADING, told.getFirst().progress().state());
            assertTrue(told.stream().anyMatch(list -> !list.rows().isEmpty() && list.progress().searched() == 0), "shown before anybody was asked");
            assertEquals(10, settled.rows().size());
            assertEquals(STOCKS, settled.fallen());
            assertEquals(TODAY, settled.day());
            assertEquals("Demo-Index", settled.market());
            assertEquals(-1, settled.change(), 0.05);

            Pullback worst = settled.rows().getFirst();
            assertEquals("Demo 3", worst.stock().name());
            assertEquals(-9, worst.drop().percent(), 0.05);
            assertEquals(PullbackNature.ALONE, worst.parts().nature());
            assertEquals(CauseFinding.State.FOUND, worst.finding().state());
            assertEquals(CauseKind.GUIDANCE, worst.finding().leading().orElseThrow().kind());
            assertEquals("Demo 3 senkt Prognose für das laufende Jahr", worst.finding().brief());
            assertNotNull(worst.cases());
            assertNotNull(worst.verdict());
            assertEquals(CauseFinding.State.NONE, settled.rows().get(1).finding().state(), "asked and nothing found");
            assertEquals("kein Grund gefunden", settled.rows().get(1).finding().brief());
            assertEquals(CauseKind.MARKET, settled.rows().get(2).finding().leading().orElseThrow().kind(), "a stock that fell with its market needs no news");
            assertTrue(settled.interesting(5).stream().noneMatch(Pullback::noLoss));
        }
    }

    /** What became of ordinary falls says nothing about a company that may be lost, and nobody should be shown where to buy it. */
    @Test void aCompanyThatMayBeLostIsNotComparedWithOthers() {
        report(3, "Demo 3 meldet Insolvenz an");
        PullbackList settled = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG);
        Pullback worst = settled.rows().getFirst(), next = settled.rows().get(1);
        assertEquals(CauseKind.INSOLVENCY, worst.finding().leading().orElseThrow().kind());
        assertEquals("Finger weg: Insolvenz oder Geldnot, für Aktionäre bleibt oft nichts übrig", worst.verdict().text());
        assertNull(worst.cases());
        assertNotNull(next.cases());
        assertEquals(List.of(next), settled.interesting(5).stream().filter(row -> row.clear()).toList(), "it is no opportunity");

        PullbackCase found = radar.explain(worst.stock().instrument(), PullbackSpan.TODAY).orElseThrow();
        assertNull(found.plan());
        assertTrue(found.pros().isEmpty(), found.pros().toString());
        assertEquals("Insolvenz oder Geldnot: Für Aktionäre bleibt dabei oft nichts übrig", found.contras().stream().filter(point -> point.basis().equals("Demo-Ticker")).findFirst().orElseThrow().text());
    }

    /** A large company is written about so much that not everything is kept; what explains the fall is. */
    @Test void theReasonIsFoundAmongMoreReportsThanAreKept() {
        report(3, "Demo 3 senkt Prognose für das laufende Jahr");
        List<CauseCandidate> many = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            many.add(CauseCandidate.headline(CauseReport.at("plain-" + i, "Demo 3 eröffnet Filiale Nummer " + i, "Demo-Ticker", EVENING.minusSeconds(20_000), CALENDAR.zone(), "", "de", true)));
        }
        many.addAll(reports.get(isin(3)));
        reports.put(isin(3), many);
        Pullback worst = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG).rows().getFirst();
        assertEquals("Demo 3 senkt Prognose für das laufende Jahr", worst.finding().brief());
    }

    @Test void theSameQuestionIsNotAskedTwice() {
        PullbackList first = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG);
        assertTrue(first.progress().settled(), first.progress().toString());
        int requests = asked.size();
        PullbackList again = radar.await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG);
        assertEquals(first.rows().size(), again.rows().size());
        assertEquals(requests, asked.size());
        assertEquals(again.rows().size(), radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 10).rows().size());
    }

    /** Right after the start the radar looks for prices the collector is just bringing. */
    @Test void aListThatSaysItIsReadyHasEveryShareTheCollectorBrought() {
        Map<String, DailySeries> disk = new ConcurrentHashMap<>();
        Set<String> brought = ConcurrentHashMap.newKeySet();
        CachedDailyHistory.Store store = new CachedDailyHistory.Store() {
            @Override public Optional<DailySeries> load(String marketId, String isin) {
                DailySeries found = disk.get(marketId + isin);
                // The radar finds nothing, and before it says so the collector has the prices and has told everybody.
                if (found == null && Thread.currentThread().getName().startsWith("pullback-prices") && isin.startsWith("US")) until(() -> brought, all -> all.contains(isin));
                return Optional.ofNullable(found);
            }

            @Override public void save(String marketId, DailySeries series) {
                disk.put(marketId + series.isin(), series);
            }
        };
        collect(store, isin -> { });

        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.USA, PullbackSpan.TODAY, STOCKS, told::add)) {
            // Heard after the radar, which was there first.
            keeper.listen(new HistoryKeeper.Listener() {
                @Override public void updated(HistoryKeeper.Update update) {
                    brought.addAll(update.all());
                }
            });
            keeper.start();
            PullbackList ready = until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> list.progress().state() == PullbackList.State.READY);
            assertEquals(STOCKS, ready.progress().read());
            assertEquals(STOCKS, ready.rows().size());
        }
    }

    /** Otherwise the same fall would be judged by other cases, depending on how fast the prices came in. */
    @Test void aListThatSaysItIsReadyIsComparedWithEveryShareTheCollectorBrought() {
        ordinary();
        int all = cases(radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG));
        radar.close();

        Map<String, DailySeries> disk = new ConcurrentHashMap<>();
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        Supplier<PullbackList> newest = () -> told.isEmpty() ? null : told.get(told.size() - 1);
        AtomicReference<PullbackList> early = new AtomicReference<>();
        collect(new CachedDailyHistory.Store() {
            @Override public Optional<DailySeries> load(String marketId, String isin) {
                return Optional.ofNullable(disk.get(marketId + isin));
            }

            @Override public void save(String marketId, DailySeries series) {
                disk.put(marketId + series.isin(), series);
            }
        }, isin -> {
            // The last one comes when the others have been compared with each other already.
            if (!isin.equals(isin(STOCKS - 1)) || early.get() != null) return;
            early.set(until(newest, list -> list.progress().read() == STOCKS - 1 && list.rows().getFirst().cases() != null));
        });
        try (Subscription ignored = radar().follow(PullbackUniverse.USA, PullbackSpan.TODAY, 5, told::add)) {
            keeper.start();
            PullbackList ready = until(newest, list -> list.progress().state() == PullbackList.State.READY);
            assertEquals(all, cases(ready));
        }
        assertEquals(PullbackList.State.LOADING, early.get().progress().state());
        assertTrue(cases(early.get()) < all, cases(early.get()) + " of " + all);
    }

    /** Lets the collector bring all prices, one stock after the other. */
    private void collect(CachedDailyHistory.Store store, Consumer<String> bringing) {
        collected = new CachedDailyHistory(new CachedDailyHistory.Source() {
            @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
                return stored(isin, market).map(series -> new CachedDailyHistory.Target(series.instrumentId(), "", name, "", series.listing(), true));
            }

            @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
                String isin = target.instrumentId().substring(3);
                bringing.accept(isin);
                return stored(isin, market).orElseThrow().bars();
            }
        }, store, () -> true, clock);
        List<HistoryGroup.Member> members = new ArrayList<>();
        for (int i = 0; i < STOCKS; i++) members.add(new HistoryGroup.Member(isin(i), "Demo " + i, HOME));
        keeper = new HistoryKeeper(collected, id -> Optional.of(new HistoryGroup(id, "Demo-Index", members)), () -> true, clock, HistoryKeeper.Pace.immediate());
    }

    /** The collector brings one year of every stock first and ten years later. */
    @Test void casesAreLookedUpAgainWhenThePricesReachFurtherBack() {
        ordinary();
        MarketBoard board = new MarketBoard(HOME, clock);
        PullbackCompanies companies = new PullbackCompanies() {
            @Override public List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override public PullbackFacts facts(PullbackStock stock, boolean thorough) {
                return PullbackFacts.NONE;
            }
        };
        IntFunction<SimilarCases> cases = days -> {
            for (String isin : changes.keySet()) {
                DailySeries series = stored(isin, HOME).orElseThrow();
                PriceBars bars = PriceBars.of(series.bars().subList(SIZE - days, SIZE));
                if (isin.equals("INDEX")) board.index("Demo-Index", bars, now);
                else board.put(new PullbackStock(isin, "Demo", new Instrument("ID-" + isin, "Demo", "NYSE", "USD", isin, "", BigDecimal.ONE, List.of()), series.listing(), "", "us"), bars, now);
            }
            MarketBoard.Stock stock = board.stock(isin(3));
            return board.read(stock, PullbackSpan.TODAY, board.fall(stock, PullbackSpan.TODAY, TODAY), TODAY, companies, true).cases();
        };
        SimilarCases year = cases.apply(260), whole = cases.apply(SIZE);
        assertTrue(whole.count() > year.count(), whole.count() + " instead of " + year.count());
        assertTrue(whole.from().isBefore(year.from()), whole.from() + " instead of " + year.from());
    }

    /** The worst fall is one of a kind there has been every few weeks. */
    private void ordinary() {
        changes.get(isin(3))[SIZE - 1] = -0.026;
        changes.get(isin(7))[SIZE - 1] = -0.012;
    }

    /** With how many earlier falls the worst one is compared. */
    private static int cases(PullbackList list) {
        return list.rows().getFirst().cases().count();
    }

    @Test void aSourceTheUserHasJustSetUpIsAskedAtOnce() {
        Instrument seventh = new Instrument("ID-" + isin(7), "Demo 7", "NYSE", "USD", isin(7), "", BigDecimal.ONE, List.of());
        assertEquals(CauseFinding.State.NONE, radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG).rows().get(1).finding().state());
        List<PullbackCase> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar.examine(seventh, PullbackSpan.TODAY, told::add, Assertions::fail)) {
            until(() -> told.isEmpty() ? null : told.getLast(), found -> found.pullback().finding().state() == CauseFinding.State.NONE);
            // Not a minute has passed, but now there is somebody who knows more.
            report(7, "Demo 7 von Musterbank herabgestuft");
            radar.askAgain();
            until(told::getLast, found -> found.pullback().finding().state() == CauseFinding.State.FOUND);
            assertEquals("Demo 7 von Musterbank herabgestuft", told.getLast().pullback().finding().brief(), "in the detail that is open");
        }
        PullbackList list = until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 10), found -> found.progress().settled());
        assertEquals(CauseKind.DOWNGRADE, list.rows().get(1).finding().leading().orElseThrow().kind(), "and in the list");
        int requests = asked.size();
        radar.await(PullbackUniverse.USA, PullbackSpan.TODAY, 10, LONG);
        assertEquals(requests, asked.size(), "once is enough");
    }

    @Test void whoeverWantsMoreRowsLaterGetsThem() {
        PullbackList few = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 2, LONG);
        assertEquals(2, few.rows().size());
        assertEquals(STOCKS, few.fallen());
        assertEquals(8, radar.await(PullbackUniverse.USA, PullbackSpan.TODAY, 8, LONG).rows().size());
        assertEquals(2, radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 2).rows().size(), "and nobody gets more than asked for");
        PullbackList soon = radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 12);
        assertFalse(soon.progress().settled(), "the missing rows are on their way");
        assertEquals(12, until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 12), list -> list.rows().size() == 12).rows().size());
    }

    @Test void aCollectorThatHasNotNoticedTheConnectionYetIsStillAtWork() {
        assertTrue(LocalPullbackRadar.collecting(null, true), "it has not looked at the market yet");
        assertFalse(LocalPullbackRadar.collecting(null, false));
        assertTrue(LocalPullbackRadar.collecting(progress(HistoryKeeper.State.LOADING, 12), false));
        assertTrue(LocalPullbackRadar.collecting(progress(HistoryKeeper.State.OFFLINE, 0), false));
        assertFalse(LocalPullbackRadar.collecting(progress(HistoryKeeper.State.LOADING, 58), true), "all that can be had is there");
        assertFalse(LocalPullbackRadar.collecting(progress(HistoryKeeper.State.WAITING, 0), true), "the source does not answer");
        assertFalse(LocalPullbackRadar.collecting(progress(HistoryKeeper.State.READY, 58), true));
    }

    private static HistoryKeeper.Progress progress(HistoryKeeper.State state, int current) {
        return new HistoryKeeper.Progress("sp500", "S&P 500", state, 60, current, current, 0, 2);
    }

    @Test void oneStockIsExplainedWithEverythingThereIs() {
        report(7, "Demo 7 von Musterbank herabgestuft");
        writer = new CauseWriter() {
            @Override public boolean ready() {
                return true;
            }

            @Override public String answer(String role, String question) {
                assertTrue(question.contains("[1]") && question.contains("Demo 7 von Musterbank herabgestuft"), question);
                return "1\nMusterbank rät nicht mehr zum Kauf";
            }
        };
        PullbackCase found = radar().explain(new Instrument("ID-" + isin(7), "Demo 7", "NYSE", "USD", isin(7), "", BigDecimal.ONE, List.of()), PullbackSpan.TODAY).orElseThrow();
        Pullback row = found.pullback();
        assertEquals(-6, row.drop().percent(), 0.05);
        assertEquals("Musterbank rät nicht mehr zum Kauf", row.finding().brief());
        assertEquals(CauseKind.DOWNGRADE, row.finding().leading().orElseThrow().kind());
        assertEquals(260, found.days().size());
        assertNotNull(found.plan());
        assertTrue(found.pros().stream().anyMatch(point -> point.text().startsWith("Eigenkapitalquote 45 %")), found.points().toString());
        assertEquals(row.parts().total(), row.parts().market() + row.parts().company() + (row.parts().sector() == null ? 0 : row.parts().sector()), 1e-9);

        writer = CauseWriter.none();
        radar.close();
        PullbackList later = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG);
        assertEquals("Musterbank rät nicht mehr zum Kauf", later.rows().get(1).finding().brief(), "found once, kept over the restart");
    }

    @Test void whatTheUserScrollsToIsLookedUpToo() {
        for (int i = 8; i < 28; i++) changes.get(isin(i))[SIZE - 1] = -0.045 + i * 0.0005;
        Pullback far = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, STOCKS, LONG).rows().get(15);
        assertFalse(asked.contains(far.isin()), "only the largest falls are looked up unasked");
        assertEquals(CauseFinding.State.OPEN, far.finding().state(), "nobody has looked, so nothing is claimed");

        radar.wish(PullbackUniverse.USA, PullbackSpan.TODAY, List.of(far.isin()));
        until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, STOCKS), list -> list.rows().get(15).finding().done());
        assertTrue(asked.contains(far.isin()));
        radar.wish(PullbackUniverse.GERMANY, PullbackSpan.WEEK, List.of(far.isin()));
    }

    @Test void anEverydayMoveIsNotExplainedByWhateverWasReported() {
        report(20, "Vorstand von Demo 20 verkauft Aktien");
        writer = new CauseWriter() {
            @Override public boolean ready() {
                return true;
            }

            @Override public String answer(String role, String question) {
                return fail("nobody has to choose a reason for less than one percent");
            }
        };
        PullbackCase found = radar().explain(new Instrument("ID-" + isin(20), "Demo 20", "NYSE", "USD", isin(20), "", BigDecimal.ONE, List.of()), PullbackSpan.TODAY).orElseThrow();
        Pullback row = found.pullback();
        assertTrue(row.slight(), row.drop().toString());
        assertTrue(row.finding().causes().stream().allMatch(cause -> cause.reports().isEmpty()), row.finding().toString());
        assertEquals("übliche Schwankung", PullbackText.reason(row));
        assertEquals(List.of("Vorstand von Demo 20 verkauft Aktien"), row.finding().others().stream().map(CauseReport::headline).toList(), "it can still be read");
    }

    @Test void aStockWithoutPricesIsSaidPlainly() {
        List<String> said = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().examine(new Instrument("X", "Unbekannt AG", "", "EUR", "DE000DEMO999", "", BigDecimal.ONE, List.of()), PullbackSpan.WEEK, found -> fail("nothing to tell"), said::add);
             Subscription other = radar.examine(new Instrument("Y", "Schein", "", "EUR"), PullbackSpan.WEEK, found -> fail("nothing to tell"), said::add)) {
            until(said::size, count -> count == 2);
            assertTrue(said.stream().anyMatch(text -> text.equals("Zu „Unbekannt AG“ gibt es keine Tageskurse.")), said.toString());
            assertTrue(said.stream().anyMatch(text -> text.contains("keine ISIN bekannt")), said.toString());
        }
    }

    @Test void whatTheUserDidWithAFallIsKept() {
        PullbackList list = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG);
        Pullback worst = list.rows().getFirst();
        radar.mark(worst, PullbackMark.Kind.DISMISSED);
        radar.mark(worst, PullbackMark.Kind.SEEN);
        PullbackList changed = until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 5), now -> !now.rows().isEmpty() && now.rows().getFirst().mark() != null);
        assertTrue(changed.rows().getFirst().dismissed(), "looking at it again does not bring it back");
        assertTrue(changed.interesting(5).stream().noneMatch(row -> row.isin().equals(worst.isin())));
        assertEquals(TODAY, store.marks().getFirst().fallDay());
        radar.mark(worst, null);
        until(store::marks, List::isEmpty);
    }

    @Test void anIndexThatLacksTheDayIsNotAnIndexThatStoodStill() {
        // The program was off for a week: the stocks have been read since, the index has not.
        indexUntil = CALENDAR.plusTradingDays(TODAY.minusDays(8), 0);
        Pullback worst = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG).rows().getFirst();
        PullbackList behind = until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 5), list -> list.change() != null);
        assertEquals("Schnitt aller Werte", behind.market(), "the stocks themselves are the market");
        assertEquals(-1.3, behind.change(), 0.3);
        assertTrue(behind.rows().getFirst().parts().market() < -0.5, worst.parts().toString());

        indexUntil = null;
        now = now.plus(Duration.ofMinutes(6));
        radar.lookAgain();
        PullbackList caughtUp = until(() -> radar.list(PullbackUniverse.USA, PullbackSpan.TODAY, 5), list -> list.market().equals("Demo-Index"));
        assertEquals(-1, caughtUp.change(), 0.05);
    }

    @Test void aRunningPriceDoesNotJumpOverADayThatIsMissing() {
        own = List.of(new PullbackMarkets.Member(isin(3), "Demo 3", HOME, ""));
        newest = CALENDAR.plusTradingDays(TODAY.minusDays(8), 0);
        // Read in the evening of that day, a week ago.
        now = CALENDAR.sessionEnd(newest).plusSeconds(3_600);
        LocalDate tomorrow = CALENDAR.plusTradingDays(TODAY, 1);
        MarketBoard board = new MarketBoard(HOME, clock);
        DailySeries old = stored(isin(3), HOME).orElseThrow();
        now = CALENDAR.sessionEnd(tomorrow).minusSeconds(3_600);
        PullbackStock stock = new PullbackStock(isin(3), "Demo 3", new Instrument("ID", "Demo 3", "NYSE", "USD", isin(3), "", BigDecimal.ONE, List.of()), old.listing(), "", "us");
        board.put(stock, PriceBars.of(old.bars()), old.checkedAt());
        PriceBars.Running price = new PriceBars.Running(tomorrow, 90, 91, 89, 90, 1_000, 0);
        assertFalse(board.quote(board.stock(isin(3)), price, now), "a week would pass for one day");
        // Asked again since then: on the days without a bar nobody traded.
        board.put(stock, PriceBars.of(old.bars()), now.minusSeconds(60));
        assertTrue(board.quote(board.stock(isin(3)), price, now));
        assertTrue(board.indexBehind(), "nobody has read an index");
        board.index("Demo-Index", PriceBars.of(stored("INDEX", HOME).orElseThrow().bars()), old.checkedAt());
        assertTrue(board.indexBehind());
        newest = TODAY;
        board.index("Demo-Index", PriceBars.of(stored("INDEX", HOME).orElseThrow().bars()), now);
        assertFalse(board.indexBehind(), "tomorrow's session is not over yet");
    }

    @Test void afterTwentyDaysOneSeesWhatBecameOfIt() {
        PullbackList list = radar().await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG);
        radar.mark(list.rows().getFirst(), PullbackMark.Kind.DISMISSED);
        until(store::marks, marks -> !marks.isEmpty());
        assertTrue(radar.reviews().isEmpty(), "nothing has happened yet");
        radar.close();

        // Twenty-five trading days later: 24 % higher after twenty of them, while the market stood still.
        newest = CALENDAR.plusTradingDays(TODAY, 25);
        now = CALENDAR.sessionEnd(newest).plusSeconds(3_600);
        for (String isin : List.of("INDEX", isin(3))) {
            double[] course = changes.get(isin), moved = new double[SIZE];
            System.arraycopy(course, 25, moved, 0, SIZE - 25);
            if (!isin.equals("INDEX")) for (int i = SIZE - 25; i < SIZE - 5; i++) moved[i] = 0.0108;
            changes.put(isin, moved);
        }
        radar();
        radar.await(PullbackUniverse.USA, PullbackSpan.TODAY, 5, LONG);
        PullbackReview review = radar.reviews().getFirst();
        assertTrue(review.due());
        assertEquals(25, review.sessions());
        assertEquals(CALENDAR.plusTradingDays(TODAY, 20), review.day());
        assertEquals(PullbackMark.Kind.DISMISSED, review.mark().kind());
        // The invented series starts at 100 again, so the price then differs a little from the one noted.
        double then = stored(isin(3), HOME).orElseThrow().bars().get(SIZE - 26).close().doubleValue();
        double after = stored(isin(3), HOME).orElseThrow().bars().get(SIZE - 6).close().doubleValue();
        assertEquals((after / review.mark().price() - 1) * 100, review.percent(), 0.1);
        assertEquals(24, (after / then - 1) * 100, 1);
        assertEquals(0, review.market(), 0.01);
    }

    @Test void aRunningPriceMovesTheRowOfOneOfTheUsersStocks() {
        newest = LocalDate.of(2026, 3, 13);
        now = LocalDate.of(2026, 3, 16).atTime(11, 0).atZone(CALENDAR.zone()).toInstant();
        own = List.of(new PullbackMarkets.Member(isin(12), "Demo 12", HOME, ""));
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.MINE, PullbackSpan.TODAY, 5, told::add)) {
            PullbackList before = until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> !list.rows().isEmpty());
            assertEquals(LocalDate.of(2026, 3, 13), before.day());
            Consumer<PullbackQuotes.Quote> stock = until(() -> followed.get("L-" + isin(12)), listener -> true);
            double close = before.rows().getFirst().drop().price();
            stock.accept(new PullbackQuotes.Quote(close * 0.93, close, close * 0.97, close * 0.98, close * 0.92, 500_000.0, now));
            PullbackList after = until(() -> told.get(told.size() - 1), list -> TODAY.equals(list.day()));
            assertEquals(-7, after.rows().getFirst().drop().percent(), 0.05);
            assertTrue(after.rows().getFirst().drop().running());
        }
        until(followed::size, count -> count == 0);
    }

    @Test void afterTheLoginTheUsersOwnStocksAreReadAtOnce() {
        online = false;
        unread.add(isin(3));
        own = List.of(new PullbackMarkets.Member(isin(3), "Demo 3", HOME, ""));
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.MINE, PullbackSpan.TODAY, 5, told::add)) {
            PullbackList before = until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> list.progress().settled());
            assertEquals(PullbackList.State.OFFLINE, before.progress().state());
            assertEquals("Noch keine Kurse gespeichert. Nach der Anmeldung kommen sie von selbst.", before.progress().note());
            online = true;
            radar.lookAgain();
            PullbackList after = until(() -> told.get(told.size() - 1), list -> !list.rows().isEmpty());
            assertEquals(isin(3), after.rows().getFirst().isin());
        }
    }

    @Test void beforeTheLoginNobodyClaimsToKnowTheDepot() {
        online = false;
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.MINE, PullbackSpan.TODAY, 5, told::add)) {
            PullbackList before = until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> list.progress().settled());
            assertEquals(PullbackList.State.OFFLINE, before.progress().state());
            assertEquals("Auf der Watchlist liegt noch keine Aktie. Dein Depot kommt nach der Anmeldung dazu.", before.progress().note());
            online = true;
            radar.lookAgain();
            PullbackList after = until(() -> told.get(told.size() - 1), list -> list.progress().state() == PullbackList.State.UNKNOWN);
            assertEquals("Auf der Watchlist und im Depot liegt noch keine Aktie.", after.progress().note());
        }
    }

    @Test void theListFollowsTheWatchlist() {
        own = List.of(new PullbackMarkets.Member(isin(3), "Demo 3", HOME, ""));
        // Nobody has ever read the one that comes later.
        unread.add(isin(7));
        List<PullbackList> told = Collections.synchronizedList(new ArrayList<>());
        try (Subscription ignored = radar().follow(PullbackUniverse.MINE, PullbackSpan.TODAY, 5, told::add)) {
            until(() -> told.isEmpty() ? null : told.get(told.size() - 1), list -> !list.rows().isEmpty());
            own = List.of(own.getFirst(), new PullbackMarkets.Member(isin(7), "Demo 7", HOME, ""));
            radar.lookAgain();
            until(() -> told.get(told.size() - 1), list -> list.rows().size() == 2);
            own = List.of();
            radar.lookAgain();
            until(() -> told.get(told.size() - 1), list -> list.rows().isEmpty() && list.progress().state() == PullbackList.State.UNKNOWN);
        }
    }

    @Test void aMarketWhoseStocksAreNotKnownSaysSo() {
        radar();
        PullbackList list = until(() -> radar.list(PullbackUniverse.EUROPE, PullbackSpan.TODAY, 5), found -> found.progress().state() == PullbackList.State.UNKNOWN);
        assertEquals("Welche Werte zu „Europa“ gehören, ist noch nicht geladen.", list.progress().note());
        assertTrue(list.progress().settled());
    }
}
