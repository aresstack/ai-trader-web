package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerTextTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-12-30");
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "DMO", "Aktie", "", "", null, List.of());

    private static Expectation expectation(View view, String target, String stop) {
        return new Expectation(view, new BigDecimal(target), 90, Money.eur("1000"), Money.eur("100"), stop == null ? null : new BigDecimal(stop));
    }

    private static Outcome outcome(String underlying, String result, String percent) {
        return new Outcome(new BigDecimal(underlying), BigDecimal.ONE, Money.eur(result), new BigDecimal(percent), false);
    }

    private static ProductAnswer answer(ProductType type, String barrier, String atTarget, String unchanged, String bad, String badPercent, String breakEven) {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.ofWkn("DEMO1", ""), type, Optional.empty(), "USD", "EUR", new BigDecimal("190"), null,
                barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), null, null, null, false, false, "Demo Emittent", Set.of(), "Test", Instant.EPOCH);
        return new ProductAnswer(terms, new BigDecimal("8.05"), new BigDecimal("8.20"), new BigDecimal("120"), Money.eur("984"),
                outcome("212", atTarget, "0.65"), outcome("190", unchanged, "-0.09"), outcome("180", bad, badPercent), outcome("171", bad, badPercent),
                Optional.of(outcome("180", bad, badPercent)), Optional.ofNullable(breakEven).map(BigDecimal::new), Money.eur("3.1"),
                barrier == null ? Optional.empty() : Optional.of(new BigDecimal("0.1")), Money.eur("18"), Optional.of(Money.eur("9.8")), Money.eur("993.8"),
                BigDecimal.TEN, Optional.empty(), Optional.empty(), false, Optional.empty(), Fit.SUITABLE, 1, List.of());
    }

    @Test
    void saysWhatABeginnerWantsToKnow() {
        AnswerText text = new AnswerText(SHARE, expectation(View.RISES, "212", "180"), "USD", TODAY);
        ProductAnswer call = answer(ProductType.CLASSIC_CALL, null, "640.4", "-85", "-98", "-0.1", "195.4");
        assertEquals("120 Stück kosten 984 €. Steigt die Aktie bis zum 30. März auf 212 $, gewinnst du etwa 640 €. "
                        + "Fällt sie stattdessen auf 180 $ und du verkaufst, verlierst du etwa 98 €. Passiert nichts, verlierst du bis dahin etwa 85 €. "
                        + "Im Plus bist du an diesem Tag ab 195,40 $.",
                text.story(new FittingProduct(ProductFamily.WARRANT, call, List.of(), "")));
        assertEquals("Jeder Tag ohne Bewegung kostet etwa 3,10 €.", text.perDay(call).orElseThrow());
        assertEquals("Kaufen und wieder verkaufen kostet 28 €: 18 € Spanne und 9,80 € Gebühren.", text.costs(call));
    }

    @Test
    void saysWhenEverythingIsGone() {
        AnswerText text = new AnswerText(SHARE, expectation(View.FALLS, "170", null), "USD", TODAY);
        ProductAnswer turbo = answer(ProductType.TURBO_SHORT, "209", "640", "0.2", "-984", "-1", "188");
        String story = text.story(new FittingProduct(ProductFamily.KNOCK_OUT, turbo, List.of(), ""));
        assertTrue(story.contains("Fällt die Aktie bis zum 30. März auf 170 $, gewinnst du etwa 640 €."), story);
        assertTrue(story.contains("Steigt sie stattdessen um 10 %, ist der ganze Einsatz von 984 € weg."), story);
        assertTrue(story.contains("Berührt sie 209 $ (10 % höher), ist der Schein sofort wertlos."), story);
        assertTrue(story.contains("Passiert nichts, kommst du bis dahin ohne Gewinn und Verlust heraus."), story);
        assertTrue(story.contains("Im Plus bist du an diesem Tag unter 188 $."), story);
    }

    @Test
    void aQuietShareHasNoSentenceTwice() {
        AnswerText text = new AnswerText(SHARE, expectation(View.SIDEWAYS, "190", "171"), "USD", TODAY);
        ProductAnswer bonus = answer(ProductType.BONUS_CERTIFICATE, "150", "45", "45", "-60", "-0.06", null);
        String story = text.story(new FittingProduct(ProductFamily.BONUS, bonus, List.of(), ""));
        assertTrue(story.contains("Steht die Aktie am 30. März noch bei 190 $, gewinnst du etwa 45 €."), story);
        assertTrue(story.contains("ist der Bonus weg."), story);
        assertFalse(story.contains("Passiert nichts"), story);
        assertFalse(story.contains("Im Plus"), story);
    }

    @Test
    void doubtsNameTheRuleAndTheFigure() {
        AnswerText text = new AnswerText(SHARE, expectation(View.RISES, "212", "180"), "USD", TODAY);
        ProductAnswer call = answer(ProductType.CLASSIC_CALL, null, "640", "-85", "-98", "-0.1", "195.4");
        List<ProductRules.Check> checks = List.of(new ProductRules.Check(ProductRules.Rule.SPREAD, false, "Spanne 6,0 %"), new ProductRules.Check(ProductRules.Rule.PRICE, true, "kostet 8,20 EUR"));
        assertEquals(List.of("Spanne: Spanne 6,0 %"), text.doubts(new FittingProduct(ProductFamily.WARRANT, call, checks, "")));
    }

    @Test
    void amountsShowCentsOnlyWhereTheyMatter() {
        assertEquals("3,10 €", AnswerText.amount(Money.eur("-3.1")));
        assertEquals("1.240 €", AnswerText.amount(Money.eur("1239.6")));
        assertEquals("+640 €", AnswerText.signed(Money.eur("640.4")));
        assertEquals("−0,85 €", AnswerText.signed(Money.eur("-0.85")));
        assertEquals("0,00 €", AnswerText.signed(Money.eur("0.001")));
    }
}
