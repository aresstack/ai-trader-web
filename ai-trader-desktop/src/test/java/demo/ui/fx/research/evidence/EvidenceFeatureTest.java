package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.EvidenceLab;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** From the shared store of daily prices to an answer of the advisors, and again after a restart; all shares invented. */
class EvidenceFeatureTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T23:30:00Z"), ZoneOffset.UTC);
    private static final LocalDate LAST = LocalDate.of(2026, 12, 29);
    private static final int SHARES = 14;
    /** In the American index and in the German one as well: it counts once, at its American home. */
    private static final String TWICE = "XX0000000103";

    @TempDir Path folder;
    private final Map<String, DailySeries> files = new ConcurrentHashMap<>();

    @Test void whateverTheCollectorBringsIsMeasuredAndCanBeAskedAlsoAfterARestart() throws Exception {
        try (ResearchServices services = start()) {
            Evidence evidence = services.find(Evidence.class).orElseThrow();
            await(() -> evidence.status().securities() == SHARES + 2, () -> evidence.status().toString());
            assertEquals(LAST, evidence.status().newestDay());
            assertEquals(Situation.Market.US, evidence.situation(TWICE).market());
            assertEquals(Situation.Market.GERMANY, evidence.situation("XX0000000201").market());
            assertTrue(evidence.report(EvidenceIds.pattern("rising-window"), Situation.ANY).orElseThrow().headline().enough());

            assertEquals(List.of("evidence_ask", "evidence_share", "evidence_ranking", "evidence_found", "evidence_cases", "evidence_status", "evidence_pause", "evidence_show"),
                    services.find(DeskToolbox.class).orElseThrow().tools().stream().map(tool -> tool.name()).toList());
            String answer = call(services, "evidence_ask", Map.of("signal", "Hammer", "security", "DEMO US 1"));
            assertTrue(answer.startsWith("DEMO US 1 ist gerade: US-Aktien"), answer);
            assertTrue(answer.contains("Lohnt sich ein Kauf danach?"), answer);
            assertTrue(call(services, "evidence_share", Map.of("security", TWICE, "days", 20)).startsWith("DEMO US 3 (" + TWICE + "), Stand Tagesschluss 29.12.2026"));
            String own = call(services, "evidence_cases", Map.of("signal", EvidenceIds.pattern("rising-window"), "security", TWICE));
            assertTrue(own.startsWith("DEMO US 3 (" + TWICE + ")\n") && own.contains("Nach 10 Tagen stand der Kurs "), own);
            String all = call(services, "evidence_cases", Map.of("signal", EvidenceIds.pattern("rising-window")));
            assertTrue(all.contains("die neuesten Fälle, jeweils nach zehn Handelstagen:\n") && all.contains(" DEMO "), all);
            Exception unknown = assertThrows(IllegalArgumentException.class, () -> call(services, "evidence_share", Map.of("security", "Gibt es nicht")));
            assertEquals("Zu „Gibt es nicht“ finde ich keine Aktie.", unknown.getMessage());
        }
        assertTrue(Files.exists(folder.resolve("evidence")), "kept on disk");

        // The next start answers from what is stored, even without a single price.
        ResearchSetup next = setup(new ResearchServices());
        EvidenceFeature.install(next, EvidenceLab.Pace.immediate());
        try (ResearchServices services = next.services()) {
            Evidence evidence = services.find(Evidence.class).orElseThrow();
            await(() -> evidence.status().hasResults(), () -> evidence.status().toString());
            assertEquals(SHARES + 2, evidence.status().securities());
            assertTrue(evidence.report(EvidenceIds.pattern("rising-window"), Situation.ANY).orElseThrow().headline().enough());
        }
    }

    @Test void withoutThePricesTheServiceIsThereAndSaysThatNothingIsMeasured() throws Exception {
        ResearchSetup setup = setup(new ResearchServices());
        EvidenceFeature.install(setup, EvidenceLab.Pace.immediate());
        try (ResearchServices services = setup.services()) {
            assertFalse(services.find(Evidence.class).orElseThrow().status().hasResults());
            assertTrue(call(services, "evidence_ranking", Map.of()).startsWith("Noch nichts gemessen."));
            assertThrows(IllegalArgumentException.class, () -> call(services, "evidence_share", Map.of("security", TWICE)));
        }
    }

    // ---- the desk around the feature ----

    private ResearchServices start() {
        ResearchServices services = new ResearchServices();
        List<MarketIndex> indexes = List.of(index("XX0000000001", "Demo-US-Index"), index("XX0000000002", "DAX Performance-Index"));
        List<IndexMember> american = IntStream.rangeClosed(1, SHARES).mapToObj(i -> member("XX00000001%02d".formatted(i), "DEMO US " + i)).toList();
        List<IndexMember> german = List.of(member("XX0000000201", "DEMO DE 1"), member("XX0000000202", "DEMO DE 2"), member(TWICE, "DEMO US 3"));
        IndexUniverses universes = new IndexUniverses(() -> new IndexCatalog(CLOCK.instant(), "Test", "", indexes), isin -> {
            List<IndexMember> members = isin.endsWith("1") ? american : german;
            return Optional.of(new IndexComposition(isin, "", CLOCK.instant(), IndexComposition.Status.COMPLETE, members.size(), members, "Test", null));
        });
        CachedDailyHistory history = new CachedDailyHistory(new Broker(), new CachedDailyHistory.Store() {
            @Override public Optional<DailySeries> load(String marketId, String isin) { return Optional.ofNullable(files.get(marketId + isin)); }
            @Override public void save(String marketId, DailySeries series) { files.put(marketId + series.isin(), series); }
        }, () -> true, CLOCK);
        HistoryKeeper keeper = new HistoryKeeper(history, universes::group, () -> true, CLOCK, HistoryKeeper.Pace.immediate());
        services.provide(IndexUniverses.class, universes);
        services.provide(DailyHistory.class, history);
        services.provide(HistoryKeeper.class, keeper);
        EvidenceFeature.install(setup(services), EvidenceLab.Pace.immediate());
        keeper.start();
        return services;
    }

    private ResearchSetup setup(ResearchServices services) {
        return new ResearchSetup(new TradingEnvironment(TradingMode.DEMO, CLOCK, Runnable::run), folder, null, null, services, new ResearchViews());
    }

    private static MarketIndex index(String isin, String name) {
        return new MarketIndex(isin, name, "", null, null, null, List.of());
    }

    private static IndexMember member(String isin, String name) {
        return new IndexMember(isin, name, null, null, "");
    }

    private final class Broker implements CachedDailyHistory.Source {
        @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
            return Optional.of(new CachedDailyHistory.Target(isin, "", name, "",
                    new Listing(new ListingId(isin + "@H"), isin, "H", "Heimat", market.currency(), BigDecimal.ONE), true));
        }

        @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
            Random random = new Random(target.instrumentId().hashCode());
            double close = 100;
            List<DailyBar> bars = new ArrayList<>();
            for (LocalDate day = LocalDate.of(2023, 1, 2); !day.isAfter(LAST); day = day.plusDays(1)) {
                if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                double open = close * Math.exp(0.006 * random.nextGaussian());
                double next = open * Math.exp(0.015 * random.nextGaussian());
                double high = Math.max(open, next) * (1 + 0.007 * random.nextDouble()), low = Math.min(open, next) * (1 - 0.007 * random.nextDouble());
                if (!day.isBefore(from)) bars.add(new DailyBar(day, price(open), price(high), price(low), price(next), BigDecimal.valueOf(1_000_000)));
                close = next;
            }
            return bars;
        }

        private BigDecimal price(double value) {
            return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
        }
    }

    private static String call(ResearchServices services, String tool, Map<String, Object> arguments) throws Exception {
        DeskToolResult result = services.find(DeskToolbox.class).orElseThrow().find(tool).orElseThrow().handler().call(arguments);
        return ((DeskToolResult.Text) result).text();
    }

    private static void await(java.util.function.BooleanSupplier reached, java.util.function.Supplier<String> state) throws InterruptedException {
        long end = System.nanoTime() + 60_000_000_000L;
        while (!reached.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, () -> "not reached: " + state.get());
            Thread.sleep(20);
        }
    }
}
