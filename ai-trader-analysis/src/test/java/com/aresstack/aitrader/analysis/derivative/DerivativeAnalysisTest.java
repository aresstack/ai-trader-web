package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.derivative.DerivativeFixtures;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAssessment;
import com.aresstack.aitrader.domain.trading.derivative.ProductCandidate;
import com.aresstack.aitrader.domain.trading.derivative.ProductComparison;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Scenario;
import com.aresstack.aitrader.domain.trading.derivative.ScenarioResult;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static org.junit.jupiter.api.Assertions.*;

/** The derivative package against the shared synthetic fixtures, including acceptance cases B05 and B06. */
class DerivativeAnalysisTest {
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
    private final DerivativeAnalysis analysis = DerivativeModule.create(environment, new FixtureCosts(TradingFixtures.tariff()));

    // ── Payout (B05) ────────────────────────────────────────────

    @ParameterizedTest(name = "B05: bei {0} USD zahlt der Discount-Call {1} EUR")
    @CsvSource({"120, 0.001", "140, 0.001", "140.01, 0.001", "150, 0.80", "165, 2", "200, 2"})
    void usdDiscountCallPaysCappedDifferenceDividedByTheRateAndNeverLessThanTheMinimum(String underlying, String expected) {
        Money payout = analysis.payoutAtMaturity(TradingFixtures.usdDiscountCall(), n(underlying), n(TradingFixtures.USD_PER_EUR)).orElseThrow();
        assertEquals("EUR", payout.currency());
        assertEquals(0, n(expected).compareTo(payout.amount()), payout.toString());
    }

    @Test void minimumAmountInEuroIsNotConvertedAgain() {
        // 140.01 USD gives 0.001 USD times ratio, far below the minimum; the minimum stays 0.001 EUR at any rate.
        for (String rate : List.of("0.5", "1.25", "2")) {
            assertEquals(0, n("0.001").compareTo(analysis.payoutAtMaturity(TradingFixtures.usdDiscountCall(), n("130"), n(rate)).orElseThrow().amount()));
        }
    }

    @Test void payoutNeedsTheExchangeRateOnlyWhenCurrenciesDiffer() {
        assertTrue(analysis.payoutAtMaturity(TradingFixtures.usdDiscountCall(), n("150"), null).isEmpty());
        assertEquals(0, n("1").compareTo(analysis.payoutAtMaturity(TradingFixtures.discountCall(), n("100"), null).orElseThrow().amount()));
        assertEquals(0, n("2").compareTo(analysis.payoutAtMaturity(TradingFixtures.discountCall(), n("130"), null).orElseThrow().amount()));
    }

    @ParameterizedTest
    @CsvSource({"CLASSIC_CALL, 110, 1.0", "CLASSIC_CALL, 90, 0.001", "CLASSIC_PUT, 90, 1.0", "CLASSIC_PUT, 110, 0.001",
            "TURBO_LONG, 110, 1.0", "TURBO_LONG, 100, 0.001", "TURBO_SHORT, 90, 1.0", "TURBO_SHORT, 100, 0.001"})
    void otherVerifiedKindsPayTheirIntrinsicValue(ProductType type, String underlying, String expected) {
        DerivativeTerms terms = new DerivativeTerms(TradingFixtures.PRODUCT, type, Optional.empty(), "EUR", "EUR", n("100"), null,
                type.hasBarrier() ? n("100") : null, n("0.1"), LocalDate.of(2026, 6, 19), null, Money.eur("0.001"), false, false, "", Set.of(), "", TradingFixtures.NOW);
        assertEquals(0, n(expected).compareTo(analysis.payoutAtMaturity(terms, n(underlying), null).orElseThrow().amount()));
    }

    @Test void quantoAdjustedAndUnknownProductsHaveNoVerifiedModel() {
        DerivativeTerms base = TradingFixtures.usdDiscountCall();
        DerivativeTerms quanto = copy(base, base.type(), true, false);
        DerivativeTerms adjusted = copy(base, base.type(), false, true);
        DerivativeTerms unknown = copy(base, ProductType.UNKNOWN, false, false);
        DerivativeTerms certificate = copy(base, ProductType.OTHER_CERTIFICATE, false, false);
        assertTrue(analysis.modelGaps(base).isEmpty());
        for (DerivativeTerms terms : List.of(quanto, adjusted, unknown, certificate)) {
            assertTrue(Finding.anyBlocks(analysis.modelGaps(terms)), terms.toString());
            assertTrue(analysis.payoutAtMaturity(terms, n("150"), n("1.25")).isEmpty());
            assertEquals(Valuation.Calibration.NO_MODEL, analysis.value(terms, DerivativeFixtures.inputs("150", "0.3", "1.25"), null).calibration());
        }
        assertTrue(Finding.contains(analysis.modelGaps(quanto), DerivativeCodes.QUANTO));
        assertTrue(Finding.contains(analysis.modelGaps(adjusted), DerivativeCodes.ADJUSTED));
    }

    private static DerivativeTerms copy(DerivativeTerms t, ProductType type, boolean quanto, boolean adjusted) {
        return new DerivativeTerms(t.product(), type, t.underlying(), t.underlyingCurrency(), t.settlementCurrency(), t.strike(), t.cap(),
                t.barrier(), t.ratio(), t.valuationDate(), t.maturity(), t.minimumAmount(), quanto, adjusted, t.issuer(), t.unverified(), t.source(), t.collectedAt());
    }

    // ── Master data ─────────────────────────────────────────────

    @Test void readsTermsFromAMasterDataPage() {
        DerivativeTerms read = analysis.terms(DerivativeFixtures.usdDiscountCallSheet());
        DerivativeTerms expected = TradingFixtures.usdDiscountCall();
        assertEquals(ProductType.DISCOUNT_CALL, read.type());
        assertEquals(0, expected.strike().compareTo(read.strike()));
        assertEquals(0, expected.cap().compareTo(read.cap()));
        assertEquals(0, expected.ratio().compareTo(read.ratio()));
        assertEquals(expected.valuationDate(), read.valuationDate());
        assertEquals(expected.maturity(), read.maturity());
        assertEquals("USD", read.underlyingCurrency());
        assertEquals("EUR", read.settlementCurrency());
        assertTrue(expected.minimumAmount().sameValue(read.minimumAmount()));
        assertFalse(read.quanto());
        assertTrue(read.underlying().isEmpty(), "the underlying link comes from the data package");
        assertEquals(Set.of("underlyingCurrency"), read.unverified(), "the currency was taken from the strike cell, not stated on its own");
        assertEquals(0, n("0.80").compareTo(analysis.payoutAtMaturity(read, n("150"), n("1.25")).orElseThrow().amount()));
    }

    @Test void readsTermsFromAFinderRowAndMarksWhatItInferred() {
        DerivativeTerms terms = analysis.terms(FinderKind.WARRANTS, DerivativeFixtures.warrantHit()).orElseThrow();
        assertEquals(ProductType.CLASSIC_CALL, terms.type());
        assertEquals(0, n("25000").compareTo(terms.strike()));
        assertEquals(0, n("0.01").compareTo(terms.ratio()), "100 : 1 means one hundred pieces per underlying");
        assertEquals(LocalDate.of(2027, 12, 17), terms.maturity());
        assertTrue(terms.unverified().contains("valuationDate"));
        assertTrue(terms.unverified().contains("settlementCurrency"));
        assertNull(terms.minimumAmount(), "a term the row does not state stays unknown");
    }

    @Test void aRowThatNamesNoProductKindGivesNoTerms() {
        var cells = new java.util.LinkedHashMap<>(DerivativeFixtures.warrantHit().cells());
        cells.remove("Typ");
        var hit = new com.aresstack.aitrader.domain.finder.DerivativeHit("DEMO05", "", "", "", cells);
        assertTrue(analysis.terms(FinderKind.WARRANTS, hit).isEmpty());
        assertEquals(ProductType.OTHER_CERTIFICATE, analysis.terms(FinderKind.CERTIFICATES, hit).orElseThrow().type());
    }

    @Test void anUnreadablePageLeavesTermsEmptyAndWithoutModel() {
        var sheet = new com.aresstack.aitrader.domain.trading.data.ProductSheet(TradingFixtures.PRODUCT, java.util.Map.of("Hinweis", "n/a"), "Demo", "", TradingFixtures.NOW);
        DerivativeTerms terms = analysis.terms(sheet);
        assertNull(terms.strike());
        assertNull(terms.ratio());
        assertTrue(Finding.anyBlocks(analysis.modelGaps(terms)));
    }

    // ── Valuation ───────────────────────────────────────────────

    @Test void fitsTheVolatilityToTheObservedQuote() {
        ProductCandidate candidate = DerivativeFixtures.ladder().get(2);
        Valuation valuation = analysis.value(candidate.terms(), DerivativeFixtures.inputs(DerivativeFixtures.SPOT, null, null), candidate.quote());
        assertEquals(Valuation.Calibration.CALIBRATED, valuation.calibration());
        assertEquals(0.30, valuation.impliedVolatility().orElseThrow().doubleValue(), 0.02);
        assertEquals(0.92, valuation.modelValue().orElseThrow().doubleValue(), 0.0005);
        assertEquals(0, valuation.deviationFromMid().orElseThrow().signum());
        assertEquals(0, n("1").compareTo(valuation.intrinsic().orElseThrow()));
        assertEquals(0, n("2").compareTo(valuation.maxPayout().orElseThrow()));
        assertEquals(0, n("99.3").compareTo(valuation.breakEvenUnderlying().orElseThrow()), "strike 90 plus ask 0.93 divided by ratio 0.1");
        assertTrue(valuation.omega().isPresent());
        assertEquals(analysis.modelVersion(), valuation.modelVersion());
    }

    @Test void withoutQuoteTheGivenVolatilityIsUsedUncalibrated() {
        Valuation valuation = analysis.value(DerivativeFixtures.classicCandidate().terms(), DerivativeFixtures.inputs(), null);
        assertEquals(Valuation.Calibration.UNCALIBRATED, valuation.calibration());
        assertEquals(0.8841, valuation.modelValue().orElseThrow().doubleValue(), 0.001);
        assertTrue(valuation.deviationFromMid().isEmpty());
        assertTrue(valuation.breakEvenUnderlying().isEmpty(), "no ask, no break-even");
        assertEquals(0.56, valuation.delta().orElseThrow().doubleValue() * 10, 0.03);
    }

    @Test void withoutVolatilityOnlyFiguresThatNeedNoneAreFilled() {
        Valuation valuation = analysis.value(TradingFixtures.discountCall(), DerivativeFixtures.inputs("100", null, null), null);
        assertEquals(Valuation.Calibration.INPUTS_MISSING, valuation.calibration());
        assertTrue(Finding.contains(valuation.findings(), Finding.Codes.VOLATILITY_MISSING));
        assertTrue(valuation.modelValue().isEmpty());
        assertTrue(valuation.omega().isEmpty());
        assertEquals(0, n("1").compareTo(valuation.intrinsic().orElseThrow()));
        assertEquals(0, n("2").compareTo(valuation.maxPayout().orElseThrow()));
    }

    @Test void withoutExchangeRateNoEuroFigureIsInvented() {
        Valuation valuation = analysis.value(TradingFixtures.usdDiscountCall(), DerivativeFixtures.inputs("150", "0.3", null), null);
        assertEquals(Valuation.Calibration.INPUTS_MISSING, valuation.calibration());
        assertTrue(Finding.contains(valuation.findings(), Finding.Codes.FX_MISSING));
        assertTrue(valuation.modelValue().isEmpty());
        assertTrue(valuation.intrinsic().isEmpty());
        assertTrue(valuation.maxPayout().isEmpty());
    }

    @Test void aQuoteNoVolatilityExplainsIsImplausible() {
        ProductCandidate candidate = DerivativeFixtures.candidate(TradingFixtures.discountCall(), "2.40", "2.42");
        Valuation valuation = analysis.value(candidate.terms(), DerivativeFixtures.inputs(), candidate.quote());
        assertEquals(Valuation.Calibration.IMPLAUSIBLE, valuation.calibration());
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.CALIBRATION_IMPLAUSIBLE));
        assertTrue(Finding.contains(valuation.findings(), DerivativeCodes.ASK_ABOVE_MAX_PAYOUT));
        assertTrue(valuation.breakEvenUnderlying().isEmpty(), "above the cap nothing pays the ask back");
        assertTrue(valuation.deviationFromMid().orElseThrow().signum() < 0);
    }

    @Test void theExchangeRateScalesAUsdProduct() {
        DerivativeTerms terms = TradingFixtures.usdDiscountCall();
        double atParity = analysis.value(terms, DerivativeFixtures.inputs("150", "0.3", "1"), null).modelValue().orElseThrow().doubleValue();
        double atRate = analysis.value(terms, DerivativeFixtures.inputs("150", "0.3", "1.25"), null).modelValue().orElseThrow().doubleValue();
        assertEquals(atParity / 1.25, atRate, 0.0002);
    }

    // ── Scenarios (B06) ─────────────────────────────────────────

    @Test void b06_turboEndsAtItsBarrierWhileTheDiscountCallLivesOn() {
        Scenario path = DerivativeFixtures.dipBelowBarrier();
        ProductCandidate turbo = DerivativeFixtures.candidate(TradingFixtures.turboLong(), "1.00", "1.01");
        ProductCandidate discount = DerivativeFixtures.candidate(TradingFixtures.discountCall(), "0.94", "0.96");

        ScenarioResult ended = analysis.run(turbo, DerivativeFixtures.inputs(), path, n("1000"));
        assertTrue(ended.terminated());
        assertTrue(Finding.contains(ended.findings(), DerivativeCodes.KNOCKED_OUT));
        Money atEnd = ended.values().get(ended.values().size() - 1).positionValue().orElseThrow();
        assertTrue(atEnd.sameValue(Money.eur("1.00")), "after the barrier only the minimum amount is left, whatever the recovery: " + atEnd);
        assertTrue(ended.recoveryDay().isEmpty());
        assertTrue(ended.resultAtTarget().orElseThrow().signum() < 0);
        assertTrue(ended.values().get(4).positionValue().orElseThrow().amount().compareTo(n("1")) > 0, "day 4 is still above the barrier");
        assertTrue(ended.values().get(5).positionValue().orElseThrow().sameValue(Money.eur("1.00")), "day 5 touches 88 and ends the product");

        ScenarioResult alive = analysis.run(discount, DerivativeFixtures.inputs(), path, n("1000"));
        assertFalse(alive.terminated());
        assertFalse(Finding.contains(alive.findings(), DerivativeCodes.KNOCKED_OUT));
        assertTrue(alive.resultAtTarget().orElseThrow().signum() > 0, "the discount call takes part in the recovery");
        assertTrue(alive.recoveryDay().isPresent());
        assertTrue(alive.valueAtLow().orElseThrow().compareTo(Money.eur("960")) < 0);
    }

    @Test void standardScenariosCoverBasePathDelayedDipAndShocksApartAndCombined() {
        ValuationProfile profile = DerivativeFixtures.profile();
        List<String> withoutFx = analysis.standardScenarios(profile, DerivativeFixtures.inputs()).stream().map(Scenario::id).toList();
        assertEquals(List.of("base-21d", "dip-3pct-14d-delay", "dip-vol-minus5"), withoutFx);
        List<Scenario> withFx = analysis.standardScenarios(profile, DerivativeFixtures.inputs("100", "0.3", "1.25"));
        assertEquals(List.of("base-21d", "dip-3pct-14d-delay", "dip-vol-minus5", "dip-fx-plus5", "dip-vol-fx"), withFx.stream().map(Scenario::id).toList());
        Scenario dip = withFx.get(1);
        assertEquals(35, dip.lastDay(), "21 days plus 14 days delay");
        assertEquals(0, n("-3").compareTo(dip.path().get(1).changePercent()));
        assertEquals(0, n("8").compareTo(dip.path().get(2).changePercent()));
        assertTrue(analysis.standardScenarios(profile, new MarketInputs(com.aresstack.aitrader.domain.trading.Sourced.unavailable("", "fehlt"), null, null, null, TradingFixtures.NOW)).isEmpty());
    }

    @Test void delayedDipReportsLowRecoveryAndLossWithoutRecovery() {
        ProductCandidate candidate = DerivativeFixtures.classicCandidate();
        List<Scenario> scenarios = analysis.standardScenarios(DerivativeFixtures.profile(), DerivativeFixtures.inputs());
        ScenarioResult base = analysis.run(candidate, DerivativeFixtures.inputs(), scenarios.get(0), n("2000"));
        ScenarioResult dip = analysis.run(candidate, DerivativeFixtures.inputs(), scenarios.get(1), n("2000"));
        ScenarioResult dipVol = analysis.run(candidate, DerivativeFixtures.inputs(), scenarios.get(2), n("2000"));

        assertEquals(22, base.values().size(), "one value per day");
        assertTrue(base.resultAtTarget().orElseThrow().signum() > 0);
        assertTrue(dip.valueAtLow().orElseThrow().compareTo(Money.eur("1780")) < 0, "below the purchase volume of 1,780");
        assertTrue(dip.interimLoss().orElseThrow().signum() > 0);
        int recovery = dip.recoveryDay().orElseThrow();
        assertTrue(recovery > 14 && recovery <= 35, "recovery comes after the low: day " + recovery);
        assertTrue(dip.lossWithoutRecovery().orElseThrow().compareTo(dip.interimLoss().orElseThrow()) >= 0, "staying at the low costs time value on top");
        assertTrue(dip.resultAtTarget().orElseThrow().compareTo(base.resultAtTarget().orElseThrow()) < 0, "the same target two weeks later is worth less");
        assertTrue(dipVol.resultAtTarget().orElseThrow().compareTo(dip.resultAtTarget().orElseThrow()) < 0, "a classic call loses with falling volatility");
        assertTrue(Finding.contains(dip.findings(), DerivativeCodes.CONDITIONAL));
        // Purchase 2,000 x 0.89 = 1,780 plus 3.90; a sale from 1,000 EUR volume is free in the demo tariff.
        Money day0 = base.values().get(0).positionValue().orElseThrow();
        assertTrue(day0.sameValue(Money.eur("1740.00")), "day 0 is worth the bid: " + day0);
        assertTrue(base.interimLoss().orElseThrow().sameValue(Money.eur("43.90")), base.interimLoss().toString());
    }

    @Test void currencyShockIsReportedApartAndCombined() {
        ProductCandidate candidate = DerivativeFixtures.candidate(TradingFixtures.usdDiscountCall(), "0.85", "0.87");
        MarketInputs inputs = DerivativeFixtures.inputs("150", null, "1.25");
        ValuationProfile profile = new ValuationProfile(n("162"), 21, Money.eur("50"), Money.eur("2000"), null, 14, "", null);
        List<Scenario> scenarios = analysis.standardScenarios(profile, inputs);
        List<Money> results = new ArrayList<>();
        for (Scenario scenario : scenarios) results.add(analysis.run(candidate, inputs, scenario, n("1500")).resultAtTarget().orElseThrow());
        assertTrue(results.get(3).compareTo(results.get(1)) < 0, "more USD per EUR makes the USD payout worth less");
        assertTrue(results.get(4).compareTo(results.get(2)) < 0);
        assertNotEquals(results.get(2).amount(), results.get(1).amount());

        ScenarioResult euro = analysis.run(DerivativeFixtures.classicCandidate(), DerivativeFixtures.inputs(), scenarios.get(3), n("1500"));
        assertTrue(Finding.contains(euro.findings(), DerivativeCodes.FX_NOT_NEEDED));
    }

    @Test void pathBeyondTheValuationDateSettlesAtThePayout() {
        ProductCandidate candidate = DerivativeFixtures.candidate(DerivativeFixtures.discountCall("S010", "90", "110", LocalDate.of(2026, 3, 12)), "0.99", "1.00");
        Scenario path = new Scenario("demo-up", null, List.of(new Scenario.Point(0, BigDecimal.ZERO), new Scenario.Point(20, n("20"))), null, null);
        ScenarioResult result = analysis.run(candidate, DerivativeFixtures.inputs(), path, n("1000"));
        assertTrue(Finding.contains(result.findings(), DerivativeCodes.SETTLED_ON_PATH));
        // Day 10: underlying 110, payout (110 - 90) x 0.1 = 2.00; later moves change nothing.
        assertTrue(result.values().get(10).positionValue().orElseThrow().sameValue(Money.eur("2000")));
        assertTrue(result.values().get(20).positionValue().orElseThrow().sameValue(Money.eur("2000")));
        assertTrue(result.resultAtTarget().orElseThrow().sameValue(Money.eur("996.10")), "payout 2,000 minus purchase 1,000 and 3.90 fee, no sale fee");
    }

    @Test void unknownFeesGiveGrossFiguresAndSayThatTheyAreNotFree() {
        DerivativeAnalysis withoutTariff = DerivativeModule.create(environment, CostPlanning.unavailable("kein Tarif"));
        Scenario base = withoutTariff.standardScenarios(DerivativeFixtures.profile(), DerivativeFixtures.inputs()).get(0);
        ScenarioResult result = withoutTariff.run(DerivativeFixtures.classicCandidate(), DerivativeFixtures.inputs(), base, n("2000"));
        assertTrue(Finding.contains(result.findings(), DerivativeCodes.GROSS_ONLY));
        assertTrue(result.interimLoss().orElseThrow().sameValue(Money.eur("40.00")), "spread only: " + result.interimLoss());
    }

    @Test void missingVolatilityLeavesValuesBeforeTheValuationDateEmpty() {
        ProductCandidate candidate = DerivativeFixtures.candidate(TradingFixtures.discountCall(), "2.40", "2.42");
        Scenario base = analysis.standardScenarios(DerivativeFixtures.profile(), DerivativeFixtures.inputs()).get(0);
        ScenarioResult result = analysis.run(candidate, DerivativeFixtures.inputs("100", null, null), base, n("100"));
        assertTrue(Finding.contains(result.findings(), Finding.Codes.VOLATILITY_MISSING));
        assertTrue(result.values().stream().allMatch(value -> value.positionValue().isEmpty()));
        assertTrue(result.resultAtTarget().isEmpty());
    }

    // ── Maturity comparison ─────────────────────────────────────

    private List<ProductCandidate> all() {
        List<ProductCandidate> candidates = new ArrayList<>(DerivativeFixtures.ladder());
        candidates.add(DerivativeFixtures.classicCandidate());
        candidates.add(DerivativeFixtures.deepCandidate());
        candidates.add(DerivativeFixtures.turboCandidate());
        return candidates;
    }

    private static ProductAssessment of(ProductComparison comparison, String id) {
        return comparison.assessments().stream().filter(a -> a.candidate().terms().product().instrumentId().equals("DEMO-" + id)).findFirst().orElseThrow();
    }

    @Test void sortsRealProductsIntoTheSixTermGroupsAndShowsTheDistanceToTheTarget() {
        ProductComparison comparison = analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs());
        int[] buckets = ValuationProfile.MATURITY_BUCKETS;
        String[] ids = {"L030", "L090", "L180", "L365", "L540", "L730"};
        long[] days = {46, 109, 200, 382, 564, 746};
        for (int i = 0; i < ids.length; i++) {
            ProductAssessment assessment = of(comparison, ids[i]);
            assertEquals(buckets[i], assessment.maturityBucket(), ids[i]);
            assertEquals(days[i] - 21, assessment.daysFromTarget(), ids[i]);
            assertTrue(assessment.qualifies(), ids[i] + " " + assessment.rejections());
            assertTrue(assessment.comparable(), ids[i]);
            assertEquals(0, n("-10").compareTo(assessment.strikeDistancePercent().orElseThrow()));
            assertEquals(0, n("0.02").compareTo(assessment.spread().orElseThrow()));
        }
        assertEquals(3, comparison.inBucket(180).size());
        assertEquals(TradingFixtures.NOW, comparison.frozenAt());
        assertEquals(analysis.modelVersion(), comparison.modelVersion());
        assertTrue(Finding.contains(of(comparison, "L030").hints(), DerivativeCodes.REFERENCE));
    }

    @Test void marksProductsThatDifferInMoreThanTheTerm() {
        ProductComparison comparison = analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs());
        ProductAssessment classic = of(comparison, "C180");
        ProductAssessment deep = of(comparison, "D180");
        assertFalse(classic.comparable());
        assertFalse(deep.comparable());
        assertTrue(classic.hints().stream().anyMatch(h -> h.code().equals(DerivativeCodes.NOT_COMPARABLE) && h.message().contains("Produktart")));
        assertTrue(deep.hints().stream().anyMatch(h -> h.code().equals(DerivativeCodes.NOT_COMPARABLE) && h.message().contains("Basispreis")));
        assertTrue(classic.qualifies(), "not comparable is a hint, not a rejection: " + classic.rejections());
    }

    @Test void rejectsWithReasons() {
        ProductComparison comparison = analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs());
        ProductAssessment turbo = of(comparison, "T001");
        assertFalse(turbo.qualifies());
        assertTrue(Finding.contains(turbo.rejections(), DerivativeCodes.TYPE_NOT_ALLOWED));

        ValuationProfile longBuffer = new ValuationProfile(n("108"), 21, Money.eur("50"), Money.eur("2000"), null, 60, "", null);
        ProductComparison buffered = analysis.compare(longBuffer, all(), DerivativeFixtures.inputs());
        assertTrue(Finding.contains(of(buffered, "L030").rejections(), DerivativeCodes.TERM_TOO_SHORT));
        assertTrue(Finding.contains(of(buffered, "L090").hints(), DerivativeCodes.REFERENCE));

        ValuationProfile turboAllowed = new ValuationProfile(n("108"), 21, Money.eur("50"), Money.eur("2000"), null, 14, "", Set.of(ProductType.TURBO_LONG));
        ProductAssessment allowed = of(analysis.compare(turboAllowed, all(), DerivativeFixtures.inputs()), "T001");
        assertTrue(allowed.scenarios().stream().anyMatch(ScenarioResult::terminated), "the 3 % dip touches the barrier at 97.50");
        assertTrue(Finding.contains(allowed.hints(), DerivativeCodes.KNOCKED_OUT));

        ProductCandidate stale = new ProductCandidate(DerivativeFixtures.ladder().get(1).terms(),
                TradingFixtures.staleQuote(DerivativeFixtures.ladder().get(1).quote().listing(), "0.94", "0.96"), null, null, null);
        assertTrue(Finding.contains(analysis.compare(DerivativeFixtures.profile(), List.of(stale), DerivativeFixtures.inputs()).assessments().get(0).rejections(),
                Finding.Codes.DATA_STALE));
    }

    @Test void sizesEveryProductForTheSameGoalAndPrefersTheSmallerWorstLoss() {
        ProductComparison comparison = analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs());
        ProductAssessment preferred = comparison.preferred().orElseThrow();
        assertTrue(preferred.qualifies());
        for (ProductAssessment assessment : comparison.assessments()) {
            if (!assessment.qualifies()) continue;
            BigDecimal quantity = assessment.chosenQuantity().orElseThrow();
            assertEquals(assessment.minTargetQuantity().orElseThrow(), quantity);
            assertTrue(quantity.compareTo(assessment.maxQuantity().orElseThrow()) <= 0);
            assertTrue(assessment.targetResult().orElseThrow().compareTo(Money.eur("50")) >= 0, assessment.targetResult().toString());
            assertTrue(assessment.stake().orElseThrow().amount().add(n("3.90")).compareTo(n("2000")) <= 0);
            assertTrue(preferred.worstScenarioLoss().orElseThrow().compareTo(assessment.worstScenarioLoss().orElseThrow()) <= 0);
            assertEquals(3, assessment.scenarios().size());
            assertEquals(2, assessment.fees().size());
            // One piece less misses the goal: the quantity is the smallest that reaches it.
            ScenarioResult less = analysis.run(assessment.candidate(), DerivativeFixtures.inputs(), assessment.scenarios().get(0).scenario(), quantity.subtract(BigDecimal.ONE));
            assertTrue(less.resultAtTarget().orElseThrow().compareTo(Money.eur("50")) < 0, assessment.candidate().terms().product().key());
        }
    }

    @Test void stressLimitAndQuotedSizeCapTheQuantity() {
        ValuationProfile tight = new ValuationProfile(n("108"), 21, Money.eur("5"), Money.eur("2000"), Money.eur("30"), 14, "", null);
        ProductAssessment limited = of(analysis.compare(tight, List.of(DerivativeFixtures.classicCandidate()), DerivativeFixtures.inputs()), "C180");
        BigDecimal max = limited.maxQuantity().orElseThrow();
        assertTrue(max.compareTo(n("2000")) < 0, "the budget alone would buy more: " + max);
        ScenarioResult worst = analysis.run(limited.candidate(), DerivativeFixtures.inputs(),
                analysis.standardScenarios(tight, DerivativeFixtures.inputs()).get(2), max);
        assertTrue(worst.lossWithoutRecovery().orElseThrow().compareTo(Money.eur("30")) <= 0);

        ProductCandidate thin = new ProductCandidate(DerivativeFixtures.classicCandidate().terms(),
                new com.aresstack.aitrader.domain.trading.data.QuoteSnapshot(DerivativeFixtures.classicCandidate().quote().listing(), TradingFixtures.price("0.87"),
                        TradingFixtures.price("0.89"), null, TradingFixtures.price("5000"), TradingFixtures.price("300")), BigDecimal.ONE, BigDecimal.ONE, null);
        ProductAssessment capped = analysis.compare(DerivativeFixtures.profile(), List.of(thin), DerivativeFixtures.inputs()).assessments().get(0);
        assertEquals(0, n("300").compareTo(capped.maxQuantity().orElseThrow()));
        assertTrue(Finding.contains(capped.hints(), DerivativeCodes.SIZE_CAPPED_BY_QUOTE));
    }

    @Test void aGoalBeyondTheBudgetIsStatedInEuroAndNothingIsAddedSilently() {
        ValuationProfile greedy = new ValuationProfile(n("108"), 21, Money.eur("5000"), Money.eur("500"), null, 14, "", null);
        ProductAssessment assessment = of(analysis.compare(greedy, DerivativeFixtures.ladder(), DerivativeFixtures.inputs()), "L180");
        assertFalse(assessment.qualifies());
        Finding gap = assessment.rejections().stream().filter(f -> f.code().equals(DerivativeCodes.TARGET_NEEDS_MORE)).findFirst().orElseThrow();
        assertTrue(gap.message().contains("EUR"), gap.message());
        assertEquals(assessment.maxQuantity().orElseThrow(), assessment.chosenQuantity().orElseThrow(), "figures are shown for what the budget allows");
        assertTrue(assessment.minTargetQuantity().orElseThrow().compareTo(assessment.maxQuantity().orElseThrow()) > 0);
    }

    @Test void noMatchIsAValidResult() {
        ValuationProfile below = new ValuationProfile(n("95"), 21, Money.eur("50"), Money.eur("2000"), null, 14, "", null);
        ProductComparison comparison = analysis.compare(below, DerivativeFixtures.ladder(), DerivativeFixtures.inputs());
        assertTrue(comparison.preferred().isEmpty());
        assertTrue(Finding.contains(comparison.findings(), DerivativeCodes.NO_MATCH));
        assertEquals(6, comparison.assessments().size());
        assertTrue(comparison.assessments().stream().noneMatch(ProductAssessment::qualifies));
        assertTrue(Finding.contains(analysis.compare(below, List.of(), DerivativeFixtures.inputs()).findings(), DerivativeCodes.NO_MATCH));
    }

    @Test void sameInputsGiveTheSameComparison() {
        assertEquals(analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs()),
                analysis.compare(DerivativeFixtures.profile(), all(), DerivativeFixtures.inputs()));
    }
}
