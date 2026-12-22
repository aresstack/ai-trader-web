package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.derivative.DerivativeFixtures;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static org.junit.jupiter.api.Assertions.*;

/** Interest rates and dividends in valuation and scenarios; synthetic sources throughout. */
class DerivativeCarryTest {
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final CarrySupply carry = new CarrySupply();
    private final DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()), carry);
    /** Classic call, strike 100, ratio 0.1, valued 200 days after the fixture clock. */
    private final DerivativeTerms call = DerivativeFixtures.classicCandidate().terms();

    /** Underlying 100, volatility 30 %, no rate and no exchange rate delivered. */
    private static MarketInputs withoutRate() {
        return new MarketInputs(TradingFixtures.price("100"), Sourced.of(n("0.30"), TradingFixtures.NOW, "Demo", DataQuality.FIXTURE), null, null, TradingFixtures.NOW);
    }

    private double value(MarketInputs inputs) {
        return analysis.value(call, inputs, null).modelValue().orElseThrow().doubleValue();
    }

    private static DividendOutlook payment(LocalDate exDay, String amount, boolean estimated) {
        return new DividendOutlook(List.of(new DividendOutlook.Payment(exDay, n(amount), estimated)), null, "Test", DataQuality.DELAYED, "");
    }

    @Test void withoutSourcesTheValuationSaysWhatItAssumes() {
        Valuation valuation = analysis.value(call, withoutRate(), null);
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.RATE_ASSUMED_ZERO));
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.DIVIDENDS_UNKNOWN));
        assertEquals(0.8841, valuation.modelValue().orElseThrow().doubleValue(), 0.001, "as before: no rate, no dividends");
    }

    @Test void theReferenceRateForCurrencyAndTermIsUsedWhenNoneIsDelivered() {
        double atZero = value(withoutRate());
        List<String> asked = new ArrayList<>();
        carry.rates((currency, on, tenorDays) -> {
            asked.add(currency + " " + on + " " + tenorDays);
            return Sourced.of(n("0.03"), TradingFixtures.NOW, "Testkurve", DataQuality.DELAYED);
        });
        Valuation valuation = analysis.value(call, withoutRate(), null);
        assertEquals(List.of("EUR 2026-03-02 200"), asked);
        // Black-Scholes, 200 days, 30 %, 3 %: 9.6082 per underlying, times ratio 0.1.
        assertEquals(0.9608, valuation.modelValue().orElseThrow().doubleValue(), 0.0002);
        assertTrue(valuation.modelValue().orElseThrow().doubleValue() > atZero);
        Finding note = valuation.findings().stream().filter(f -> f.code().equals(DerivativeCodes.RATE_REFERENCE)).findFirst().orElseThrow();
        assertTrue(note.message().contains("3,00 %") && note.message().contains("Testkurve"), note.message());
        assertFalse(Finding.contains(valuation.findings(), DerivativeCodes.RATE_ASSUMED_ZERO));

        assertEquals(atZero, value(DerivativeFixtures.inputs()), 1e-9, "a delivered rate, here 0 %, wins over the reference");
        assertEquals(1, asked.size());
    }

    @Test void aStaleReferenceRateIsUsedWithAWarning() {
        carry.rates((currency, on, tenorDays) -> Sourced.of(n("0.03"), TradingFixtures.NOW, "Testkurve", DataQuality.STALE));
        Valuation valuation = analysis.value(call, withoutRate(), null);
        assertTrue(valuation.findings().stream().anyMatch(f -> f.code().equals(DerivativeCodes.RATE_STALE) && f.severity() == Finding.Severity.WARNING));
        assertEquals(0.9608, valuation.modelValue().orElseThrow().doubleValue(), 0.0002);
    }

    @Test void aDividendBeforeTheValuationDateLowersACallAndIsNamed() {
        double without = value(DerivativeFixtures.inputs());
        List<String> asked = new ArrayList<>();
        carry.dividends((underlying, currency, after, until, knownAt) -> {
            asked.add(underlying + " " + currency + " " + after + " " + until + " " + knownAt);
            return payment(LocalDate.of(2026, 5, 12), "3.00", false);
        });
        Valuation valuation = analysis.value(call, DerivativeFixtures.inputs(), null);
        assertEquals(List.of("DEMO-UL-A EUR 2026-03-02 2026-09-18 2026-03-02T09:30:00Z"), asked);
        // Black-Scholes on 100 - 3 = 97 (no interest): 7.2900 per underlying.
        assertEquals(0.7290, valuation.modelValue().orElseThrow().doubleValue(), 0.0002);
        assertTrue(valuation.modelValue().orElseThrow().doubleValue() < without);
        Finding note = valuation.findings().stream().filter(f -> f.code().equals(DerivativeCodes.DIVIDENDS_APPLIED)).findFirst().orElseThrow();
        assertTrue(note.message().contains("3.00 am 2026-05-12"), note.message());
        assertEquals(0, n("1").compareTo(analysis.payoutAtMaturity(call, n("110"), null).orElseThrow().amount()), "the payout itself knows no dividend");
    }

    @Test void aFinderRowGetsItsDividendsOnceTheSearchedUnderlyingIsAttached() {
        List<com.aresstack.aitrader.domain.trading.UnderlyingId> asked = new java.util.ArrayList<>();
        carry.dividends((underlying, currency, after, until, knownAt) -> {
            asked.add(underlying);
            return payment(LocalDate.of(2026, 5, 12), "3.00", false);
        });
        DerivativeTerms row = analysis.terms(com.aresstack.aitrader.domain.finder.FinderKind.WARRANTS, DerivativeFixtures.warrantHit()).orElseThrow();
        assertTrue(Finding.contains(analysis.value(row, DerivativeFixtures.inputs(), null).findings(), DerivativeCodes.DIVIDENDS_UNKNOWN));
        assertTrue(asked.isEmpty(), "a row alone does not name its underlying");

        var searched = new com.aresstack.aitrader.domain.Instrument("u-1", "Test AG", "XETR", "EUR", "DE000TEST012", "TEST01", java.math.BigDecimal.ONE, List.of());
        DerivativeTerms linked = com.aresstack.aitrader.application.trading.derivative.UnderlyingLink.attach(row, searched);
        Valuation valuation = analysis.value(linked, DerivativeFixtures.inputs(), null);
        assertEquals(List.of(new com.aresstack.aitrader.domain.trading.UnderlyingId("ISIN:DE000TEST012")), asked);
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.DIVIDENDS_APPLIED));
        assertEquals(linked, com.aresstack.aitrader.application.trading.derivative.UnderlyingLink.attach(linked, null));
    }

    @Test void estimatedDividendsCarryAWarningAndAYieldDiscountsThePrice() {
        carry.dividends((underlying, currency, after, until, knownAt) -> payment(LocalDate.of(2026, 5, 12), "3.00", true));
        assertTrue(analysis.value(call, DerivativeFixtures.inputs(), null).findings().stream()
                .anyMatch(f -> f.code().equals(DerivativeCodes.DIVIDENDS_ESTIMATED) && f.severity() == Finding.Severity.WARNING));

        carry.dividends((underlying, currency, after, until, knownAt) -> new DividendOutlook(List.of(), n("0.04"), "Test", DataQuality.MODEL, ""));
        Valuation valuation = analysis.value(call, DerivativeFixtures.inputs(), null);
        // Underlying 100 x exp(-0.04 x 200/365) = 97.832: 7.7037 per underlying.
        assertEquals(0.7704, valuation.modelValue().orElseThrow().doubleValue(), 0.0002);
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.DIVIDENDS_ESTIMATED));
    }

    @Test void aDividendAfterTheValuationDateAndAKnownEmptyOutlookChangeNothing() {
        double without = value(DerivativeFixtures.inputs());
        carry.dividends((underlying, currency, after, until, knownAt) -> payment(LocalDate.of(2026, 10, 1), "3.00", false));
        assertEquals(without, value(DerivativeFixtures.inputs()), 1e-9);
        carry.dividends((underlying, currency, after, until, knownAt) -> DividendOutlook.nothingDue("Test", DataQuality.MODEL, ""));
        Valuation valuation = analysis.value(call, DerivativeFixtures.inputs(), null);
        assertEquals(without, valuation.modelValue().orElseThrow().doubleValue(), 1e-9);
        assertFalse(Finding.contains(valuation.findings(), DerivativeCodes.DIVIDENDS_UNKNOWN), "known that nothing is due");
    }

    @Test void aFailingSourceNeverBreaksAValuation() {
        carry.rates((currency, on, tenorDays) -> { throw new IllegalStateException("rates"); });
        carry.dividends((underlying, currency, after, until, knownAt) -> { throw new IllegalStateException("dividends"); });
        Valuation valuation = analysis.value(call, withoutRate(), null);
        assertEquals(0.8841, valuation.modelValue().orElseThrow().doubleValue(), 0.0002);
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.RATE_ASSUMED_ZERO));
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.DIVIDENDS_UNKNOWN));
    }

    @Test void productsWithoutTimeValueAskNoSource() {
        carry.rates((currency, on, tenorDays) -> { throw new AssertionError("no rate needed"); });
        carry.dividends((underlying, currency, after, until, knownAt) -> { throw new AssertionError("no dividend needed"); });
        Valuation turbo = analysis.value(TradingFixtures.turboLong(), withoutRate(), null);
        assertEquals(0, n("1").compareTo(turbo.modelValue().orElseThrow()));
        assertFalse(Finding.contains(turbo.findings(), DerivativeCodes.DIVIDENDS_UNKNOWN));
    }

    @Test void inAScenarioADividendStopsCountingOnceItsExDayHasPassed() {
        ProductCandidate candidate = DerivativeFixtures.classicCandidate();
        Scenario flat = new Scenario("demo-flat-90d", null, List.of(new Scenario.Point(0, BigDecimal.ZERO), new Scenario.Point(90, BigDecimal.ZERO)), null, null);
        ScenarioResult without = analysis.run(candidate, DerivativeFixtures.inputs(), flat, n("1000"));
        carry.dividends((underlying, currency, after, until, knownAt) -> payment(LocalDate.of(2026, 3, 12), "3.00", false));
        ScenarioResult with = analysis.run(candidate, DerivativeFixtures.inputs(), flat, n("1000"));

        // Both are fitted to the same quote today, so day 0 agrees; the dividend case needs a higher volatility for that.
        assertTrue(with.values().get(0).positionValue().orElseThrow().sameValue(without.values().get(0).positionValue().orElseThrow()));
        BigDecimal before = with.values().get(9).positionValue().orElseThrow().amount();
        BigDecimal after = with.values().get(10).positionValue().orElseThrow().amount();
        assertTrue(after.subtract(before).compareTo(n("100")) > 0, "on the ex-day the path keeps the price, so the 3.00 no longer weigh on the call: "
                + before + " -> " + after);
        assertTrue(Finding.contains(with.findings(), DerivativeCodes.DIVIDENDS_APPLIED));
    }

    @Test void theModelVersionChangedWithTheNewInputs() {
        assertEquals("derivative-1.1.0", analysis.modelVersion());
    }
}
