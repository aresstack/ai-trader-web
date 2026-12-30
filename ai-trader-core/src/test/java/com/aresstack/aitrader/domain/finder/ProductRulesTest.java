package com.aresstack.aitrader.domain.finder;

import com.aresstack.aitrader.domain.finder.ProductRules.Check;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.finder.ProductRules.Setting;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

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
