package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolatilitiesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T16:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Instrument DAX = new Instrument("DEMO-1", "DAX", "", "PKT", "DE0008469008", "", null, List.of(), "", "Index");
    private static final Instrument VDAX = new Instrument("DEMO-2", "VDAX-New", "", "PKT", "DE000A0DMX99", "", null, List.of(), "", "Index");

    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final Map<String, DailySeries> broker = new ConcurrentHashMap<>();
    private final Map<String, DailySeries> stored = new ConcurrentHashMap<>();
    private final DailyHistory history = new DailyHistory() {
        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            Optional<DailySeries> found = Optional.ofNullable(broker.get(isin));
            found.ifPresent(series -> stored.put(isin, series));
            return found;
        }

        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
            assertEquals(Subject.INDEXES, market);
            return Optional.ofNullable(stored.get(isin));
        }
    };
    private final SecurityStatistics statistics = new SecurityStatistics() {
        @Override public Optional<HomeMarket> home(String isin) {
            return Optional.empty();
        }

        @Override public Optional<VolatilityProfile> volatility(String isin, HomeMarket market) {
            return stored.containsKey(isin) ? Optional.of(new VolatilityProfile(isin, TODAY,
                    List.of(new VolatilityProfile.Span(20, 0.16, 0.1, 0.15, 0.2, 0.6, 250)))) : Optional.empty();
        }

        @Override public List<VolatilityPoint> volatilityCourse(String isin, HomeMarket market) {
            return List.of(new VolatilityPoint(TODAY, 0.16));
        }

        @Override public Optional<MarketBeta> beta(String isin, HomeMarket market) {
            return Optional.empty();
        }

        @Override public Optional<IndustryCourse> industry(String isin, HomeMarket market) {
            return Optional.empty();
        }
    };

    @AfterEach void stop() {
        worker.shutdownNow();
    }

    private static DailySeries series(String isin, LocalDate last, int days, double level) {
        List<DailyBar> bars = new ArrayList<>();
        for (int back = days - 1; back >= 0; back--) {
            BigDecimal close = BigDecimal.valueOf(back == 0 ? level * 2 : level);
            bars.add(new DailyBar(last.minusDays(back), close, close, close, close, BigDecimal.ZERO));
        }
        Listing listing = new Listing(new ListingId(isin + ".X"), isin, "X", "X", "PKT", BigDecimal.ONE);
        return new DailySeries(isin, isin, "", isin, "", listing, false, last.minusDays(days), bars, NOW);
    }

    private VolatilityPicture ask(Instrument instrument) {
        return new Volatilities(new Volatilities.Sources(() -> statistics, () -> history, FittingProducts::none, ProductLinks::none, Optional::empty, ExpectedDiary.none()),
                Clock.fixed(NOW, ZoneOffset.UTC), worker, Duration.ZERO).await(instrument, Duration.ofSeconds(10));
    }

    @Test void theVolatilityIndexTellsWhatIsExpectedOfItsIndex() {
        broker.put(DAX.isin(), series(DAX.isin(), TODAY, 300, 20_000));
        broker.put(VDAX.isin(), series(VDAX.isin(), TODAY, 300, 14));
        VolatilityPicture picture = ask(DAX);
        ExpectedVolatility expected = picture.expected().orElseThrow();
        assertEquals(ExpectedVolatility.Basis.INDEX, expected.basis());
        assertEquals("VDAX-New", expected.source());
        assertEquals(0.28, expected.value(), 1e-9);
        assertTrue(picture.rankedByExpected() && picture.rank().orElseThrow() > 0.99);
        assertEquals(0.28 / Math.sqrt(252) * 40_000, picture.usualDayAmount().orElseThrow(), 1e-6);
        assertEquals("Optionsscheine sind gerade teuer.", VolatilityText.headline(picture));
        assertTrue(VolatilityText.all(picture).contains("Tatsächlich in den letzten 20 Handelstagen: 16 %"), VolatilityText.all(picture));
    }

    @Test void whoLooksAtTheVolatilityIndexSeesItsIndex() {
        broker.put(DAX.isin(), series(DAX.isin(), TODAY, 300, 20_000));
        broker.put(VDAX.isin(), series(VDAX.isin(), TODAY, 300, 14));
        VolatilityPicture picture = ask(VDAX);
        assertEquals("DAX", picture.subject().name());
        assertEquals(0.28, picture.expected().orElseThrow().value(), 1e-9);
    }

    @Test void anOldLevelOfTheIndexIsNoExpectation() {
        broker.put(DAX.isin(), series(DAX.isin(), TODAY, 300, 20_000));
        broker.put(VDAX.isin(), series(VDAX.isin(), TODAY.minusDays(30), 300, 14));
        VolatilityPicture picture = ask(DAX);
        assertTrue(picture.expected().isEmpty());
        assertEquals("Der Kurs schwankt wie üblich.", VolatilityText.headline(picture));
    }

    @Test void withoutAnyPricesTheAnswerIsEmptyAndFinished() {
        VolatilityPicture picture = ask(DAX);
        assertTrue(picture.empty());
        assertFalse(picture.loadingActual() || picture.searching());
    }
}
