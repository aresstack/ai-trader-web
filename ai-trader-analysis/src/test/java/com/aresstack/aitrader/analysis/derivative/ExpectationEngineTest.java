package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.finder.KeyFigures;
import com.aresstack.aitrader.application.finder.Payoff;
import com.aresstack.aitrader.application.finder.PriceVerdict;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The answers a beginner needs for every product kind: right, nothing happens, wrong; all on invented products at a price of 100. */
class ExpectationEngineTest {
    private static final double VOLATILITY = 0.25;
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final LocalDate END = TODAY.plusDays(200);
    /** The share rises by 10 % in three months; 1,000 EUR, at most 300 EUR of them lost. */
    private static final Expectation RISE = new Expectation(View.RISES, n("110"), 91, Money.eur("1000"), Money.eur("300"));
    private static final Expectation SIDEWAYS = new Expectation(View.SIDEWAYS, n("100"), 91, Money.eur("1000"), Money.eur("300"));
    private static final Expectation FALL = new Expectation(View.FALLS, n("90"), 91, Money.eur("1000"), Money.eur("300"));

    private final DerivativeAnalysis analysis = DerivativeModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()),
            new FixtureCosts(tariff()));

    // ── Every kind gets an answer ───────────────────────────────

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ProductType.class, mode = EnumSource.Mode.EXCLUDE, names = {"OTHER_CERTIFICATE", "UNKNOWN"})
    void everyKindIsAnsweredFromItsQuoteAlone(ProductType type) {
        DerivativeTerms terms = terms(type);
        double value = value(terms);
        List<Finding> findings = new ArrayList<>();
        Expectation expectation = type.gainsWhenUnderlyingRises() ? RISE : FALL;
        ProductAnswer answer = analysis.answer(terms, bid(value), ask(value), inputs(), expectation, findings).orElseThrow(() -> new AssertionError(findings.toString()));
        assertTrue(answer.quantity().signum() > 0);
        assertTrue(answer.invested().amount().compareTo(n("1000")) <= 0, "the stake is a limit: " + answer.invested());
        assertTrue(answer.atTarget().result().compareTo(answer.against5().result()) > 0, "right is better than wrong");
        assertTrue(answer.against5().result().compareTo(answer.against10().result()) >= 0, "a larger mistake costs more");
        assertTrue(answer.badCaseLoss().compareTo(Money.eur("300")) <= 0, "the loss limit holds: " + answer.badCaseLoss());
        assertTrue(answer.largestLoss().compareTo(answer.invested().plus(answer.fees().orElseThrow())) <= 0 && answer.largestLoss().compareTo(answer.badCaseLoss()) >= 0,
                answer.largestLoss() + " / " + answer.badCaseLoss());
        assertTrue(answer.fees().isPresent());
        assertEquals(type.gainsWhenUnderlyingRises(), answer.leverage().signum() > 0, "leverage " + answer.leverage());
        if (PricingModel.needsVolatility(type)) {
            assertTrue(answer.volatilityCalculated());
            // A price that hardly depends on the volatility does not reveal it exactly.
            assertEquals(VOLATILITY, answer.impliedVolatility().orElseThrow().doubleValue(), 0.04, "the price was made with this volatility");
        } else {
            assertTrue(answer.impliedVolatility().isEmpty());
        }
        // Buying and selling at once costs the spread and both fees.
        ProductCurve curve = analysis.curve(terms, bid(value), ask(value), inputs(), new ArrayList<>()).orElseThrow();
        assertEquals(bid(value).add(ask(value)).doubleValue() / 2, curve.worth(100, 0), value * 1e-3, "today at today's price the curve is the quote");
    }

    // ── Whether the price is high ───────────────────────────────

    /** Whoever buys a certificate sells fluctuation: with much of it in the price the certificate is cheap. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"CLASSIC_CALL,DEAR,CHEAP", "CLASSIC_PUT,DEAR,CHEAP", "DISCOUNT_CERTIFICATE,CHEAP,DEAR", "BONUS_CERTIFICATE,CHEAP,DEAR", "REVERSE_CONVERTIBLE,CHEAP,DEAR"})
    void muchFluctuationInThePriceIsDearForSomeAndCheapForOthers(ProductType type, Level much, Level little) {
        ProductAnswer answer = answer(terms(type), type.gainsWhenUnderlyingRises() ? RISE : FALL);
        PriceVerdict calm = PriceVerdict.of(answer, usually(VOLATILITY * 0.6), TODAY).orElseThrow(), restless = PriceVerdict.of(answer, usually(VOLATILITY * 1.6), TODAY).orElseThrow();
        assertEquals(much, calm.level(), calm.explanation());
        assertEquals(little, restless.level(), restless.explanation());
        assertEquals(Level.USUAL, PriceVerdict.of(answer, usually(VOLATILITY), TODAY).orElseThrow().level());
        assertEquals(much == Level.CHEAP, calm.explanation().contains("durch viel Schwankung billiger"), calm.explanation());
        assertTrue(PriceVerdict.of(answer, null, TODAY).isEmpty());
    }

    private static VolatilityProfile usually(double volatility) {
        return new VolatilityProfile("DEMO", TODAY, List.of(new VolatilityProfile.Span(120, volatility, volatility * 0.9, volatility, volatility * 1.1, 0.5, 250)));
    }

    // ── The numbers behind the answers ──────────────────────────

    @Test void aCallAnswersWithTheMoneyItCosts() {
        DerivativeTerms call = terms(ProductType.CLASSIC_CALL);
        double value = value(call);
        ProductAnswer answer = answer(call, RISE);
        double pieces = answer.quantity().doubleValue();
        double sale = 0.1 * com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath.call(110, 100, VOLATILITY, 0, 0, (200 - 91) / 365.0) - 0.01;
        assertEquals(sale, answer.atTarget().price().doubleValue(), 0.002);
        double volume = pieces * sale;
        double expected = volume - (volume >= 1000 ? 0 : 3.90) - pieces * ask(value).doubleValue() - 3.90;
        assertEquals(expected, answer.atTarget().result().amount().doubleValue(), pieces * 0.003);
        assertEquals(0.02 * pieces, answer.spreadCost().amount().doubleValue(), 0.01);
        assertTrue(answer.lossPerDay().signum() > 0, "a call loses value while nothing happens");
        assertTrue(answer.unchanged().result().signum() < 0);
        double breakEven = answer.breakEven().orElseThrow().doubleValue();
        assertTrue(breakEven > 100 && breakEven < 108, "break-even " + breakEven);
        assertTrue(answer.suitable());
        assertTrue(answer.quantity().multiply(answer.ask()).compareTo(n("1000")) < 0, "the loss limit makes the purchase smaller than the stake");
        Valuation.Greeks greeks = answer.greeks().orElseThrow();
        assertTrue(greeks.delta().signum() > 0 && greeks.gamma().signum() > 0 && greeks.vega().signum() > 0 && greeks.theta().signum() < 0, greeks.toString());
    }

    @Test void theShareItselfIsTheYardstick() {
        ProductAnswer share = answer(terms(ProductType.UNDERLYING), RISE);
        assertEquals(1, share.leverage().doubleValue(), 1e-6);
        assertEquals(0, share.lossPerDay().signum());
        // 9 pieces at 100.01 (bid 99.99): 110 brings 9 x 10 less spread and two fees.
        assertEquals("9", share.quantity().toPlainString());
        assertEquals(9 * (109.99 - 100.01) - 7.80, share.atTarget().result().amount().doubleValue(), 0.02);
        assertTrue(share.barrierDistance().isEmpty());
    }

    @Test void aKnockOutProductEndsInTheBadCaseAndStatesItsDistance() {
        DerivativeTerms near = terms(ProductType.TURBO_LONG, "92", null, "92", CertificateTerms.NONE, null);
        ProductAnswer answer = answer(near, RISE);
        assertEquals(0.08, answer.barrierDistance().orElseThrow().doubleValue(), 1e-9);
        assertTrue(answer.against10().ended());
        assertFalse(answer.against5().ended());
        assertEquals(0, answer.against10().price().signum());
        assertTrue(answer.badCaseLoss().compareTo(Money.eur("300")) <= 0);
        assertTrue(answer.lossPerDay().signum() > 0, "financing costs a little every day");
        ProductAnswer far = answer(terms(ProductType.TURBO_LONG, "75", null, "75", CertificateTerms.NONE, null), RISE);
        assertFalse(far.against10().ended());
        assertTrue(far.score() > answer.score(), "a barrier inside the usual fluctuation is no better choice: " + far.score() + " / " + answer.score());
    }

    @Test void sidewaysProductsGainWhileNothingHappens() {
        for (ProductType type : List.of(ProductType.DISCOUNT_CERTIFICATE, ProductType.BONUS_CERTIFICATE, ProductType.REVERSE_CONVERTIBLE, ProductType.EXPRESS_CERTIFICATE)) {
            ProductAnswer answer = answer(terms(type), SIDEWAYS);
            assertTrue(answer.unchanged().gain(), type.label() + ": " + answer.unchanged());
            assertTrue(answer.lossPerDay().signum() < 0, type.label() + " gains with time: " + answer.lossPerDay());
            assertEquals(Fit.SUITABLE, answer.fit(), type.label());
        }
        ProductAnswer call = answer(terms(ProductType.CLASSIC_CALL), SIDEWAYS);
        assertEquals(Fit.NO_GAIN, call.fit());
        ProductAnswer discount = answer(terms(ProductType.DISCOUNT_CERTIFICATE), SIDEWAYS);
        assertEquals(List.of(ProductType.DISCOUNT_CERTIFICATE, ProductType.CLASSIC_CALL),
                analysis.ranked(List.of(call, discount)).stream().map(answer -> answer.terms().type()).toList());
    }

    @Test void aProductThatEndsTooEarlySaysSo() {
        DerivativeTerms early = terms(ProductType.CLASSIC_CALL, "100", null, null, CertificateTerms.NONE, TODAY.plusDays(40));
        ProductAnswer answer = answer(early, RISE);
        assertEquals(Fit.ENDS_BEFORE, answer.fit());
        assertEquals("läuft vorher aus", answer.fit().label());
    }

    @Test void aProtectedCertificateCanLoseOnlyThePartAboveItsProtection() {
        ProductAnswer answer = answer(terms(ProductType.CAPITAL_PROTECTION), RISE);
        assertTrue(answer.largestLoss().amount().doubleValue() < answer.invested().amount().doubleValue() * 0.12, answer.largestLoss() + " of " + answer.invested());
    }

    @Test void aLargePieceIsSaidToBeTooLarge() {
        ProductAnswer answer = answer(terms(ProductType.UNDERLYING), new Expectation(View.RISES, n("115"), 91, Money.eur("60"), null));
        assertEquals("1", answer.quantity().toPlainString());
        assertEquals(Fit.TOO_LARGE, answer.fit());
    }

    // ── With a stop ─────────────────────────────────────────────

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ProductType.class, names = {"CLASSIC_CALL", "DISCOUNT_CALL", "TURBO_LONG", "FACTOR_LONG", "DISCOUNT_CERTIFICATE", "BONUS_CERTIFICATE",
            "UNDERLYING", "CLASSIC_PUT", "TURBO_SHORT"})
    void aStopDecidesHowManyPiecesFit(ProductType type) {
        boolean rises = type.gainsWhenUnderlyingRises();
        Expectation open = rises ? RISE : FALL;
        Expectation guarded = open.withMoney(Money.eur("1000"), Money.eur("60")).withStop(n(rises ? "96" : "104"));
        ProductAnswer answer = answer(terms(type), guarded);
        assertEquals(0, answer.atStop().orElseThrow().underlying().compareTo(guarded.stop()));
        assertSame(answer.atStop().get(), answer.badCase());
        assertTrue(answer.badCaseLoss().compareTo(Money.eur("60")) <= 0 || answer.fit() == Fit.TOO_LARGE, type + " " + answer.badCaseLoss());
        // One more piece would break a limit.
        BigDecimal more = answer.quantity().add(BigDecimal.ONE);
        double perPiece = answer.ask().subtract(answer.atStop().get().price()).doubleValue();
        boolean stakeFull = more.multiply(answer.ask()).compareTo(n("1000")) > 0;
        assertTrue(stakeFull || more.doubleValue() * perPiece + answer.fees().orElseThrow().amount().doubleValue() > 60 - 0.01, type + ": " + answer.quantity());
        // Neither a sale at once nor one on the last day costs more than the answer says.
        ProductCurve curve = curve(terms(type));
        double worst = Math.min(curve.sale(guarded.stop().doubleValue(), 0, 0, false), curve.sale(guarded.stop().doubleValue(), 91, 0, false));
        assertEquals(worst, answer.atStop().get().price().doubleValue(), 0.0001, type.label());
        assertTrue(answer(terms(type), open).atStop().isEmpty());
    }

    @Test void aStopBeforeTheBarrierSavesAKnockOutProduct() {
        DerivativeTerms turbo = terms(ProductType.TURBO_LONG, "92", null, "92", CertificateTerms.NONE, null);
        ProductAnswer guarded = answer(turbo, RISE.withStop(n("95")));
        assertFalse(guarded.atStop().orElseThrow().ended());
        assertTrue(guarded.against10().ended());
        ProductAnswer late = answer(turbo, RISE.withStop(n("90")));
        assertTrue(late.atStop().orElseThrow().ended(), "the barrier comes before the stop");
        assertTrue(guarded.quantity().compareTo(late.quantity()) > 0);
        assertThrows(IllegalArgumentException.class, () -> RISE.withStop(n("111")));
        assertThrows(IllegalArgumentException.class, () -> FALL.withStop(n("89")));
    }

    @Test void theDeltaIsTheOneListsShow() {
        ProductAnswer call = answer(terms(ProductType.CLASSIC_CALL), RISE);
        double expected = 0.5 + 0.5 * 0.0738; // d1 of a call at the money, volatility 25 %, 200 days
        assertEquals(expected, call.delta().orElseThrow().doubleValue(), 0.01);
        assertEquals(-1, answer(terms(ProductType.TURBO_SHORT), FALL).delta().orElseThrow().doubleValue(), 0.001);
        assertEquals(1, answer(terms(ProductType.UNDERLYING), RISE).delta().orElseThrow().doubleValue(), 1e-9);
    }

    // ── The curve ───────────────────────────────────────────────

    @Test void theCurveEndsInThePayout() {
        ProductCurve bonus = curve(terms(ProductType.BONUS_CERTIFICATE));
        assertEquals(200, bonus.days().orElseThrow());
        assertEquals(11.5, bonus.worth(95, 200), 1e-6, "the bonus is paid while the barrier holds");
        assertEquals(9.5, bonus.worth(95, 200, 0, true), 1e-6, "after a touch only the share is left");
        assertEquals(6.0, bonus.worth(60, 200), 1e-6, "a price beyond the barrier has touched it");
        assertEquals(11.5, bonus.worth(95, 199), 0.01, "the day before is close to it");
        assertTrue(bonus.worth(100, 100, 0.10, false) < bonus.worth(100, 100, -0.10, false), "more fluctuation endangers the bonus");
        ProductCurve factor = curve(terms(ProductType.FACTOR_LONG));
        assertTrue(factor.days().isEmpty());
        assertTrue(factor.worth(100, 91) < factor.worth(100, 0), "an up and down costs a factor product");
        assertEquals(Math.pow(1.02, 5), factor.worth(102, 0) / factor.worth(100, 0), 1e-9);
    }

    @Test void aPriceTheTermsCannotExplainGivesNoAnswer() {
        List<Finding> findings = new ArrayList<>();
        assertTrue(analysis.answer(terms(ProductType.TURBO_LONG, "75", null, "75", CertificateTerms.NONE, null), n("25.00"), n("25.10"), inputs(), RISE, findings).isEmpty());
        assertTrue(Finding.contains(findings, DerivativeCodes.PRICE_UNEXPLAINED), findings.toString());
        findings.clear();
        assertTrue(analysis.answer(terms(ProductType.OTHER_CERTIFICATE), n("10"), n("10.1"), inputs(), RISE, findings).isEmpty());
        assertTrue(Finding.contains(findings, Finding.Codes.NO_VERIFIED_MODEL));
    }

    @Test void aVenueIsChosenWhereTheTariffKnowsOne() {
        // Without the venues where every issuer costs the same.
        FeeTariff all = TradingFixtures.tariff();
        FeeTariff named = new FeeTariff(all.version(), all.zone(), all.rules().stream().filter(rule -> !rule.issuer().isEmpty() || !rule.productGroup().contains(ProductType.BONUS_CERTIFICATE.tariffGroup())).toList(),
                all.source(), all.verified());
        DerivativeAnalysis partner = DerivativeModule.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()), new FixtureCosts(named));
        DerivativeTerms call = terms(ProductType.CLASSIC_CALL);
        double value = value(call);
        ProductAnswer answer = partner.answer(call, bid(value), ask(value), inputs(), RISE, new ArrayList<>()).orElseThrow();
        assertTrue(answer.fees().isPresent(), "the tariff names one venue for this issuer; a finder row has none");
        List<Finding> findings = new ArrayList<>();
        DerivativeTerms known = terms(ProductType.BONUS_CERTIFICATE);
        DerivativeTerms bonus = new DerivativeTerms(known.product(), known.type(), known.underlying(), known.underlyingCurrency(), known.settlementCurrency(),
                known.strike(), known.cap(), known.barrier(), known.ratio(), known.valuationDate(), known.maturity(), null, false, false,
                "Unbekannte Bank", Set.of(), known.source(), known.collectedAt(), known.certificate());
        ProductAnswer unknown = partner.answer(bonus, bid(value(bonus)), ask(value(bonus)), inputs(), RISE, findings).orElseThrow();
        assertTrue(unknown.fees().isEmpty(), "no rule for this issuer in the tariff");
        assertTrue(Finding.contains(unknown.findings(), DerivativeCodes.GROSS_ONLY));
    }

    // ── Finder rows ─────────────────────────────────────────────

    @ParameterizedTest(name = "{0} wird als {1} gelesen")
    @CsvSource({"Discount-Zertifikat, DISCOUNT_CERTIFICATE", "Capped Bonus-Zertifikat, BONUS_CERTIFICATE", "Reverse Bonus-Zertifikat, REVERSE_BONUS_CERTIFICATE",
            "Express-Zertifikat, EXPRESS_CERTIFICATE", "Aktienanleihe Protect, REVERSE_CONVERTIBLE", "Kapitalschutz-Zertifikat, CAPITAL_PROTECTION",
            "Outperformance-Zertifikat, OUTPERFORMANCE_CERTIFICATE", "Bandbreiten-Zertifikat, RANGE_CERTIFICATE", "Sprint-Zertifikat, RANGE_CERTIFICATE",
            "Index-Zertifikat, INDEX_CERTIFICATE", "Basket-Zertifikat, BASKET_CERTIFICATE", "Faktor-Zertifikat Long, FACTOR_LONG", "Faktor-Zertifikat Short, FACTOR_SHORT",
            "Mini Future Long, TURBO_LONG", "Discount-Call, DISCOUNT_CALL", "Zertifikat, OTHER_CERTIFICATE"})
    void theProvidersWordingTellsTheKind(String text, ProductType expected) {
        assertEquals(expected, TermsReader.typeOf(text, FinderKind.CERTIFICATES));
    }

    @Test void aRowWithoutKindTakesTheOneTheSearchWasLimitedTo() {
        Map<String, String> cells = new LinkedHashMap<>();
        cells.put("Fälligkeit", "18.09.26");
        cells.put("Cap", "105,00 EUR");
        cells.put("Geld", "9,41");
        cells.put("Brief", "9,43");
        DerivativeHit hit = new DerivativeHit("DEMO77", "", "", "", cells);
        DerivativeTerms read = analysis.terms(FinderKind.CERTIFICATES, hit, ProductType.DISCOUNT_CERTIFICATE).orElseThrow();
        assertEquals(ProductType.DISCOUNT_CERTIFICATE, read.type());
        assertFalse(read.unverified().contains("type"), "the provider's own filter is a statement, not a guess");
        assertNull(read.ratio());
        DerivativeTerms complete = analysis.complete(read, n("9.42"), inputs());
        assertEquals(0, n("0.1").compareTo(complete.ratio()));
        assertTrue(complete.unverified().contains("ratio"));
        assertTrue(analysis.answer(complete, n("9.41"), n("9.43"), inputs(), SIDEWAYS, new ArrayList<>()).isPresent());
    }

    @Test void certificateCellsBecomeTerms() {
        Map<String, String> cells = new LinkedHashMap<>();
        cells.put("Typ", "Aktienanleihe Protect");
        cells.put("Basispreis", "95,00 EUR");
        cells.put("Barriere", "70,00 EUR");
        cells.put("Kupon p.a.", "8,50 %");
        cells.put("Fälligkeit", "18.09.26");
        DerivativeTerms bond = analysis.terms(FinderKind.CERTIFICATES, new DerivativeHit("DEMO78", "", "", "", cells)).orElseThrow();
        assertEquals(ProductType.REVERSE_CONVERTIBLE, bond.type());
        assertEquals(0, n("0.085").compareTo(bond.certificate().coupon()));
        assertEquals(0, n("1000").compareTo(analysis.complete(bond, n("987.5"), inputs()).certificate().nominal()));
        assertEquals(0, n("100").compareTo(analysis.complete(bond, n("98.75"), inputs()).certificate().nominal()));

        cells.clear();
        cells.put("Typ", "Express-Zertifikat");
        cells.put("Startwert", "100,00 EUR");
        cells.put("Barriere", "60,00 EUR");
        cells.put("Zinssatz p.a.", "7,00 %");
        cells.put("Nennwert", "1.000,00 EUR");
        cells.put("Bewertungstag", "02.03.2029");
        cells.put("Nächster Bewertungstermin", "10.03.2027");
        DerivativeTerms express = analysis.terms(FinderKind.CERTIFICATES, new DerivativeHit("DEMO79", "", "", "", cells)).orElseThrow();
        assertEquals(List.of(LocalDate.of(2027, 3, 10), LocalDate.of(2028, 3, 2)), express.certificate().observationDays(), "the stated day, the others a year apart");
        assertTrue(express.unverified().contains("observationDays"));
        assertFalse(Finding.anyBlocks(analysis.modelGaps(express)), analysis.modelGaps(express).toString());
    }

    @Test void whatDependsOnTheWayIsNotPaidOutFromOnePrice() {
        assertTrue(analysis.payoutAtMaturity(terms(ProductType.BONUS_CERTIFICATE), n("95"), null).isEmpty(), "whether the barrier held is not known");
        DerivativeTerms held = terms(ProductType.BONUS_CERTIFICATE);
        held = held.withCertificate(held.certificate().withBarrier(false, false));
        assertEquals(0, n("11.5").compareTo(analysis.payoutAtMaturity(held, n("95"), null).orElseThrow().amount()));
        assertEquals(0, n("9.5").compareTo(analysis.payoutAtMaturity(terms(ProductType.DISCOUNT_CERTIFICATE), n("95"), null).orElseThrow().amount()));
    }

    // ── Helpers ─────────────────────────────────────────────────

    /** 3.90 EUR per order, a sale from 1,000 EUR on is free; the same for every venue, issuer and kind. */
    // ── The purchase at every other price and day ──────────────

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ProductType.class, mode = EnumSource.Mode.EXCLUDE, names = {"OTHER_CERTIFICATE", "UNKNOWN"})
    void aPurchaseSaysTheSameAsItsAnswer(ProductType type) {
        Expectation expectation = type.gainsWhenUnderlyingRises() ? RISE : FALL;
        ProductAnswer answer = answer(terms(type), expectation);
        ProductPurchase purchase = purchase(answer, expectation);
        for (ProductAnswer.Outcome said : List.of(answer.atTarget(), answer.unchanged(), answer.against5(), answer.against10())) {
            assertEquals(said, purchase.sell(said.underlying().doubleValue(), expectation.days(), 0));
        }
        Payoff.Frame frame = Payoff.frame(List.of(purchase), expectation, VOLATILITY);
        assertTrue(frame.low() < 90 && frame.high() > 110, "present price, target and the opposite are in view: " + frame);
        assertTrue(frame.lastDay() >= expectation.days());
        assertTrue(frame.worst() < answer.against10().result().amount().doubleValue() && frame.best() > answer.atTarget().result().amount().doubleValue(), frame.toString());
        Payoff.Line line = Payoff.line(purchase, frame, expectation.days(), 0);
        assertEquals(frame.low(), line.prices()[0], 1e-9);
        assertEquals(frame.high(), line.prices()[line.prices().length - 1], 1e-9);
        for (double result : line.results()) assertFalse(Double.isNaN(result));
    }

    @Test void aLineBreaksAtTheBarrier() {
        // As most of them it ends a little before its whole value is gone; the rest is lost as well.
        ProductPurchase purchase = purchase(answer(terms(ProductType.TURBO_LONG, "76", null, "80", CertificateTerms.NONE, null), RISE), RISE);
        Payoff.Line line = Payoff.line(purchase, Payoff.frame(List.of(purchase), RISE, VOLATILITY), 91, 0);
        double everything = -purchase.answer().largestLoss().amount().doubleValue();
        double before = Double.NaN, after = Double.NaN;
        for (int i = 0; i < line.prices().length; i++) {
            if (line.prices()[i] <= 80) before = line.results()[i];
            else if (Double.isNaN(after)) after = line.results()[i];
        }
        assertEquals(everything, before, 0.02, "at the barrier everything is gone");
        assertTrue(after > everything + 20, "just above it something is left: " + after + " / " + everything);
    }

    @Test void aLineOfAProductWithoutEndCanBeSeenAheadAsWell() {
        ProductPurchase turbo = purchase(answer(terms(ProductType.TURBO_LONG), RISE), RISE), call = purchase(answer(terms(ProductType.CLASSIC_CALL), RISE), RISE);
        assertEquals(182, Payoff.frame(List.of(turbo), RISE, VOLATILITY).lastDay());
        assertEquals(200, Payoff.frame(List.of(turbo, call), RISE, VOLATILITY).lastDay(), "the one that runs longest decides");
    }

    @Test void moreFluctuationMakesAWarrantDearerAndAKnockOutNot() {
        ProductPurchase call = purchase(answer(terms(ProductType.CLASSIC_CALL), RISE), RISE), turbo = purchase(answer(terms(ProductType.TURBO_LONG), RISE), RISE);
        assertTrue(call.sell(100, 30, 0.1).result().compareTo(call.sell(100, 30, 0).result()) > 0);
        assertTrue(call.sell(100, 30, -0.1).result().compareTo(call.sell(100, 30, 0).result()) < 0);
        assertEquals(turbo.sell(100, 30, 0).result(), turbo.sell(100, 30, 0.1).result());
        assertEquals(call.sell(110, 200, 0).result(), call.sell(110, 200, 0.1).result(), "on the last day only the price counts");
    }

    @Test void theFiguresOfACallAreThoseOfTheTextbook() {
        Map<String, String> figures = figures(ProductType.CLASSIC_CALL, RISE);
        assertEquals("100 €", figures.get("Basispreis"));
        assertEquals("0,1", figures.get("Bezugsverhältnis"));
        assertEquals("0,00 €", figures.get("Innerer Wert"));
        assertEquals("7 Monate, bis 18.09.26", figures.get("Restlaufzeit"));
        double value = value(terms(ProductType.CLASSIC_CALL));
        assertEquals(String.format(java.util.Locale.GERMANY, "%.3f €", value).replaceFirst("0 €$", " €"), figures.get("Zeitwert"), "all of it is hope");
        assertEquals(String.format(java.util.Locale.GERMANY, "%.1f %%", value * 10), figures.get("Aufgeld"));
        assertEquals(String.format(java.util.Locale.GERMANY, "%.1f", 10 / value), figures.get("Hebel"));
        assertEquals("25 %", figures.get("Implizite Volatilität"));
        assertEquals("0,54", figures.get("Delta").substring(0, 4));
        assertTrue(figures.get("Theta").matches("−0,00\\d+ € am Tag"), figures.get("Theta"));
        assertFalse(figures.containsKey("Währungsgesichert"), "share and warrant are both in euro");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            TURBO_LONG                 | Knock-out-Schwelle=80 €, Abstand zum Knock-out=20 %, Restlaufzeit=endlos, Innerer Wert=2,00 €, Hebel=5,0
            FACTOR_LONG                | Hebel=5, jeden Tag neu; Restlaufzeit=endlos
            DISCOUNT_CERTIFICATE       | Cap=100 €
            BONUS_CERTIFICATE          | Bonusbetrag=115 €, Barriere=75 €, Abstand zur Barriere=25 %, Cap=115 €
            EXPRESS_CERTIFICATE        | Kupon=7,0 %, Barriere=70 €, Auszahlungslevel=100 €, Nächster Bewertungstermin=18.09.26, Nennwert=100 €
            REVERSE_CONVERTIBLE        | Kupon=9,0 %, Basispreis=95 €, Nennwert=100 €
            CAPITAL_PROTECTION         | Kapitalschutz=95 %, Partizipationsrate=100 %, Cap=130 €
            OUTPERFORMANCE_CERTIFICATE | Basispreis=100 €, Partizipationsrate=150 %
            RANGE_CERTIFICATE          | Basispreis=100 €, Cap=115 €
            """)
    void everyKindNamesTheFiguresThatMakeIt(ProductType type, String expected) {
        Map<String, String> figures = figures(type, RISE);
        for (String part : expected.split("(?:, |; )(?=[^,;]+=)")) {
            int at = part.indexOf('=');
            assertEquals(part.substring(at + 1), figures.get(part.substring(0, at)), figures.toString());
        }
        assertTrue(figures.containsKey("Spanne"));
    }

    @Test void whatACertificateCanBringAtMostIsSaidForTheWholeTimeAndForAYear() {
        Map<String, String> figures = figures(ProductType.DISCOUNT_CERTIFICATE, SIDEWAYS);
        double ask = ask(value(terms(ProductType.DISCOUNT_CERTIFICATE))).doubleValue(), gain = (10 / ask - 1) * 100;
        String expected = String.format(java.util.Locale.GERMANY, "%.1f %% (%.0f %% im Jahr)", gain, gain * 365 / 200);
        assertEquals(expected, figures.get("Maximalrendite"));
        assertEquals(expected, figures.get("Seitwärtsrendite"), "the price stands at the cap already");
        assertFalse(figures(ProductType.OUTPERFORMANCE_CERTIFICATE, RISE).containsKey("Maximalrendite"), "it has no upper limit");
    }

    private Map<String, String> figures(ProductType type, Expectation expectation) {
        Map<String, String> figures = new LinkedHashMap<>();
        KeyFigures.of(purchase(answer(terms(type), expectation), expectation), "EUR", null, TODAY).forEach(figure -> figures.put(figure.name(), figure.text()));
        return figures;
    }

    private ProductPurchase purchase(ProductAnswer answer, Expectation expectation) {
        return analysis.purchase(answer, expectation.stake(), inputs()).orElseThrow();
    }

    private static FeeTariff tariff() {
        return new FeeTariff("test", ZoneId.of("Europe/Berlin"), List.of(rule("sell-free", OrderDraft.Side.SELL, n("1000"), FeeSchedule.free()),
                rule("sell", OrderDraft.Side.SELL, null, FeeSchedule.fixed("3.90")), rule("buy", OrderDraft.Side.BUY, null, FeeSchedule.fixed("3.90"))), "Test", true);
    }

    private static FeeRule rule(String id, OrderDraft.Side side, BigDecimal minimum, FeeSchedule fee) {
        return new FeeRule(id, "", "", "", "", "", side, null, null, null, "EUR", minimum, minimum == null ? null : VolumeOperator.GTE,
                FeeRule.Basis.ORDER_VOLUME, fee, BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", TradingFixtures.NOW);
    }

    private ProductAnswer answer(DerivativeTerms terms, Expectation expectation) {
        double value = value(terms);
        List<Finding> findings = new ArrayList<>();
        return analysis.answer(terms, bid(value), ask(value), inputs(), expectation, findings).orElseThrow(() -> new AssertionError(findings.toString()));
    }

    private ProductCurve curve(DerivativeTerms terms) {
        double value = value(terms);
        List<Finding> findings = new ArrayList<>();
        return analysis.curve(terms, bid(value), ask(value), inputs(), findings).orElseThrow(() -> new AssertionError(findings.toString()));
    }

    /** What the product is worth at 25 % volatility without interest; factor products are quoted at 5. */
    private static double value(DerivativeTerms terms) {
        if (terms.type() == ProductType.FACTOR_LONG || terms.type() == ProductType.FACTOR_SHORT) return 5;
        return ProductPricing.value(terms, new PricingPoint(100, 0, VOLATILITY, 0, 200 / 365.0, false, TODAY), 200 / 365.0).orElseThrow();
    }

    private static BigDecimal bid(double value) {
        return BigDecimal.valueOf(value - 0.01).setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal ask(double value) {
        return BigDecimal.valueOf(value + 0.01).setScale(4, RoundingMode.HALF_UP);
    }

    private static MarketInputs inputs() {
        return new MarketInputs(TradingFixtures.price("100"), Sourced.of(n("0.25"), TradingFixtures.NOW, "Demo", DataQuality.FIXTURE),
                Sourced.of(BigDecimal.ZERO, TradingFixtures.NOW, "Demo", DataQuality.FIXTURE), null, TradingFixtures.NOW);
    }

    private static DerivativeTerms terms(ProductType type) {
        CertificateTerms none = CertificateTerms.NONE;
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT -> terms(type, "100", null, null, none, END);
            case DISCOUNT_CALL -> terms(type, "95", "110", null, none, END);
            case DISCOUNT_PUT -> terms(type, "105", "90", null, none, END);
            case TURBO_LONG -> terms(type, "80", null, "80", none, null);
            case TURBO_SHORT -> terms(type, "120", null, "120", none, null);
            case FACTOR_LONG, FACTOR_SHORT -> terms(type, null, null, null, none.withFactor(n("5")), null);
            case DISCOUNT_CERTIFICATE -> terms(type, null, "100", null, none, END);
            case BONUS_CERTIFICATE -> terms(type, null, "115", "75", none.withBonusLevel(n("115")), END);
            case REVERSE_BONUS_CERTIFICATE -> terms(type, "200", "85", "125", none.withBonusLevel(n("85")), END);
            case EXPRESS_CERTIFICATE -> terms(type, "100", null, "70", none.withNominal(n("100")).withCoupon(n("0.07"))
                    .withRedemption(n("100"), TODAY, List.of()).withBarrier(null, true), END);
            case REVERSE_CONVERTIBLE -> terms(type, "95", null, null, none.withNominal(n("100")).withCoupon(n("0.09")), END);
            case CAPITAL_PROTECTION -> terms(type, "100", "130", null, none.withNominal(n("100")).withProtection(n("0.95")).withParticipation(n("1")), END);
            case OUTPERFORMANCE_CERTIFICATE -> terms(type, "100", null, null, none.withParticipation(n("1.5")), END);
            case RANGE_CERTIFICATE -> terms(type, "100", "115", null, none.withParticipation(n("2")), END);
            case INDEX_CERTIFICATE, BASKET_CERTIFICATE, UNDERLYING, OTHER_CERTIFICATE, UNKNOWN -> terms(type, null, null, null, none, null);
        };
    }

    private static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, CertificateTerms certificate, LocalDate end) {
        return new DerivativeTerms(new InstrumentRef("DEMO-" + type, "DEMO" + type.ordinal(), "", type.label()), type, Optional.of(TradingFixtures.UNDERLYING_ID),
                "EUR", "EUR", n(strike), n(cap), n(barrier), type == ProductType.UNDERLYING ? BigDecimal.ONE : n("0.1"), end, end, null, false, false,
                TradingFixtures.ISSUER, Set.of(), "Demo", TradingFixtures.NOW, certificate);
    }

    private static BigDecimal n(String text) {
        return text == null ? null : new BigDecimal(text);
    }
}
