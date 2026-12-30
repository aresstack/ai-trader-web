package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.finder.ProductRules.Check;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.finder.ProductRules.Setting;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.application.finder.AnswerFixtures.TODAY;
import static com.aresstack.aitrader.application.finder.AnswerFixtures.answer;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductRulesTest {
    private static final Setting FOUR_WEEKS = new Setting(TODAY, 28, OptionalDouble.of(0.30), OptionalDouble.of(0.30));

    @Test
    void aGoodWarrantKeepsEveryRule() {
        ProductAnswer good = answer(ProductType.CLASSIC_CALL, "DEMO01", TODAY.plusDays(84), "1.17", "1.20", 0.55, 0.32, null, Fit.SUITABLE, 1);
        List<Check> checks = ProductRules.check(good, FOUR_WEEKS);
        assertEquals(List.of(Rule.TERM, Rule.DELTA, Rule.SPREAD, Rule.PRICE, Rule.VOLATILITY), checks.stream().map(Check::rule).toList());
        assertEquals(List.of(), broken(checks));
        assertEquals("läuft 3 Monate, gehalten wird 4 Wochen", checks.getFirst().text());
        assertEquals("Spanne 2,5 %", checks.get(2).text());
        assertEquals("32,0 %, bei vergleichbaren Scheinen 30,0 %", checks.get(4).text());
    }

    @Test
    void everyBadPointOfAWarrantIsNamed() {
        ProductAnswer bad = answer(ProductType.CLASSIC_PUT, "DEMO02", TODAY.plusDays(83), "0.10", "0.12", -0.2, 0.34, null, Fit.SUITABLE, 1);
        List<Check> checks = ProductRules.check(bad, FOUR_WEEKS);
        assertEquals(List.of(Rule.TERM, Rule.DELTA, Rule.SPREAD, Rule.PRICE, Rule.VOLATILITY), broken(checks));
        assertEquals("Delta 0,20", checks.get(1).text());
        assertEquals("kostet 0,120 EUR", checks.get(3).text());
        // Without comparable products nobody can call it too dear.
        assertEquals(List.of(Rule.TERM, Rule.DELTA, Rule.SPREAD, Rule.PRICE),
                broken(ProductRules.check(bad, new Setting(TODAY, 28, OptionalDouble.empty(), OptionalDouble.empty()))));
    }

    @Test
    void aKnockOutBarrierLiesOutsideTheUsualFluctuation() {
        ProductAnswer near = answer(ProductType.TURBO_LONG, "DEMO03", null, "0.99", "1.00", 1.0, null, 0.06, Fit.SUITABLE, 1);
        ProductAnswer far = answer(ProductType.TURBO_LONG, "DEMO04", null, "0.99", "1.00", 1.0, null, 0.09, Fit.SUITABLE, 1);
        // 30 % a year are 8.3 % in four weeks.
        assertEquals(List.of(Rule.BARRIER), broken(ProductRules.check(near, FOUR_WEEKS)));
        assertEquals(List.of(), broken(ProductRules.check(far, FOUR_WEEKS)));
        assertEquals("6,0 % entfernt, üblich sind bis dahin Bewegungen um 8,3 %", ProductRules.check(near, FOUR_WEEKS).getFirst().text());
        assertEquals(0.05, ProductRules.barrierDistance(0.10, 5), 1e-9);
    }

    @Test
    void aCertificateWithoutLeverageMayCostLittleAndHasNoLowestPrice() {
        ProductAnswer cheap = answer(ProductType.DISCOUNT_CERTIFICATE, "DEMO05", TODAY.plusDays(40), "0.300", "0.302", 0.5, 0.3, null, Fit.SUITABLE, 1);
        ProductAnswer dear = answer(ProductType.DISCOUNT_CERTIFICATE, "DEMO06", TODAY.plusDays(40), "90", "92", 0.5, 0.3, null, Fit.SUITABLE, 1);
        assertEquals(List.of(Rule.SPREAD), ProductRules.check(cheap, FOUR_WEEKS).stream().map(Check::rule).toList());
        assertEquals(List.of(), broken(ProductRules.check(cheap, FOUR_WEEKS)));
        assertEquals(List.of(Rule.SPREAD), broken(ProductRules.check(dear, FOUR_WEEKS)));
        assertTrue(ProductRules.check(answer(ProductType.UNDERLYING, "DEMO07", null, "90", "92", 1.0, null, null, Fit.SUITABLE, 1), FOUR_WEEKS).isEmpty());
    }

    @Test
    void aFactorCertificateMustNotLoseTooMuchByTheUpsAndDowns() {
        // Ten times 30 % squared over four weeks costs 6.7 %, three times only 2.0 %.
        List<Check> high = ProductRules.check(factor("5"), FOUR_WEEKS);
        assertEquals(List.of(Rule.SWINGS), broken(high));
        assertEquals("kostet in 4 Wochen etwa 6,7 %", high.getFirst().text());
        assertEquals(List.of(), broken(ProductRules.check(factor("3"), FOUR_WEEKS)));
        assertEquals("kostet in 10 Tagen etwa 0,7 %", ProductRules.check(factor("3"), new Setting(TODAY, 10, OptionalDouble.of(0.30), OptionalDouble.empty())).getFirst().text());
        // Against the price the same factor costs more.
        assertTrue(ProductRules.swingCost(3, false, 0.3, 28) > ProductRules.swingCost(3, true, 0.3, 28));
    }

    private static ProductAnswer factor(String factor) {
        ProductAnswer plain = answer(ProductType.FACTOR_LONG, "DEMO08", null, "9.90", "10.00", null, null, null, Fit.SUITABLE, 1);
        return new ProductAnswer(plain.terms().withCertificate(CertificateTerms.NONE.withFactor(new BigDecimal(factor))), plain.bid(), plain.ask(), plain.quantity(), plain.invested(), plain.atTarget(), plain.unchanged(), plain.against5(),
                plain.against10(), plain.atStop(), plain.breakEven(), plain.lossPerDay(), plain.barrierDistance(), plain.spreadCost(), plain.fees(), plain.largestLoss(), plain.leverage(),
                plain.delta(), plain.impliedVolatility(), false, plain.greeks(), plain.fit(), plain.score(), plain.findings());
    }

    @Test
    void aSpanIsSaidTheWayPeopleSayIt() {
        assertEquals("einen Tag", ProductRules.span(1));
        assertEquals("10 Tage", ProductRules.span(10));
        assertEquals("4 Wochen", ProductRules.span(28));
        assertEquals("3 Monate", ProductRules.span(92));
        assertEquals("2,5 Jahre", ProductRules.span(912));
    }

    private static List<Rule> broken(List<Check> checks) {
        return checks.stream().filter(check -> !check.kept()).map(Check::rule).toList();
    }
}
