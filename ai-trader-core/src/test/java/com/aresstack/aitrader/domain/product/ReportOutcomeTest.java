package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import static com.aresstack.aitrader.domain.product.SimpleProducts.PRODUCT;
import static com.aresstack.aitrader.domain.product.SimpleProducts.SHARE;
import static com.aresstack.aitrader.domain.product.SimpleProducts.TODAY;
import static com.aresstack.aitrader.domain.product.SimpleProducts.pieces;
import static com.aresstack.aitrader.domain.product.SimpleProducts.terms;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportOutcomeTest {
    private static final LocalDate MORNING_AFTER = TODAY.plusDays(2);

    /** A share at 100 and a product valued by the usual formula, so what the markets expect makes it dearer or cheaper. */
    private static ProductSituation situation(DerivativeTerms terms, int days, double volatility, boolean fitted, Holding holding) {
        ProductCurve curve = new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return 100; }
            @Override public double price() { return worth(100, 0, 0, false); }
            @Override public double spread() { return 0.02; }
            @Override public OptionalInt days() { return OptionalInt.of(days); }
            @Override public OptionalDouble volatility() { return OptionalDouble.of(volatility); }
            @Override public boolean volatilityFitted() { return fitted; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                LocalDate then = TODAY.plusDays(day);
                return settled(day) ? ProductPricing.payout(terms, underlying, touched, 0, then).orElseThrow()
                        : ProductPricing.value(terms, new PricingPoint(underlying, 0, volatility + shift, 0, (days - day) / 365.0, touched, then), 0).orElseThrow();
            }
        };
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        BigDecimal bid = BigDecimal.valueOf(curve.price() - 0.01), ask = BigDecimal.valueOf(curve.price() + 0.01);
        return new ProductSituation(link, holding, new Prices(bid, ask, new BigDecimal("100"), null), curve, "", TODAY);
    }

    private static ProductSituation call(int days, Holding holding) {
        return situation(terms(ProductType.CLASSIC_CALL, "100", null, null, days), days, 0.60, true, holding);
    }

    private static ProductSituation knockOut(String barrier) {
        return SimpleProducts.situation(terms(ProductType.TURBO_LONG, barrier, null, barrier, null), null, pieces(100, null));
    }

    @Test void aCallLosesItsPremiumWithTheFiguresWhateverComesOut() {
        ReportOutcome outcome = ReportOutcome.of(call(30, pieces(1000, "0.50")), MORNING_AFTER, 7).orElseThrow();
        assertEquals(0.60, outcome.expected().orElseThrow());
        // 0.6² − (7 % · 1.4826)² · 365 / 30
        assertEquals(0.479, outcome.expectedAfter().orElseThrow(), 0.001);
        assertTrue(outcome.still().change() < -0.2, "nothing happened, and it still lost: " + outcome.still().change());
        assertTrue(outcome.up().change() > 0.2 && outcome.down().change() < -0.5, outcome.toString());
        double needed = outcome.needed().orElseThrow().doubleValue();
        assertEquals(0.03, needed, 0.0025, "the right direction alone is not enough");
        assertEquals("Erst wenn die Aktie danach um etwa 3 % steigt, ist der Schein mehr wert als jetzt.", outcome.sentence());
        assertEquals("Vor den Zahlen rechnen alle mit einem Sprung, und das macht den Schein teurer. Danach fällt dieser Aufschlag weg, etwa 20 % vom Wert: "
                + "Die erwartete Schwankung sinkt von etwa 60 % auf etwa 48 %.", outcome.reason());
    }

    @Test void theAmountsAreThoseOfTheHolding() {
        ReportOutcome outcome = ReportOutcome.of(call(30, pieces(1000, "0.50")), MORNING_AFTER, 7).orElseThrow();
        String amounts = "jetzt " + ProductText.about(outcome.now()) + ", danach bei +7 % etwa " + ProductText.about(outcome.up().value()) + ", ohne Bewegung etwa "
                + ProductText.about(outcome.still().value()) + ", bei −7 % etwa " + ProductText.about(outcome.down().value());
        assertEquals(amounts, outcome.amounts());
        assertTrue(outcome.now().amount().compareTo(new BigDecimal("100")) > 0, "a thousand pieces, not one: " + outcome.now());
    }

    private static String table(ReportOutcome outcome) {
        return String.join("; ", outcome.rows().stream().map(row -> row.move() + " | " + row.value() + " | " + row.change() + " | " + row.gain()).toList());
    }

    @Test void theTableSaysWhatASaleBringsAndWhatThatChanges() {
        DerivativeTerms call = terms(ProductType.CLASSIC_CALL, "100", null, null, 30);
        assertEquals("+6 % | 1.040 € | +550 € | 1; ohne Bewegung | 440 € | −50 € | -1; −6 % | 440 € | −50 € | -1",
                table(ReportOutcome.of(SimpleProducts.situation(call, 30, pieces(1000, "0.40")), TODAY.plusDays(3), 6).orElseThrow()));
        assertEquals("+6 % | 1,04 € | +0,55 € | 1; ohne Bewegung | 0,44 € | −0,05 € | -1; −6 % | 0,44 € | −0,05 € | -1",
                table(ReportOutcome.of(SimpleProducts.situation(call, 30, null), TODAY.plusDays(3), 6).orElseThrow()), "cents for a single piece");
        assertTrue(table(ReportOutcome.of(knockOut("95"), MORNING_AFTER, 6).orElseThrow()).endsWith("−6 % | Knock-out | −49,00 € | -1"));
    }

    @Test void whoBuysBeforeNeedsTheSpreadAsWell() {
        ReportOutcome held = ReportOutcome.of(call(30, pieces(1000, "0.50")), MORNING_AFTER, 7).orElseThrow();
        ReportOutcome bought = ReportOutcome.of(call(30, null), MORNING_AFTER, 7).orElseThrow();
        assertFalse(bought.held());
        assertTrue(bought.needed().orElseThrow().compareTo(held.needed().orElseThrow()) > 0);
        assertEquals("Kaufst du vorher, muss die Aktie danach um etwa 3 % steigen, damit du im Plus bist.", bought.sentence());
    }

    @Test void theLongerItRunsTheLessTheFiguresWeigh() {
        ReportOutcome soon = ReportOutcome.of(call(20, null), MORNING_AFTER, 7).orElseThrow(), late = ReportOutcome.of(call(300, null), MORNING_AFTER, 7).orElseThrow();
        assertTrue(soon.premium() > 5 * late.premium(), soon.premium() + " " + late.premium());
        assertTrue(soon.expectedAfter().orElseThrow() < 0.45 && late.expectedAfter().orElseThrow() > 0.58);
    }

    @Test void aJumpThatDoesNotDoIsNamed() {
        // Three weeks of waiting cost more than the usual jump brings.
        ReportOutcome outcome = ReportOutcome.of(call(30, null), TODAY.plusDays(22), 3).orElseThrow();
        assertTrue(outcome.needed().orElseThrow().doubleValue() > 0.03, outcome.needed().toString());
        assertTrue(outcome.sentence().endsWith("damit du im Plus bist. Das ist mehr als üblich."), outcome.sentence());
    }

    @Test void aPutWaitsForTheOtherDirection() {
        ProductSituation put = situation(terms(ProductType.CLASSIC_PUT, "100", null, null, 30), 30, 0.60, true, pieces(100, null));
        ReportOutcome outcome = ReportOutcome.of(put, MORNING_AFTER, 7).orElseThrow();
        assertEquals("Erst wenn die Aktie danach um etwa 3 % fällt, ist der Schein mehr wert als jetzt.", outcome.sentence());
    }

    @Test void aProductThatLivesFromCalmGainsWithTheFigures() {
        // Its highest payout is nearly reached; only the fear of the figures keeps it below.
        ProductSituation discount = situation(terms(ProductType.DISCOUNT_CALL, "80", "90", null, 30), 30, 0.60, true, null);
        ReportOutcome outcome = ReportOutcome.of(discount, MORNING_AFTER, 7).orElseThrow();
        assertTrue(outcome.premium() < 0 && outcome.still().change() > 0, outcome.toString());
        assertEquals("", outcome.reason());
        assertTrue(outcome.sentence().startsWith("Kaufst du vorher, bist du danach im Plus, solange die Aktie nicht mehr als etwa ") && outcome.sentence().endsWith(" % fällt."), outcome.sentence());
    }

    @Test void aFluctuationTakenFromElsewhereContainsNoJump() {
        ProductSituation borrowed = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 30), 30, 0.60, false, null);
        ReportOutcome outcome = ReportOutcome.of(borrowed, MORNING_AFTER, 7).orElseThrow();
        assertEquals(outcome.expected(), outcome.expectedAfter());
        assertEquals("", outcome.reason());
    }

    @Test void theUsualMoveMayAlreadyEndAKnockOut() {
        ReportOutcome outcome = ReportOutcome.of(knockOut("95"), MORNING_AFTER, 6).orElseThrow();
        assertTrue(outcome.down().ended());
        assertFalse(outcome.up().ended());
        assertTrue(outcome.expected().isEmpty() && outcome.reason().isEmpty());
        assertTrue(outcome.sentence().startsWith("Fällt die Aktie danach um die üblichen 6 %, ist der Knock-out erreicht und der Schein verfallen."), outcome.sentence());
        assertTrue(outcome.amounts().endsWith("bei −6 % Knock-out"), outcome.amounts());
    }

    @Test void aKnockOutNearTheUsualMoveIsNamedAsWell() {
        assertTrue(ReportOutcome.of(knockOut("91"), MORNING_AFTER, 6).orElseThrow().sentence()
                .startsWith("Bis zum Knock-out sind es nur 9 %, und jeder zweite Sprung ist größer als die üblichen 6 %."));
        assertFalse(ReportOutcome.of(knockOut("80"), MORNING_AFTER, 6).orElseThrow().sentence().contains("Knock-out"));
    }

    @Test void whatCannotBeToldIsLeftOut() {
        assertTrue(ReportOutcome.of(call(30, null), MORNING_AFTER, 0).isEmpty(), "nobody knows how far it usually jumps");
        assertTrue(ReportOutcome.of(call(30, null), TODAY.plusDays(31), 7).isEmpty(), "it ends before the figures");
        assertTrue(ReportOutcome.of(call(30, null), TODAY.plusDays(30), 7).isPresent(), "on the last day the payout counts");
        assertTrue(ReportOutcome.of(ProductSituation.loading(call(30, null).link(), null, TODAY), MORNING_AFTER, 7).isEmpty(), "its prices are still on their way");
    }
}
