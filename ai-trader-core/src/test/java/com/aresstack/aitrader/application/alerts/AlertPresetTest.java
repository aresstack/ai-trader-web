package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the program offers before the user types anything. */
class AlertPresetTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");

    private static BigDecimal of(String number) {
        return new BigDecimal(number);
    }

    /** One candle a day, a point wide around each of these prices. */
    private static List<Candle> days(double... middles) {
        List<Candle> days = new ArrayList<>();
        for (int i = 0; i < middles.length; i++) {
            BigDecimal middle = BigDecimal.valueOf(middles[i]);
            days.add(new Candle(NOW.minus(middles.length - i, ChronoUnit.DAYS), middle, middle.add(BigDecimal.ONE), middle.subtract(BigDecimal.ONE), middle, 1000));
        }
        return days;
    }

    private static List<String> offered(String now, List<Candle> days, String paid) {
        return AlertPreset.around(of(now), days, paid == null ? null : of(paid)).stream()
                .map(preset -> preset.label() + " " + preset.price() + (preset.above() ? " ▲" : " ▼")).toList();
    }

    @Test void theLastTurnsRoundMarksAndShares() {
        List<Candle> days = days(90, 95, 100, 106, 109, 107, 103, 98, 96, 95, 97, 99, 101, 101);
        assertEquals(List.of("Letztes Hoch 110.00 ▲", "Letztes Tief 94.00 ▼", "Runde Marke 100.00 ▼", "+5 % 106.10 ▲", "−5 % 95.96 ▼"),
                offered("101.01", days, null));
    }

    @Test void whatWasPaidComesFirstAndNothingIsOfferedTwice() {
        // The round mark 40 lies next to −5 %, so only one of the two is offered.
        assertEquals(List.of("Einstand 41.30 ▼", "Runde Marke 45.00 ▲", "Runde Marke 40.00 ▼", "+5 % 44.10 ▲"), offered("42.00", List.of(), "41.30"));
    }

    @Test void roundMarksFitEveryPrice() {
        rounds("24300", "24000", "25000");
        rounds("48.20", "45", "50");
        rounds("42.39", "40", "45");
        rounds("35", "30", "40");
        rounds("40", "35", "45");
        rounds("28.69", "25", "30");
        rounds("0.675", "0.6", "0.7");
        rounds("8.32", "8", "9");
        rounds("215.29", "200", "220");
        rounds("0.02", "0.019", "0.021");
        // A mark the price is standing on is none to wait for.
        rounds("100", "90", "110");
        rounds("99.90", "90", "110");
    }

    private static void rounds(String now, String below, String above) {
        assertEquals(List.of(below, above), List.of(AlertPreset.round(of(now), false).stripTrailingZeros().toPlainString(),
                AlertPreset.round(of(now), true).stripTrailingZeros().toPlainString()), now);
    }

    @Test void withoutAPriceThereIsNothingToOffer() {
        assertTrue(AlertPreset.around(null, List.of(), of("10")).isEmpty());
        assertTrue(offered("50", days(200, 201, 202, 203, 202, 201, 200, 199, 198), null).stream().noneMatch(offer -> offer.startsWith("Letztes")),
                "a high four times as far up says nothing about today");
    }

    @Test void thePreviewSaysHowFarItIsAndWhenItWaitsForAReturn() {
        Instrument share = new Instrument("DEMO1", "Demo AG", "", "EUR");
        Listing venue = new Listing(new ListingId("DEMO1@XETRA"), "DEMO1", "XETRA", "Xetra", "EUR", BigDecimal.ONE);
        Spot spot = Spot.of(of("101.00"), NOW);
        AlertPreview below = AlertPreview.of(AlertRequest.below(share, venue, of("98")), spot, NOW);
        assertEquals("unter 98,00 €", below.text());
        assertEquals("noch 3,0 %", below.way());
        assertEquals("", below.hint());
        assertEquals(of("98"), below.mark());
        AlertPreview there = AlertPreview.of(AlertRequest.of(share, venue, PriceCondition.below(of("105"))), spot, NOW);
        assertTrue(there.hint().startsWith("Der Kurs steht schon darunter."), there.hint());
        assertEquals("", AlertPreview.of(AlertRequest.below(share, venue, of("98")), null, NOW).way(), "without a price there is no way");
    }
}
