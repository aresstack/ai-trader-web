package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.KeyFigures.Figure;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.research.finder.ComparisonSheet.Cell;
import demo.ui.fx.research.finder.ComparisonSheet.Line;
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

/** What the table of the comparison says about the products and which answer is the best. */
class ComparisonSheetTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-03-02");
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "DMO", "Aktie", "", "", null, List.of());

    /** @param results the target reached, nothing happened, the bad case */
    private static ProductAnswer answer(String wkn, ProductType type, String barrier, String breakEven, Fit fit, boolean stop, String... results) {
        LocalDate end = barrier == null ? LocalDate.parse("2026-09-18") : null;
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.ofWkn(wkn, ""), type, Optional.empty(), "EUR", "EUR", new BigDecimal("100"), null, barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"),
                end, end, null, false, false, "Demo Emittent", Set.of(), "Test", Instant.parse("2026-03-02T09:30:00Z"));
        Outcome bad = outcome(results[2]);
        return new ProductAnswer(terms, new BigDecimal("0.99"), new BigDecimal("1.00"), new BigDecimal("1000"), Money.eur("1000"), outcome(results[0]), outcome(results[1]), outcome("-60"), stop ? outcome("-120") : bad,
                stop ? Optional.of(bad) : Optional.empty(), Optional.of(new BigDecimal(breakEven)), Money.eur("1.5"), barrier == null ? Optional.empty() : Optional.of(new BigDecimal("0.1")), Money.eur("10"), Optional.of(Money.eur("7.8")),
                Money.eur("1000"), BigDecimal.TEN, Optional.empty(), Optional.empty(), false, Optional.empty(), fit, 1, List.of());
    }

    private static Outcome outcome(String result) {
        return new Outcome(new BigDecimal("100"), BigDecimal.ONE, Money.eur(result), new BigDecimal(result).movePointLeft(3), false);
    }

    private static Compared compared(int slot, ProductAnswer answer, Figure... figures) {
        ProductPurchase purchase = new ProductPurchase() {
            @Override public ProductAnswer answer() {
                return answer;
            }

            @Override public ProductCurve curve() {
                throw new UnsupportedOperationException();
            }

            @Override public Outcome sell(double underlying, int day, double volatilityShift) {
                throw new UnsupportedOperationException();
            }
        };
        return new Compared(slot == Compared.SHARE ? "SHARE" : answer.terms().product().wkn(), "", slot, slot == 0, true, purchase, List.of(figures));
    }

    private static ComparisonSheet sheet(Expectation.View view, Compared... products) {
        Expectation expectation = new Expectation(view, new BigDecimal(view == Expectation.View.FALLS ? "90" : "110"), 28, Money.eur("1000"), Money.eur("100"), new BigDecimal("96"));
        return ComparisonSheet.of(List.of(products), new AnswerText(SHARE, expectation, "EUR", TODAY), "EUR", null, TODAY);
    }

    private static Line line(ComparisonSheet sheet, String name) {
        return sheet.lines().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError(name + " in " + names(sheet)));
    }

    private static List<String> names(ComparisonSheet sheet) {
        return sheet.lines().stream().map(Line::name).toList();
    }

    private static List<String> best(ComparisonSheet sheet, String name) {
        return line(sheet, name).cells().entrySet().stream().filter(each -> each.getValue().best()).map(java.util.Map.Entry::getKey).sorted().toList();
    }

    @Test void theBestAnswerIsMarkedAmongTheProductsThatFit() {
        ComparisonSheet sheet = sheet(Expectation.View.RISES, compared(0, answer("DEMO01", ProductType.CLASSIC_CALL, null, "104", Fit.SUITABLE, true, "300", "-40", "-90")),
                compared(1, answer("DEMO02", ProductType.TURBO_LONG, "90", "101", Fit.SUITABLE, true, "250", "-10", "-90")),
                compared(2, answer("DEMO03", ProductType.CLASSIC_CALL, null, "100.5", Fit.ENDS_BEFORE, true, "900", "900", "900")),
                compared(Compared.SHARE, answer("DEMO", ProductType.CLASSIC_CALL, null, "100", Fit.SUITABLE, true, "950", "-1", "-40")));
        assertEquals(List.of("DEMO01"), best(sheet, "Ziel erreicht"), "Neither the share nor what does not fit is in the race.");
        assertEquals(List.of("DEMO02"), best(sheet, "Nichts passiert"));
        assertEquals(List.of(), best(sheet, "Schlechter Fall"), "Where all are equal nobody wins.");
        assertEquals(List.of("DEMO02"), best(sheet, "Im Plus ab"), "The one that is in the black first.");
        assertEquals(List.of(), best(sheet, "Einsatz"), "More or less money is neither good nor bad.");
        assertEquals(new Cell("+300 €", "+30 %", "Steigt die Aktie bis zum 30. März auf 110 €, gewinnst du etwa 300 €.", true), line(sheet, "Ziel erreicht").cells().get("DEMO01"));
    }

    @Test void whoeverExpectsFallingPricesIsInTheBlackBelow() {
        ComparisonSheet sheet = sheet(Expectation.View.FALLS, compared(0, answer("DEMO01", ProductType.CLASSIC_PUT, null, "97", Fit.SUITABLE, true, "300", "-40", "-90")),
                compared(1, answer("DEMO02", ProductType.TURBO_SHORT, "110", "99", Fit.SUITABLE, true, "250", "-10", "-80")));
        assertEquals(List.of("DEMO02"), best(sheet, "Im Plus ab"));
    }

    @Test void onlyLinesThatSaySomethingAreThere() {
        Compared call = compared(0, answer("DEMO01", ProductType.CLASSIC_CALL, null, "104", Fit.SUITABLE, false, "300", "-40", "-90"));
        List<String> plain = names(sheet(Expectation.View.RISES, call));
        assertFalse(plain.contains("Schwelle"), "No product has one.");
        assertFalse(plain.contains("10 % dagegen"), "Without a stop that is the bad case.");
        assertFalse(plain.contains(ComparisonSheet.FIGURES));
        ComparisonSheet more = sheet(Expectation.View.RISES, call, compared(1, answer("DEMO02", ProductType.TURBO_LONG, "90", "101", Fit.SUITABLE, false, "250", "-10", "-90")));
        assertEquals("10 %", line(more, "Schwelle").cells().get("DEMO02").text());
        assertEquals("–", line(more, "Schwelle").cells().get("DEMO01").text());
        assertEquals("ohne Ende", line(more, "Letzter Tag").cells().get("DEMO02").text());
    }

    @Test void figuresAllProductsHaveComeFirst() {
        ComparisonSheet sheet = sheet(Expectation.View.RISES,
                compared(0, answer("DEMO01", ProductType.CLASSIC_CALL, null, "104", Fit.SUITABLE, true, "300", "-40", "-90"), new Figure("Basispreis", "100 €"), new Figure("Omega", "5,1"), new Figure("Theta", "−0,01 € am Tag"), new Figure("Spanne", "1 %")),
                compared(1, answer("DEMO02", ProductType.DISCOUNT_CERTIFICATE, null, "101", Fit.SUITABLE, true, "250", "-10", "-90"), new Figure("Cap", "120 €"), new Figure("Maximalrendite", "15 % (51 % im Jahr)"), new Figure("Spanne", "0,1 %")));
        List<String> names = names(sheet);
        assertEquals(List.of("Spanne", "Basispreis", "Omega", "Theta", "Cap", "Maximalrendite").stream().sorted().toList(), names.subList(names.indexOf(ComparisonSheet.FIGURES) + 1, names.size()).stream().sorted().toList());
        assertEquals("Spanne", names.get(names.indexOf(ComparisonSheet.FIGURES) + 1));
        assertTrue(names.indexOf("Omega") < names.indexOf("Theta") && names.indexOf("Cap") < names.indexOf("Maximalrendite"), "What belongs together stays together: " + names);
        assertEquals(new Cell("15 %", "51 % im Jahr", "15 % (51 % im Jahr)", false), line(sheet, "Maximalrendite").cells().get("DEMO02"));
        assertEquals(new Cell("−0,01 €", "am Tag", "−0,01 € am Tag", false), line(sheet, "Theta").cells().get("DEMO01"));
        assertEquals(names.size(), Set.copyOf(names).size(), "No line stands there twice.");
        assertTrue(line(sheet, ComparisonSheet.FIGURES).heading());
    }
}
