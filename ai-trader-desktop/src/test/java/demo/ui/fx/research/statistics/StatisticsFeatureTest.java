package demo.ui.fx.research.statistics;

import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.screener.DemoMarkets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From the stored days of the demo mode's markets to figures and to an advisor's answer, without any window. */
class StatisticsFeatureTest {
    private static final LocalDate LAST = LocalDate.of(2026, 12, 29);

    @TempDir Path folder;

    private SecurityStatistics install(DemoMarkets demo) {
        StatisticsFeature.install(new ResearchSetup(TradingEnvironment.forTest(TradingMode.DEMO, demo.clock), folder, demo.context, null, demo.services, null), true);
        return demo.services.find(SecurityStatistics.class).orElseThrow();
    }

    private static List<HistoryGroup.Member> members(DemoMarkets demo, String market) {
        return demo.services.find(IndexUniverses.class).orElseThrow().group(market).orElseThrow().members();
    }

    @Test void everyShareOfAStoredMarketHasItsFigures() throws Exception {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            DailyHistory history = demo.services.find(DailyHistory.class).orElseThrow();
            List<HistoryGroup.Member> shares = members(demo, DemoMarkets.US);
            for (HistoryGroup.Member share : shares) history.series(share.isin(), share.name(), share.market(), 520);
            SecurityStatistics statistics = install(demo);
            StockSectors sectors = demo.services.find(StockSectors.class).orElseThrow();
            for (HistoryGroup.Member share : shares) {
                assertEquals(HomeMarket.US, statistics.home(share.isin()).orElseThrow(), share.name());
                VolatilityProfile volatility = statistics.volatility(share.isin()).orElseThrow();
                assertEquals(LAST, volatility.asOf(), share.name());
                assertEquals(4, volatility.spans().size(), share.name());
                assertTrue(volatility.recent() > 0.03 && volatility.recent() < 3, share.name() + " " + volatility.recent());
                MarketBeta beta = statistics.beta(share.isin()).orElseThrow();
                assertEquals("Demo-US-Index", beta.index());
                assertEquals(250, beta.sessions(), share.name());
                Sector sector = sectors.find(share.isin()).orElseThrow().sector();
                long others = shares.stream().filter(other -> other != share && sectors.find(other.isin()).orElseThrow().sector() == sector).count();
                Optional<IndustryCourse> course = statistics.industry(share.isin());
                assertEquals(others >= 3, course.isPresent(), share.name() + " in " + sector);
                course.ifPresent(found -> {
                    assertEquals(LAST, found.asOf(), share.name());
                    assertTrue(found.companies() >= 3 && found.ahead(250).isPresent(), share.name() + " " + found.industry());
                });
            }
            // On average the members of an index follow it one for one.
            assertEquals(1, shares.stream().mapToDouble(share -> statistics.beta(share.isin()).orElseThrow().beta()).average().orElseThrow(), 0.25);
            assertTrue(history.stored(DemoIndexes.US_ISIN, Subject.INDEXES).isPresent(), "kept where the globe keeps its indexes");

            String answer = ((DeskToolResult.Text) demo.services.find(DeskToolbox.class).orElseThrow().tools().stream()
                    .filter(tool -> tool.name().equals("statistics_security")).findFirst().orElseThrow()
                    .handler().call(Map.of("isin", shares.get(0).isin(), "implied_volatility", 95))).text();
            assertTrue(answer.startsWith(shares.get(0).isin() + ", Stand Tagesschluss 29.12.2026."), answer);
            assertTrue(answer.contains("Erwartete Schwankung 95 %: ") && answer.contains("gegenüber Demo-US-Index") && answer.contains("Branche "), answer);
        }
    }

    @Test void withoutStoredDaysNothingIsKnownAndNobodyIsAsked() {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            demo.online.set(false);
            SecurityStatistics statistics = install(demo);
            String isin = members(demo, DemoMarkets.US).get(0).isin();
            assertTrue(statistics.home(isin).isEmpty());
            assertTrue(statistics.volatility(isin).isEmpty());
            assertTrue(statistics.beta(isin, HomeMarket.US).isEmpty());
            assertTrue(statistics.industry(isin, HomeMarket.US).isEmpty());
        }
    }

    @Test void anIndexFluctuatesTooButHasNeitherBetaNorIndustry() {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            demo.services.provide(EventCalendar.class, new EventCalendar(demo.clock));
            demo.services.find(DailyHistory.class).orElseThrow().series(DemoIndexes.ALL_ISIN, "Demo-Index 12", Subject.INDEXES, 300);
            SecurityStatistics statistics = install(demo);
            assertEquals(Subject.INDEXES, statistics.home(DemoIndexes.ALL_ISIN).orElseThrow());
            assertTrue(statistics.volatility(DemoIndexes.ALL_ISIN).orElseThrow().spans().get(0).comparable());
            assertTrue(statistics.beta(DemoIndexes.ALL_ISIN).isEmpty());
            assertTrue(statistics.industry(DemoIndexes.ALL_ISIN).isEmpty());
        }
    }
}
