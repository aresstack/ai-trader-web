package com.aresstack.aitrader.adapter.comdirect.quotes;

import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Synthetic page in the wording of the real one; no real product, price or page content. */
class MorganStanleyIndicationSourceTest {
    private static final UnderlyingId UL = new UnderlyingId("TEST-UL");
    private static final InstrumentRef STOCK = new InstrumentRef("TEST-S", "TESTS1", "", "Test Getränke Inc.");
    private static final InstrumentRef WARRANT = new InstrumentRef("TEST-W", "MT0TST", "", "Test Call");
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");

    private static String page(String indication, String time) {
        return """
                <html><body><h2>Produkt Details</h2>
                <div><h3>VERKAUFEN (GELD)</h3><span>0,171&nbsp;EUR</span><span>250.000 Stk.</span><span>02.03.2026 10:29:40</span></div>
                <div><h3>KAUFEN (BRIEF)</h3><span>0,178 EUR</span><span>02.03.2026 10:29:40</span></div>
                <div><h4>Basiswert info</h4><div><span>%s</span> <span>USD</span></div><div>+1,20 %% <span>%s</span></div></div>
                <table><tr><td>Basispreis</td><td>1.222,50 USD</td></tr><tr><td>Bezugsverhältnis</td><td>0,1</td></tr></table>
                <h4>Kursdaten</h4><table><tr><td>Tägliche Änderung (Geld)</td><td>+0,009 EUR</td></tr>
                <tr><td>Tageshoch</td><td>0,17 EUR</td></tr><tr><td>Tagestief</td><td>0,15 EUR</td></tr></table>
                <h3>Basiswert</h3><h4>Stammdaten</h4><table><tr><td>ISIN</td><td>XX0000000000</td></tr><tr><td>Währung</td><td>USD</td></tr></table>
                <h4>Kursdaten</h4><table><tr><td>Basiswert</td><td>Stammaktie der Test Getränke Inc.</td></tr>
                <tr><td>Tageshoch</td><td>1.094,01 USD</td></tr><tr><td>Tagestief</td><td>1.083,24 USD</td></tr>
                <tr><td>Schlusskurs letzter Handelstag</td><td>1.082,78 USD</td></tr>
                <tr><td>Letzte Aktualisierung Kursindikation</td><td>%s</td></tr></table>
                </body></html>""".formatted(indication, time, time);
    }

    private static final class Fetches implements MorganStanleyIndicationSource.PageFetcher {
        final List<String> asked = new ArrayList<>();
        Optional<String> answer = Optional.of(page("1.093,89", "02.03.2026 10:29:55"));
        IOException failure;

        @Override public Optional<String> fetch(String isin) throws IOException {
            asked.add(isin);
            if (failure != null) throw failure;
            return answer;
        }
    }

    private static final class Ticking extends Clock {
        Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final Fetches fetches = new Fetches();

    @Test
    void missingIndicationIsNotReadFromTheStrike() {
        // The strike lies inside the underlying's day range, so the range check alone would accept it.
        for (String placeholder : List.of("–", "-", "", "n.a.")) {
            String html = page(placeholder, "02.03.2026 10:29:55").replace("1.222,50 USD", "1.090,00 USD");
            assertTrue(IssuerProductPage.parse(html).isEmpty(), "placeholder '" + placeholder + "'");
        }
        assertEquals(new java.math.BigDecimal("1093.89"),
                IssuerProductPage.parse(page("1.093,89", "02.03.2026 10:29:55")).orElseThrow().price());
    }
    private final Ticking clock = new Ticking();
    /** What the list of data sources hears of the requests. */
    private final List<String> told = new ArrayList<>();
    private final TradingData data = TradingData.unavailable(TradingMode.LIVE, "nicht im Test");
    private final MorganStanleyIndicationSource.Limits limits = new MorganStanleyIndicationSource.Limits();
    private final MorganStanleyIndicationSource source = new MorganStanleyIndicationSource(data, clock, new RequestReport() {
        @Override public void answered(int items, Duration took) {
            told.add(String.valueOf(items));
        }

        @Override public void failed(String reason, Duration took) {
            told.add(reason);
        }
    }, fetches, limits);
    private final UnderlyingRequest request = UnderlyingRequest.of(UL, STOCK).withProducts(List.of(WARRANT));

    @Test void readsIndicationCurrencyTimeAndRangeFromThePageText() {
        IssuerProductPage page = IssuerProductPage.parse(page("1.093,89", "02.03.2026 10:29:55")).orElseThrow();

        assertEquals(new BigDecimal("1093.89"), page.price());
        assertEquals("USD", page.currency());
        assertEquals(Instant.parse("2026-03-02T09:29:55Z"), page.asOf());
        assertEquals(new BigDecimal("1083.24"), page.dayLow());
        assertEquals(new BigDecimal("1094.01"), page.dayHigh());
        assertEquals(new BigDecimal("1082.78"), page.previousClose());
        assertEquals("Stammaktie der Test Getränke Inc.", page.underlying());
        assertTrue(page.consistent());
    }

    @Test void pageWithoutTheBlockOrWithoutATimeReadsAsNothing() {
        assertTrue(IssuerProductPage.parse("<html><body>Bitte warten...</body></html>").isEmpty());
        assertTrue(IssuerProductPage.parse(page("1.093,89", "–")).isEmpty());
        assertTrue(IssuerProductPage.parse("").isEmpty());
    }

    @Test void untilConfirmedLiveTheIndicationInformsAnalysisOnlyAndIsNeverTradable() {
        PriceCandidate candidate = source.candidates(request).get(0);

        assertEquals(PriceKind.ISSUER_INDICATION, candidate.kind());
        assertFalse(candidate.tradable());
        assertEquals("DE000MT0TST" + MorganStanleyIndicationSource.checkDigit("DE000MT0TST"), fetches.asked.get(0));

        ConsolidatedPrice price = MarketDataModule.create(TradingEnvironment.forTest(TradingMode.LIVE, clock), data, List.of(source), Map.of())
                .consolidate(request);
        assertEquals(PriceKind.ISSUER_INDICATION, price.best(PriceUse.ANALYSIS).orElseThrow().candidate().kind());
        assertFalse(MorganStanleyIndicationSource.READING_CONFIRMED);
        assertTrue(price.best(PriceUse.ALERT).isEmpty());
        assertTrue(price.best(PriceUse.ORDER).isEmpty());
        assertEquals(DataQuality.MODEL, price.price(PriceUse.ANALYSIS).quality());
        assertEquals("USD", price.currency());
    }

    @Test void valueOutsideTheDayRangeIsDiscardedNotShown() {
        fetches.answer = Optional.of(page("93,89", "02.03.2026 10:29:55"));
        PriceCandidate candidate = source.candidates(request).get(0);

        assertFalse(candidate.available());
        assertTrue(candidate.note().contains("Tagesspanne"));
        assertEquals(List.of(candidate.note()), told);
    }

    @Test void pageIsAskedAtMostOncePerIntervalAndFailuresAreNotRetriedAtOnce() {
        source.candidates(request);
        clock.now = NOW.plusSeconds(5);
        source.candidates(request);
        assertEquals(1, fetches.asked.size());

        clock.now = NOW.plus(MorganStanleyIndicationSource.MIN_INTERVAL).plusSeconds(1);
        fetches.failure = new Unreached.Refused(503);
        assertFalse(source.candidates(request).get(0).available());
        assertEquals(2, fetches.asked.size());
        clock.now = clock.now.plusSeconds(30);
        source.candidates(request);
        assertEquals(2, fetches.asked.size());
        clock.now = clock.now.plus(MorganStanleyIndicationSource.RETRY_AFTER_FAILURE);
        source.candidates(request);
        assertEquals(3, fetches.asked.size());
        String refused = "Morgan Stanley hat den Abruf abgelehnt (HTTP 503).";
        assertEquals(refused, source.candidates(request).get(0).note());
        assertEquals(List.of("1", refused, refused), told, "told of each request once, not of answers from memory");
    }

    @Test void unknownProductIsRememberedForADay() {
        fetches.answer = Optional.empty();
        assertTrue(source.candidates(request).get(0).note().contains("nicht gefunden"));
        clock.now = NOW.plus(Duration.ofHours(5));
        source.candidates(request);
        assertEquals(1, fetches.asked.size());
        assertEquals(List.of("0"), told, "the issuer answered, it only has no such product");
    }

    @Test void requestsToDifferentPagesKeepTheirDistance() {
        InstrumentRef other = new InstrumentRef("TEST-W2", "MT0TS2", "", "Test Put");
        source.candidates(request);
        clock.now = NOW.plusMillis(500);
        PriceCandidate held = source.candidates(UnderlyingRequest.of(UL, STOCK).withProducts(List.of(other))).get(0);

        assertFalse(held.available());
        assertEquals(1, fetches.asked.size());
    }

    @Test void severalViewsShareOneCacheAndOneLimiter() {
        MorganStanleyIndicationSource second = new MorganStanleyIndicationSource(data, clock, RequestReport.none(), fetches, limits);
        source.candidates(request);
        clock.now = NOW.plusSeconds(5);
        assertTrue(second.candidates(request).get(0).available());
        assertEquals(1, fetches.asked.size());
    }

    @Test void productsOfOtherIssuersAreNeverAsked() {
        InstrumentRef foreign = new InstrumentRef("TEST-X", "GS0TST", "", "Test Call eines anderen Emittenten");
        assertTrue(source.candidates(UnderlyingRequest.of(UL, STOCK).withProducts(List.of(foreign))).isEmpty());
        assertTrue(source.candidates(UnderlyingRequest.of(UL, STOCK)).isEmpty());
        assertTrue(fetches.asked.isEmpty());
    }

    @Test void isinCheckDigitFollowsTheStandard() {
        // Published examples of the ISIN standard.
        assertEquals(5, MorganStanleyIndicationSource.checkDigit("US037833100"));
        assertEquals(7, MorganStanleyIndicationSource.checkDigit("DE000BAY001"));
        assertEquals(Optional.of("US0378331005"), MorganStanleyIndicationSource.isin(new InstrumentRef("", "", "US0378331005", "")));
    }
}
