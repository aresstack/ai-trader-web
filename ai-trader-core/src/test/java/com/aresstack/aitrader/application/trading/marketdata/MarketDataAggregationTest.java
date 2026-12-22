package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.LinearProduct;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceGrade;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;
import com.aresstack.aitrader.domain.trading.marketdata.ThresholdCheck;
import com.aresstack.aitrader.domain.trading.marketdata.VenueCoverage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.trading.marketdata.FakeData.NOW;
import static com.aresstack.aitrader.application.trading.marketdata.FakeData.live;
import static com.aresstack.aitrader.application.trading.marketdata.FakeData.value;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketDataAggregationTest {
    private static final UnderlyingId UL = new UnderlyingId("TEST-UL");
    private static final InstrumentRef STOCK = new InstrumentRef("TEST-S", "TESTS1", "", "Test Getränke Inc.");
    private static final InstrumentRef TRACKER = new InstrumentRef("TEST-TR", "TESTT1", "", "Test Tracker");
    private static final InstrumentRef WARRANT = new InstrumentRef("TEST-W", "TESTW1", "", "Test Call");

    private final FakeData data = new FakeData();

    private MarketDataAggregation service() {
        return MarketDataModule.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(NOW, ZoneOffset.UTC)), data);
    }

    private static UnderlyingRequest request() {
        return UnderlyingRequest.of(UL, STOCK);
    }

    @Test void liveTwoSidedVenueServesEveryUseAndIsTheOnlyTradablePrice() {
        data.quote(STOCK, "XETRA", "EUR", live("99.98", 2), live("100.02", 2), live("100.00", 30));
        ConsolidatedPrice price = service().consolidate(request());

        SourceRating order = price.best(PriceUse.ORDER).orElseThrow();
        assertEquals(PriceGrade.TRADABLE_LIVE, order.grade());
        assertEquals(0, order.normalized().orElseThrow().compareTo(new BigDecimal("100.00")));
        assertTrue(price.orderReady());
        assertEquals(DataQuality.LIVE, price.price(PriceUse.ORDER).quality());
        assertEquals(order, price.best(PriceUse.ALERT).orElseThrow());
        assertEquals("EUR", price.currency());
    }

    @Test void delayedVenueIsGoodForAnalysisOnly() {
        data.quote(STOCK, "NYSE", "USD", value("70.00", DataQuality.DELAYED, Duration.ofMinutes(16), null),
                value("70.10", DataQuality.DELAYED, Duration.ofMinutes(16), null), null);
        ConsolidatedPrice price = service().consolidate(request());

        assertTrue(price.best(PriceUse.ANALYSIS).isPresent());
        assertTrue(price.best(PriceUse.ALERT).isEmpty());
        assertTrue(price.best(PriceUse.ORDER).isEmpty());
        assertFalse(price.orderReady());
        assertFalse(price.price(PriceUse.ORDER).available());
        assertEquals(PriceGrade.DELAYED, price.ratings().get(0).grade());
        assertTrue(Finding.contains(price.findings(), ConsolidatedPrice.NO_SOURCE));
    }

    @Test void lastTradeWithoutQuoteIsNeverTradable() {
        data.quote(STOCK, "XETRA", "EUR", null, null, live("100.00", 5));
        ConsolidatedPrice price = service().consolidate(request());

        assertTrue(price.best(PriceUse.ALERT).isPresent());
        assertTrue(price.best(PriceUse.ORDER).isEmpty());
        assertEquals(PriceGrade.LIVE_INDICATIVE, price.ratings().get(0).grade());
    }

    @Test void trackerGivesTheUnderlyingByRatioAndStaysAModelValue() {
        // 249.98 / 250.02 at ratio 0.01 is an index level of 25,000.
        data.quote(TRACKER, "STU", "EUR", live("249.98", 3), live("250.02", 3), null);
        LinearProduct tracker = LinearProduct.tracker(TRACKER, UL, "0.01", "EUR", true);
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null).withLinearProducts(List.of(tracker)));

        SourceRating rating = price.best(PriceUse.ALERT).orElseThrow();
        assertEquals(PriceKind.DERIVED_LINEAR, rating.candidate().kind());
        assertEquals(0, rating.normalized().orElseThrow().compareTo(new BigDecimal("25000")));
        assertEquals(PriceGrade.DERIVED, rating.grade());
        assertFalse(rating.candidate().tradable());
        assertTrue(price.best(PriceUse.ORDER).isEmpty());
        Sourced<BigDecimal> handedOn = price.price(PriceUse.ALERT);
        assertEquals(DataQuality.MODEL, handedOn.quality());
        assertTrue(handedOn.fresh().isEmpty(), "a derived value must not carry a draft");
        assertTrue(rating.candidate().derivation().contains("250 EUR ÷ 0,01"));
        assertTrue(Finding.contains(price.findings(), SourceRating.NOT_TRADABLE));
    }

    @Test void trackerInAnotherCurrencyUsesTheExchangeRate() {
        // Product in EUR, underlying in USD, 1.25 USD per EUR: 8.00 EUR / 0.1 * 1.25 = 100 USD.
        data.quote(TRACKER, "STU", "EUR", live("7.99", 3), live("8.01", 3), null);
        data.rate("EUR", "USD", live("1.25", 5));
        LinearProduct tracker = new LinearProduct(TRACKER, UL, new BigDecimal("0.1"), "USD", "EUR", false, null, false, true, "", "");
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null).withLinearProducts(List.of(tracker)));

        assertEquals("USD", price.currency());
        assertEquals(0, price.ratings().get(0).normalized().orElseThrow().compareTo(new BigDecimal("100")));
    }

    @Test void trackerWithoutExchangeRateIsUnavailableNotGuessed() {
        data.quote(TRACKER, "STU", "EUR", live("7.99", 3), live("8.01", 3), null);
        LinearProduct tracker = new LinearProduct(TRACKER, UL, new BigDecimal("0.1"), "USD", "EUR", false, null, false, true, "", "");
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null).withLinearProducts(List.of(tracker)));

        assertTrue(price.ratings().get(0).normalized().isEmpty());
        assertTrue(price.ratings().get(0).refusal(PriceUse.ANALYSIS).contains("Wechselkurs"));
    }

    @Test void unverifiedTrackerInformsAnalysisButRaisesNoAlert() {
        data.quote(TRACKER, "STU", "EUR", live("9.99", 3), live("10.01", 3), null);
        LinearProduct tracker = LinearProduct.tracker(TRACKER, UL, "0.1", "EUR", false);
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null).withLinearProducts(List.of(tracker)));

        assertTrue(price.best(PriceUse.ANALYSIS).isPresent());
        assertTrue(price.best(PriceUse.ALERT).isEmpty());
    }

    @Test void knockOutApproximationIsShownButServesNoUse() {
        data.quote(TRACKER, "STU", "EUR", live("0.99", 3), live("1.01", 3), null);
        LinearProduct turbo = new LinearProduct(TRACKER, UL, new BigDecimal("0.1"), "EUR", "EUR", false, new BigDecimal("90"), true, true, "", "");
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null).withLinearProducts(List.of(turbo)));

        SourceRating rating = price.ratings().get(0);
        assertEquals(0, rating.normalized().orElseThrow().compareTo(new BigDecimal("100")));
        for (PriceUse use : PriceUse.values()) assertFalse(rating.usableFor(use));
    }

    @Test void indicationFromProductPageIsReadTolerantlyAndMarkedUnverified() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Emittent", "Test Emittent");
        fields.put("Kurs Basiswert", "1.234,50 USD");
        data.sheet(new ProductSheet(WARRANT, fields, "Test Informer", "", NOW.minusSeconds(20)));
        data.rate("EUR", "USD", live("1.25", 5));
        ConsolidatedPrice price = service().consolidate(request().in("EUR", "").withProducts(List.of(WARRANT)));

        SourceRating rating = price.ratings().get(0);
        assertEquals(PriceKind.ISSUER_INDICATION, rating.candidate().kind());
        assertEquals(0, rating.candidate().price().compareTo(new BigDecimal("1234.50")));
        assertEquals("USD", rating.candidate().currency());
        assertEquals(0, rating.normalized().orElseThrow().compareTo(new BigDecimal("987.6")));
        assertFalse(rating.candidate().verified());
        assertTrue(rating.usableFor(PriceUse.ANALYSIS));
        assertFalse(rating.usableFor(PriceUse.ALERT));
        assertFalse(rating.usableFor(PriceUse.ORDER));
        assertTrue(rating.candidate().sourceLabel().startsWith("Test Emittent"));
    }

    @Test void numbersInGermanAndPlainNotation() {
        assertEquals(new BigDecimal("1234.56"), SheetIndicationSource.number("1.234,56 EUR").orElseThrow());
        assertEquals(new BigDecimal("234.5"), SheetIndicationSource.number("234.5").orElseThrow());
        assertEquals(new BigDecimal("71,05".replace(',', '.')), SheetIndicationSource.number("71,05 USD (15:31)").orElseThrow());
        assertEquals(new BigDecimal("25000"), SheetIndicationSource.number("25.000 Punkte").orElseThrow());
        assertTrue(SheetIndicationSource.number("n. v.").isEmpty());
    }

    @Test void currentOutlierAmongThreeIsImplausibleAndNotChosen() {
        data.quote(STOCK, "XETRA", "EUR", live("99.98", 2), live("100.02", 2), null);
        data.quote(STOCK, "TGT", "EUR", live("99.96", 2), live("100.04", 2), null);
        data.quote(STOCK, "BAD", "EUR", live("96.90", 2), live("97.10", 2), null);
        ConsolidatedPrice price = service().consolidate(request());

        SourceRating bad = price.ratings().stream().filter(r -> r.candidate().sourceId().endsWith(".BAD")).findFirst().orElseThrow();
        assertEquals(PriceGrade.IMPLAUSIBLE, bad.grade());
        assertFalse(bad.usableFor(PriceUse.ANALYSIS));
        assertTrue(Finding.contains(bad.findings(), SourceRating.IMPLAUSIBLE));
        assertFalse(price.best(PriceUse.ORDER).orElseThrow().candidate().sourceId().endsWith(".BAD"));
        assertEquals(bad, price.ratings().get(2));
    }

    @Test void delayedSourceThatDeviatesIsLaggingNotWrong() {
        data.quote(STOCK, "XETRA", "EUR", live("97.68", 2), live("97.72", 2), null);
        PriceSource screener = new PriceSource() {
            @Override public String id() { return "screener"; }
            @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
                return List.of(new PriceCandidate("screener:test", "Test-Screener", PriceKind.THIRD_PARTY, new BigDecimal("98.18"), null, null,
                        "EUR", NOW.minus(Duration.ofMinutes(15)), DataQuality.DELAYED, Duration.ofMinutes(15), false, null, "", true, ""));
            }
        };
        MarketDataAggregation service = MarketDataModule.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(NOW, ZoneOffset.UTC)),
                data, List.of(screener), Map.of());
        ConsolidatedPrice price = service.consolidate(request());

        SourceRating lagging = price.ratings().get(1);
        assertEquals(PriceGrade.DELAYED, lagging.grade());
        assertTrue(lagging.usableFor(PriceUse.ANALYSIS));
        assertFalse(lagging.usableFor(PriceUse.ALERT));
        assertTrue(Finding.contains(price.findings(), ConsolidatedPrice.SOURCE_LAGGING));
        assertEquals(PriceGrade.TRADABLE_LIVE, price.ratings().get(0).grade());

        // Previous close 100: the venue is down 2.30 %, the delayed screener only 1.82 %.
        ThresholdCheck check = service.threshold(price, new BigDecimal("100"), new BigDecimal("-2"));
        assertEquals(ThresholdCheck.Status.CONFIRMED, check.status());
        assertEquals(new BigDecimal("-2.30"), check.lines().get(0).changePercent());
        assertFalse(check.lines().get(1).reached());
    }

    @Test void thresholdReachedOnlyByDerivedValueAwaitsConfirmation() {
        data.quote(STOCK, "NYSE", "EUR", value("98.10", DataQuality.DELAYED, Duration.ofMinutes(15), null),
                value("98.20", DataQuality.DELAYED, Duration.ofMinutes(15), null), null);
        data.quote(TRACKER, "STU", "EUR", live("9.76", 3), live("9.78", 3), null);
        MarketDataAggregation service = service();
        ConsolidatedPrice price = service.consolidate(request().withLinearProducts(List.of(LinearProduct.tracker(TRACKER, UL, "0.1", "EUR", true))));

        assertEquals(ThresholdCheck.Status.INDICATED, service.threshold(price, new BigDecimal("100"), new BigDecimal("-2")).status());
        assertEquals(ThresholdCheck.Status.NOT_REACHED, service.threshold(price, new BigDecimal("100"), new BigDecimal("-5")).status());
        assertEquals(ThresholdCheck.Status.UNKNOWN, service.threshold(price, null, new BigDecimal("-2")).status());
    }

    @Test void oldLiveLastPriceIsGradedStale() {
        data.quote(STOCK, "XETRA", "EUR", null, null, value("100.00", DataQuality.LIVE, Duration.ofHours(3), Duration.ZERO));
        ConsolidatedPrice price = service().consolidate(request());

        assertEquals(PriceGrade.STALE, price.ratings().get(0).grade());
        assertTrue(price.best(PriceUse.ANALYSIS).isPresent());
        assertTrue(price.best(PriceUse.ALERT).isEmpty());
    }

    @Test void coverageReadsRealtimeAndDelayedPerVenue() {
        data.quote(STOCK, "XETRA", "EUR", live("99.98", 2), live("100.02", 2), null);
        data.quote(STOCK, "NYSE", "USD", value("70.00", DataQuality.DELAYED, Duration.ofMinutes(16), null),
                value("70.10", DataQuality.DELAYED, Duration.ofMinutes(16), null), null);
        data.quote(STOCK, "OFF", "EUR", null, null, null);
        List<VenueCoverage> coverage = service().coverage(STOCK);

        assertTrue(coverage.get(0).realtime());
        assertTrue(coverage.get(0).twoSided());
        assertEquals(DataQuality.DELAYED, coverage.get(1).quality());
        assertTrue(coverage.get(1).note().contains("nicht genannt"));
        assertEquals(DataQuality.UNAVAILABLE, coverage.get(2).quality());
    }

    @Test void onlyAVenueQuoteCanBeTradable() {
        assertThrows(IllegalArgumentException.class, () -> new PriceCandidate("x", "x", PriceKind.ISSUER_INDICATION, BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, "EUR", NOW, DataQuality.LIVE, null, true, null, "", true, ""));
        assertThrows(IllegalArgumentException.class, () -> new PriceCandidate("x", "x", PriceKind.DERIVED_LINEAR, BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, "EUR", NOW, DataQuality.LIVE, null, true, null, "", true, ""));
    }

    @Test void noSourceAtAllSaysSo() {
        ConsolidatedPrice price = service().consolidate(request());
        assertTrue(price.ratings().isEmpty());
        assertFalse(price.price(PriceUse.ANALYSIS).available());
        assertEquals(3, price.findings().stream().filter(f -> f.code().equals(ConsolidatedPrice.NO_SOURCE)).count());
        assertFalse(service().providers().isEmpty());
    }

    @Test void convertedPriceIsOnlyAsCurrentAsItsExchangeRate() {
        data.quote(STOCK, "NYSE", "USD", live("69.98", 2), live("70.02", 2), null);
        data.rate("USD", "EUR", value("0.80", DataQuality.LIVE, Duration.ofMinutes(15), Duration.ofMinutes(15)));
        ConsolidatedPrice price = service().consolidate(request().in("EUR", ""));

        SourceRating rating = price.ratings().get(0);
        assertEquals(0, rating.normalized().orElseThrow().compareTo(new BigDecimal("56")));
        assertEquals(Duration.ofMinutes(15), rating.age().orElseThrow());
        assertFalse(rating.usableFor(PriceUse.ORDER));
        assertFalse(rating.usableFor(PriceUse.ALERT));
        assertFalse(price.orderReady());
    }

    @Test void inverseRateWithoutTimeMakesTheAgeUnknown() {
        data.quote(STOCK, "NYSE", "USD", live("69.98", 2), live("70.02", 2), null);
        data.rate("EUR", "USD", value("1.25", DataQuality.LIVE, null, Duration.ZERO));
        ConsolidatedPrice price = service().consolidate(request().in("EUR", ""));

        assertTrue(price.ratings().get(0).age().isEmpty());
        assertFalse(price.orderReady());
        assertTrue(price.best(PriceUse.ANALYSIS).isPresent());
    }

    @Test void currentProductQuoteWinsOverATighterOldOne() {
        data.quote(TRACKER, "OLD", "EUR", value("9.995", DataQuality.LIVE, Duration.ofHours(1), Duration.ZERO),
                value("10.005", DataQuality.LIVE, Duration.ofHours(1), Duration.ZERO), null);
        data.quote(TRACKER, "NEW", "EUR", live("9.76", 2), live("9.80", 2), null);
        ConsolidatedPrice price = service().consolidate(UnderlyingRequest.of(UL, null)
                .withLinearProducts(List.of(LinearProduct.tracker(TRACKER, UL, "0.1", "EUR", true))));

        assertEquals(0, price.ratings().get(0).normalized().orElseThrow().compareTo(new BigDecimal("97.8")));
        assertTrue(price.best(PriceUse.ALERT).isPresent());
    }

    @Test void thresholdIsComparedExactlyNotOnTheRoundedPercentage() {
        data.quote(STOCK, "XETRA", "EUR", live("98.003", 2), live("98.005", 2), null);
        MarketDataAggregation service = service();
        ThresholdCheck check = service.threshold(service.consolidate(request()), new BigDecimal("100"), new BigDecimal("-2"));

        assertEquals(new BigDecimal("-2.00"), check.lines().get(0).changePercent());
        assertFalse(check.lines().get(0).reached());
        assertEquals(ThresholdCheck.Status.NOT_REACHED, check.status());
    }

    @Test void unavailableServiceReturnsAnEmptyPictureWithItsReason() {
        ConsolidatedPrice price = MarketDataAggregation.unavailable("nicht angebunden").consolidate(request());
        assertTrue(price.ratings().isEmpty());
        assertEquals("nicht angebunden", price.findings().get(0).message());
    }

    @Test void productOnAnUnderlyingWithoutBrokerInstrumentIsPricedThroughTheProduct() {
        FakeData linked = new FakeData() {
            @Override public com.aresstack.aitrader.domain.trading.data.UnderlyingLink underlying(InstrumentRef product) {
                return new com.aresstack.aitrader.domain.trading.data.UnderlyingLink(product,
                        com.aresstack.aitrader.domain.trading.data.UnderlyingLink.Resolution.UNIQUE, java.util.Optional.of(UL),
                        List.of(new com.aresstack.aitrader.domain.trading.data.UnderlyingLink.Candidate(UL, null)), "Test");
            }
        };
        UnderlyingRequest built = UnderlyingRequests.forInstrument(linked, null, TRACKER);
        assertEquals(UL, built.underlying());
        assertEquals(null, built.instrument());
        assertEquals(List.of(TRACKER), built.products());

        UnderlyingRequest own = UnderlyingRequests.forInstrument(data, null, STOCK);
        assertEquals(STOCK, own.instrument());
    }
}
