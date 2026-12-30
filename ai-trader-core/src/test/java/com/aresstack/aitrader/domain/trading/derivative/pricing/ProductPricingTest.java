package com.aresstack.aitrader.domain.trading.derivative.pricing;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** Payout and value of every product kind, checked against published numbers and against independent calculations. */
class ProductPricingTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final LocalDate END = TODAY.plusDays(365);
    private static final double VOLATILITY = 0.25;
    private static final double RATE = 0.03;
    private static final double YIELD = 0.02;

    // ── Options ─────────────────────────────────────────────────

    @Test void theNormalDistributionMatchesItsTables() {
        assertEquals(0.5, OptionMath.cdf(0), 1e-15);
        assertEquals(0.8413447460685429, OptionMath.cdf(1), 1e-14);
        assertEquals(0.024997895148220435, OptionMath.cdf(-1.96), 1e-14);
        assertEquals(0.9986501019683699, OptionMath.cdf(3), 1e-14);
        assertEquals(6.220960574271785e-16, OptionMath.cdf(-8), 1e-20);
    }

    @Test void plainOptionsMatchTheTextbook() {
        assertEquals(10.450583572185565, OptionMath.call(100, 100, 0.2, 0.05, 0, 1), 1e-10);
        assertEquals(5.573526022256971, OptionMath.put(100, 100, 0.2, 0.05, 0, 1), 1e-10);
    }

    /** The end price is lognormal and the way there a Brownian bridge: integrating both must give the closed formula. */
    @ParameterizedTest(name = "Put {0}, Schwelle {1}, Volatilität {2}")
    @CsvSource({"110, 80, 0.25", "100, 70, 0.40", "95, 90, 0.15", "130, 60, 0.30", "120, 99, 0.20"})
    void aPutWithABarrierBelowMatchesTheIntegralOverAllEnds(double strike, double barrier, double volatility) {
        double integral = discounted(volatility, 1.5, end -> end <= barrier ? 0
                : Math.max(0, strike - end) * (1 - OptionMath.touchProbability(100, end, barrier, volatility, 1.5)));
        double alive = OptionMath.downOutPut(100, strike, barrier, volatility, RATE, YIELD, 1.5);
        assertEquals(integral, alive, 2e-3);
        assertEquals(OptionMath.put(100, strike, volatility, RATE, YIELD, 1.5),
                alive + OptionMath.downInPut(100, strike, barrier, volatility, RATE, YIELD, 1.5), 1e-9, "alive and ended together are the plain put");
    }

    @ParameterizedTest(name = "Call {0}, Schwelle {1}, Volatilität {2}")
    @CsvSource({"90, 120, 0.25", "80, 150, 0.35", "100, 110, 0.15"})
    void aCallWithABarrierAboveMatchesTheIntegralOverAllEnds(double strike, double barrier, double volatility) {
        double integral = discounted(volatility, 1.5, end -> end >= barrier ? 0
                : Math.max(0, end - strike) * (1 - OptionMath.touchProbability(100, end, barrier, volatility, 1.5)));
        assertEquals(integral, OptionMath.upOutCall(100, strike, barrier, volatility, RATE, YIELD, 1.5), 2e-3);
    }

    @Test void theBarrierFormulaStaysFiniteAtVerySmallVolatilities() {
        for (double volatility = 0.005; volatility < 0.05; volatility += 0.005) {
            double down = OptionMath.downOutPut(100, 110, 80, volatility, RATE, YIELD, 1);
            double up = OptionMath.upOutCall(100, 90, 130, volatility, RATE, YIELD, 1);
            assertTrue(down >= 0 && down <= 12, "down " + volatility + ": " + down);
            assertTrue(up >= 0 && up <= 12, "up " + volatility + ": " + up);
        }
    }

    private static double discounted(double volatility, double years, DoubleUnaryOperator payout) {
        int steps = 20_000;
        double sum = 0;
        for (int i = 0; i <= steps; i++) {
            double z = -8 + 16.0 * i / steps;
            double end = 100 * Math.exp((RATE - YIELD - volatility * volatility / 2) * years + volatility * Math.sqrt(years) * z);
            double weight = i == 0 || i == steps ? 0.5 : 1;
            sum += weight * payout.applyAsDouble(end) * Math.exp(-z * z / 2) / Math.sqrt(2 * Math.PI);
        }
        return sum * 16.0 / steps * Math.exp(-RATE * years);
    }

    // ── Payouts on the last day ─────────────────────────────────

    @ParameterizedTest(name = "Discount bei {0}: {1}")
    @CsvSource({"70, 7.0", "110, 11.0", "140, 11.0"})
    void aDiscountCertificatePaysTheShareUpToTheCap(double end, double expected) {
        assertEquals(expected, payout(terms(ProductType.DISCOUNT_CERTIFICATE, null, "110", null, CertificateTerms.NONE), end, false), 1e-9);
    }

    @ParameterizedTest(name = "Bonus bei {0}, Schwelle berührt {1}: {2}")
    @CsvSource({"90, false, 12.0", "90, true, 9.0", "79, false, 7.9", "125, false, 12.5", "125, true, 12.5", "150, false, 13.0"})
    void aBonusCertificatePaysItsBonusWhileTheBarrierHolds(double end, boolean touched, double expected) {
        assertEquals(expected, payout(terms(ProductType.BONUS_CERTIFICATE, null, "130", "80", CertificateTerms.NONE.withBonusLevel(n("120"))), end, touched), 1e-9);
    }

    @ParameterizedTest(name = "Reverse Bonus bei {0}, Schwelle berührt {1}: {2}")
    @CsvSource({"110, false, 12.0", "110, true, 9.0", "121, false, 7.9", "70, false, 13.0", "50, false, 14.0", "210, true, 0"})
    void aReverseBonusCertificateIsTheMirrorImage(double end, boolean touched, double expected) {
        // Reverse level 200, bonus down to 80 (pays 120), barrier 120, cap at 60 (pays at most 140).
        assertEquals(expected, payout(terms(ProductType.REVERSE_BONUS_CERTIFICATE, "200", "60", "120", CertificateTerms.NONE.withBonusLevel(n("80"))), end, touched), 1e-9);
    }

    @ParameterizedTest(name = "Bandbreite bei {0}: {1}")
    @CsvSource({"90, 9.0", "100, 10.0", "110, 12.0", "120, 14.0", "150, 14.0"})
    void aRangeCertificateDoublesTheGainInsideItsRange(double end, double expected) {
        assertEquals(expected, payout(terms(ProductType.RANGE_CERTIFICATE, "100", "120", null, CertificateTerms.NONE.withParticipation(n("2"))), end, false), 1e-9);
    }

    @ParameterizedTest(name = "Outperformance bei {0}: {1}")
    @CsvSource({"90, 9.0", "120, 13.0", "200, 25.0"})
    void anOutperformanceCertificateMultipliesTheGainAboveTheStrike(double end, double expected) {
        assertEquals(expected, payout(terms(ProductType.OUTPERFORMANCE_CERTIFICATE, "100", null, null, CertificateTerms.NONE.withParticipation(n("1.5"))), end, false), 1e-9);
    }

    @ParameterizedTest(name = "Aktienanleihe bei {0}: {1}")
    @CsvSource({"120, 1080", "100, 1080", "80, 880", "50, 580"})
    void aReverseConvertiblePaysInterestAndSharesBelowTheStrike(double end, double expected) {
        CertificateTerms bond = CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.08"));
        assertEquals(expected, payout(terms(ProductType.REVERSE_CONVERTIBLE, "100", null, null, bond), end, false), 1e-9);
    }

    @Test void aProtectedReverseConvertibleLosesOnlyBeyondItsBarrier() {
        CertificateTerms bond = CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.06"));
        DerivativeTerms watched = terms(ProductType.REVERSE_CONVERTIBLE, "100", null, "70", bond);
        assertEquals(1060, payout(watched, 80, false), 1e-9);
        assertEquals(860, payout(watched, 80, true), 1e-9);
        DerivativeTerms atEnd = terms(ProductType.REVERSE_CONVERTIBLE, "100", null, "70", bond.withBarrier(null, true));
        assertEquals(1060, payout(atEnd, 80, true), 1e-9, "a price below the barrier before the last day does not count");
        assertEquals(660, payout(atEnd, 60, false), 1e-9);
    }

    @ParameterizedTest(name = "Kapitalschutz bei {0}: {1}")
    @CsvSource({"50, 950", "100, 950", "120, 1110", "140, 1270", "200, 1270"})
    void aCapitalProtectionPaysAtLeastTheProtectedPart(double end, double expected) {
        CertificateTerms protectedNominal = CertificateTerms.NONE.withNominal(n("1000")).withProtection(n("0.95")).withParticipation(n("0.8"));
        assertEquals(expected, payout(terms(ProductType.CAPITAL_PROTECTION, "100", "140", null, protectedNominal), end, false), 1e-9);
    }

    @Test void anExpressCertificatePaysItsYieldAboveTheBarrierAndTheShareBelow() {
        DerivativeTerms express = express(List.of());
        assertEquals(1070, payout(express, 70, false), 1e-9);
        assertEquals(1070, payout(express, 130, false), 1e-9);
        assertEquals(550, payout(express, 55, false), 1e-9);
    }

    @Test void indexAndBasketFollowTheirUnderlying() {
        assertEquals(12.5, payout(terms(ProductType.INDEX_CERTIFICATE, null, null, null, CertificateTerms.NONE), 125, false), 1e-9);
        assertEquals(12.5, payout(terms(ProductType.BASKET_CERTIFICATE, null, null, null, CertificateTerms.NONE), 125, false), 1e-9);
    }

    // ── Values before the last day ──────────────────────────────

    @Test void everyValueIsTheDiscountedAverageOfThePayouts() {
        CertificateTerms bond = CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.08"));
        List<DerivativeTerms> products = List.of(
                terms(ProductType.CLASSIC_CALL, "105", null, null, CertificateTerms.NONE),
                terms(ProductType.CLASSIC_PUT, "95", null, null, CertificateTerms.NONE),
                terms(ProductType.DISCOUNT_CALL, "90", "110", null, CertificateTerms.NONE),
                terms(ProductType.DISCOUNT_PUT, "110", "90", null, CertificateTerms.NONE),
                terms(ProductType.DISCOUNT_CERTIFICATE, null, "105", null, CertificateTerms.NONE),
                terms(ProductType.RANGE_CERTIFICATE, "100", "120", null, CertificateTerms.NONE.withParticipation(n("2"))),
                terms(ProductType.OUTPERFORMANCE_CERTIFICATE, "100", null, null, CertificateTerms.NONE.withParticipation(n("1.5"))),
                terms(ProductType.REVERSE_CONVERTIBLE, "100", null, null, bond),
                terms(ProductType.REVERSE_CONVERTIBLE, "100", null, "70", bond.withBarrier(null, true)),
                terms(ProductType.CAPITAL_PROTECTION, "100", "150", null, CertificateTerms.NONE.withNominal(n("1000"))),
                terms(ProductType.INDEX_CERTIFICATE, null, null, null, CertificateTerms.NONE),
                express(List.of()));
        for (DerivativeTerms terms : products) {
            double average = discounted(VOLATILITY, 1, end -> payout(terms, end, false));
            assertEquals(average, value(terms), Math.max(0.002, average * 2e-4), terms.type().label());
        }
    }

    @Test void barrierCertificatesWeighTheWayToTheEnd() {
        DerivativeTerms bonus = terms(ProductType.BONUS_CERTIFICATE, null, "130", "80", CertificateTerms.NONE.withBonusLevel(n("120")));
        assertEquals(alongTheWay(bonus, 80), value(bonus), 1e-3);
        DerivativeTerms reverse = terms(ProductType.REVERSE_BONUS_CERTIFICATE, "200", "60", "125", CertificateTerms.NONE.withBonusLevel(n("80")));
        assertEquals(alongTheWay(reverse, 125), value(reverse), 1e-3);
        DerivativeTerms bond = terms(ProductType.REVERSE_CONVERTIBLE, "100", null, "75",
                CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.06")));
        assertEquals(alongTheWay(bond, 75), value(bond), 0.1);
        PricingPoint touched = new PricingPoint(100, YIELD, VOLATILITY, RATE, 1, true, TODAY);
        assertTrue(ProductPricing.value(bonus, touched, 1).orElseThrow() < value(bonus), "without the bonus the certificate is worth less");
    }

    private double alongTheWay(DerivativeTerms terms, double barrier) {
        return discounted(VOLATILITY, 1, end -> {
            double chance = OptionMath.touchProbability(100, end, barrier, VOLATILITY, 1);
            return chance * payout(terms, end, true) + (1 - chance) * payout(terms, end, false);
        });
    }

    /** Three observation days and the end, against a million simulated courses. */
    @Test void anExpressCertificateMatchesTheSimulation() {
        List<LocalDate> days = List.of(TODAY.plusDays(365), TODAY.plusDays(730), TODAY.plusDays(1095));
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("", "DEMO", "", "Express"), ProductType.EXPRESS_CERTIFICATE, Optional.empty(), "EUR", "EUR",
                n("100"), null, n("60"), null, TODAY.plusDays(1460), null, null, false, false, "", Set.of(), "", Instant.EPOCH,
                CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.07")).withRedemption(n("100"), TODAY, days));
        Random random = new Random(20260302);
        double sum = 0;
        int courses = 400_000;
        for (int i = 0; i < courses; i++) {
            double price = 100;
            for (int year = 1; year <= 4; year++) {
                price *= Math.exp(RATE - YIELD - VOLATILITY * VOLATILITY / 2 + VOLATILITY * random.nextGaussian());
                if (year < 4 && price >= 100 || year == 4 && price >= 60) {
                    sum += 1000 * (1 + 0.07 * year) * Math.exp(-RATE * year);
                    break;
                }
                if (year == 4) sum += 1000 * price / 100 * Math.exp(-RATE * 4);
            }
        }
        double simulated = sum / courses;
        double calculated = ProductPricing.value(terms, new PricingPoint(100, YIELD, VOLATILITY, RATE, 4, false, TODAY), 4).orElseThrow();
        assertEquals(simulated, calculated, 1.5, "simulated " + simulated + ", calculated " + calculated);
        double[] together = ProductPricing.values(terms, new PricingPoint(100, YIELD, VOLATILITY, RATE, 4, false, TODAY), 4, new double[] {80, 100, 120}).orElseThrow();
        assertEquals(calculated, together[1], 1e-9);
        assertTrue(together[0] < together[1] && together[1] < together[2]);
    }

    /** A level nobody reaches: the way back over all the days has to lead to the value the formula knows for the last one. */
    @Test void observationDaysThatChangeNothingLeaveTheValueAsItIs() {
        for (int apart : new int[] {365, 91, 30, 7}) {
            List<LocalDate> days = java.util.stream.IntStream.range(1, 1095 / apart).mapToObj(day -> TODAY.plusDays((long) day * apart)).toList();
            for (double spot : new double[] {25, 60, 100, 170}) {
                PricingPoint at = new PricingPoint(spot, YIELD, VOLATILITY, RATE, 3, false, TODAY);
                double plain = ProductPricing.value(express("1000", List.of()), at, 3).orElseThrow();
                assertEquals(plain, ProductPricing.value(express("1000", days), at, 3).orElseThrow(), 0.02, "every " + apart + " days, at " + spot);
            }
        }
    }

    @Test void anExpressCertificateFarAboveItsLevelPaysBackOnTheNextDay() {
        PricingPoint at = new PricingPoint(400, YIELD, VOLATILITY, RATE, 3, false, TODAY);
        double value = ProductPricing.value(express("100", List.of(TODAY.plusDays(73), TODAY.plusDays(438))), at, 3).orElseThrow();
        assertEquals(1000 * (1 + 0.07 * 0.2) * Math.exp(-RATE * 0.2), value, 1e-6);
    }

    /** Three years with the redemption level given. */
    private static DerivativeTerms express(String level, List<LocalDate> days) {
        return new DerivativeTerms(new InstrumentRef("", "DEMO", "", "Express"), ProductType.EXPRESS_CERTIFICATE, Optional.empty(), "EUR", "EUR",
                n("100"), null, n("60"), null, TODAY.plusDays(1095), null, null, false, false, "", Set.of(), "", Instant.EPOCH,
                CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.07")).withRedemption(n(level), TODAY, days));
    }

    @Test void aFactorProductLosesInAnUpAndDown() {
        // 250 trading days with alternating moves of 1.5 %, the underlying ends where it started.
        double product = 1;
        double inverse = 1;
        double underlying = 1;
        for (int day = 0; day < 250; day++) {
            double move = day % 2 == 0 ? 0.015 : 1 / 1.015 - 1;
            underlying *= 1 + move;
            product *= 1 + 5 * move;
            inverse *= 1 - 5 * move;
        }
        double volatility = Math.log(1.015) * Math.sqrt(250);
        assertEquals(1, underlying, 1e-9);
        assertEquals(product, ProductPricing.factorGrowth(5, 1, volatility, 0, 1), 0.01);
        assertEquals(inverse, ProductPricing.factorGrowth(-5, 1, volatility, 0, 1), 0.01);
        assertEquals(Math.pow(1.1, 5), ProductPricing.factorGrowth(5, 1.1, 0, 0, 1), 1e-12, "a straight way multiplies the move");
    }

    @Test void aMissingTermGivesNoNumber() {
        assertTrue(ProductPricing.payout(terms(ProductType.BONUS_CERTIFICATE, null, null, "80", CertificateTerms.NONE), 100, false, 1, TODAY).isEmpty());
        assertTrue(ProductPricing.payout(terms(ProductType.OTHER_CERTIFICATE, "100", null, null, CertificateTerms.NONE), 100, false, 1, TODAY).isEmpty());
        assertTrue(ProductPricing.payout(terms(ProductType.REVERSE_CONVERTIBLE, "100", null, null, CertificateTerms.NONE), 100, false, 1, TODAY).isEmpty());
    }

    // ── Helpers ─────────────────────────────────────────────────

    private static double payout(DerivativeTerms terms, double end, boolean touched) {
        return ProductPricing.payout(terms, end, touched, 1, TODAY).orElseThrow();
    }

    private static double value(DerivativeTerms terms) {
        return ProductPricing.value(terms, new PricingPoint(100, YIELD, VOLATILITY, RATE, 1, false, TODAY), 1).orElseThrow();
    }

    private static DerivativeTerms express(List<LocalDate> days) {
        return terms(ProductType.EXPRESS_CERTIFICATE, "100", null, "60",
                CertificateTerms.NONE.withNominal(n("1000")).withCoupon(n("0.07")).withRedemption(n("100"), TODAY, days));
    }

    private static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, CertificateTerms certificate) {
        return new DerivativeTerms(new InstrumentRef("", "DEMO", "", type.label()), type, Optional.empty(), "EUR", "EUR", n(strike), n(cap), n(barrier),
                n("0.1"), END, END, null, false, false, "", Set.of(), "", Instant.EPOCH, certificate);
    }

    private static BigDecimal n(String text) {
        return text == null ? null : new BigDecimal(text);
    }
}
