package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An index seen through its members, and a derivative seen through its levels. */
class IndexAndProductTest {
    private static final Map<String, Double> MOVES = Map.of(Market.CHIP, 3.0, Market.CHIP_B, 1.0, Market.CHIP_C, -2.0, Market.CHIP_D, 0.5, Market.IRISH_CHIP, 2.0);

    private static IndexPulse pulse(Map<String, DailySeries> series) {
        return IndexPulse.of(Market.MAP.index(Market.SP500).orElseThrow().members().orElseThrow(), member -> Optional.ofNullable(series.get(member.isin())), Market.DIRECTORY);
    }

    private static Map<String, DailySeries> known() {
        Map<String, DailySeries> series = new HashMap<>();
        MOVES.forEach((isin, percent) -> series.put(isin, Market.series(isin, isin, "USD", Market.quiet(30, 100, percent))));
        return series;
    }

    @Test void anIndexNamesItsWinnersLosersAndIndustries() {
        IndexPulse pulse = pulse(known());
        assertEquals(6, pulse.members());
        assertEquals(Samples.TODAY, pulse.session());
        assertEquals(List.of("Demo Chip Corp", "Emerald Devices"), pulse.winners(2).stream().map(IndexPulse.MemberMove::name).toList());
        assertEquals(List.of("Gamma Wafer"), pulse.losers(3).stream().map(IndexPulse.MemberMove::name).toList());
        assertEquals("4 von 5 im Plus", pulse.breadth());
        assertEquals("Fast alle steigen", pulse.text());
        assertEquals("Halbleiter", pulse.sections().getFirst().industry());
        assertEquals(5, pulse.sections().getFirst().members());
        assertEquals(0.9, pulse.sections().getFirst().percent(), 0.01);
        assertEquals("Banken", pulse.sections().getLast().industry());
        assertEquals(null, pulse.sections().getLast().percent());
    }

    @Test void aFewFreshPricesDoNotMakeANewDay() {
        Map<String, DailySeries> series = known();
        // Only one member has a price of the next day so far.
        var bars = new java.util.ArrayList<>(series.get(Market.CHIP).bars());
        bars.add(Samples.bar(Samples.TODAY.plusDays(1), 120));
        series.put(Market.CHIP, Market.series(Market.CHIP, "Demo Chip Corp", "USD", bars));
        IndexPulse pulse = pulse(series);
        assertEquals(Samples.TODAY, pulse.session());
        assertEquals(3, pulse.moves().getFirst().percent(), 0.01, "der Kurs von morgen zählt noch nicht mit");
    }

    @Test void withoutPricesTheMembersAreStillListed() {
        IndexPulse pulse = pulse(Map.of());
        assertEquals(6, pulse.members());
        assertFalse(pulse.telling());
        assertEquals("", pulse.breadth());
        assertEquals("", pulse.text());
        assertEquals(2, pulse.sections().size());
        assertEquals("", pulse(Map.of(Market.CHIP, Market.series(Market.CHIP, "Demo", "USD", Market.quiet(30, 100, 3)))).text(), "ein Wert spricht nicht für den Index");
    }

    @Test void theIndustryThatPullsTheIndexIsNamed() {
        IndexPulse pulse = pulse(known());
        assertEquals("Halbleiter (+0,9 %) steigen am stärksten", pulse.leaders(0.7));
        assertEquals("", pulse.leaders(-0.7), "keine Branche ging den Weg des Index");
        assertEquals("", pulse(Map.of(Market.CHIP, known().get(Market.CHIP))).leaders(0.7), "ein Wert spricht nicht für den Index");
    }

    // ── Derivatives ───────────────────────────────────────────

    private static final Instrument SHARE = Market.share(Market.CHIP, "Demo Chip Corp");
    private static final LocalDate TODAY = Samples.TODAY;

    private static ProductState state(ProductType type, String strike, String barrier, LocalDate end, String underlying, String price) {
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("P", "", "", "Demo"), type, Optional.empty(), "EUR", "EUR", new BigDecimal(strike), null,
                barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), end, null, null, false, false, "Demo Bank", Set.of(), "Demo", Market.AT);
        return new ProductState(terms, SHARE, underlying == null ? null : new BigDecimal(underlying), price == null ? null : new BigDecimal(price));
    }

    @Test void aKnockOutSaysHowFarItsEndIsAway() {
        ProductState turbo = state(ProductType.TURBO_LONG, "80", "80", null, "100", "2.00");
        assertEquals("Turbo Long auf Demo Chip Corp, gewinnt, wenn der Kurs steigt", turbo.summary());
        assertEquals(20, turbo.toKnockOut().orElseThrow(), 0.001);
        assertEquals("20 % bis zum Knock-out", turbo.text(TODAY));
        assertEquals(5, turbo.leverage().orElseThrow(), 0.001);
        assertTrue(state(ProductType.TURBO_LONG, "96", "96", null, "100", "0.4").text(TODAY).startsWith("Vorsicht: Nur noch 4"));
        assertEquals("Die Knock-out-Schwelle ist erreicht, der Schein ist verfallen", state(ProductType.TURBO_LONG, "101", "101", null, "100", "0.001").text(TODAY));
        ProductState shortTurbo = state(ProductType.TURBO_SHORT, "120", "120", null, "100", "2.00");
        assertEquals(20, shortTurbo.toKnockOut().orElseThrow(), 0.001);
        assertTrue(shortTurbo.summary().endsWith("gewinnt, wenn der Kurs fällt"));
        assertEquals(List.of("Basiswert", "Knock-out", "Hebel", "Bezugsverhältnis", "Herausgeber"), turbo.lines(TODAY).stream().map(ProductState.Line::label).toList());
        assertTrue(turbo.lines(TODAY).get(1).value().contains("(20 % entfernt)"), turbo.lines(TODAY).get(1).value());
    }

    @Test void aWarrantSaysWhetherItIsInTheMoneyAndWhenItEnds() {
        LocalDate june = LocalDate.of(2026, 6, 19);
        assertEquals("Im Geld: Der Kurs steht 10 % auf der richtigen Seite", state(ProductType.CLASSIC_CALL, "90", null, june, "100", "1.5").text(TODAY));
        assertEquals("Aus dem Geld: Der Kurs muss noch 10 % laufen", state(ProductType.CLASSIC_CALL, "110", null, june, "100", "0.3").text(TODAY));
        assertEquals("Aus dem Geld: Der Kurs muss noch 10 % laufen", state(ProductType.CLASSIC_PUT, "90", null, june, "100", "0.3").text(TODAY));
        assertEquals("Läuft in 9 Tagen ab", state(ProductType.CLASSIC_CALL, "90", null, TODAY.plusDays(9), "100", "1").text(TODAY));
        assertEquals("Läuft morgen ab", state(ProductType.CLASSIC_CALL, "90", null, TODAY.plusDays(1), "100", "1").text(TODAY));
        assertTrue(state(ProductType.CLASSIC_CALL, "90", null, TODAY.minusDays(1), "100", "1").text(TODAY).startsWith("Abgelaufen am"));
        assertTrue(state(ProductType.CLASSIC_CALL, "90", null, june, null, null).text(TODAY).startsWith("Läuft noch bis"));
        assertTrue(state(ProductType.CLASSIC_CALL, "90", null, june, null, null).leverage().isEmpty());
    }
}
