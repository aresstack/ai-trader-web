package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.PriceSpans.Move;
import com.aresstack.aitrader.application.briefing.PriceSpans.Span;
import com.aresstack.aitrader.application.research.history.DailyBar;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a price did over a week up to five years, from invented daily prices. */
class PriceSpansTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    /** One bar per weekday; the low is one below the close, the high one above. */
    private static List<DailyBar> bars(LocalDate from, ToDoubleFunction<LocalDate> close) {
        List<DailyBar> bars = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(TODAY); day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() > 5) continue;
            BigDecimal price = BigDecimal.valueOf(close.applyAsDouble(day));
            bars.add(new DailyBar(day, price, price.add(BigDecimal.ONE), price.subtract(BigDecimal.ONE), price, BigDecimal.valueOf(day.equals(TODAY) ? 10 : 1_000)));
        }
        return bars;
    }

    private static Move move(PriceSpans spans, Span span) {
        return spans.moves().get(span.ordinal());
    }

    @Test void everySpanIsMeasuredFromTheCloseBeforeIt() {
        // 100 until the end of 2024, then 120, and 90 since a week ago.
        List<DailyBar> bars = bars(LocalDate.of(2020, 12, 1), day -> day.getYear() < 2025 ? 100 : day.isBefore(LocalDate.of(2026, 2, 26)) ? 120 : 90);
        PriceSpans spans = PriceSpans.of(bars, List.of(), null, TODAY);
        assertEquals(6, spans.moves().size());
        assertEquals(-25, move(spans, Span.WEEK).percent(), 1e-9);
        assertEquals(LocalDate.of(2026, 2, 25), move(spans, Span.WEEK).since());
        assertEquals(-25, move(spans, Span.YEAR).percent(), 1e-9);
        assertEquals(-10, move(spans, Span.THREE_YEARS).percent(), 1e-9);
        assertEquals(new BigDecimal("121.0"), move(spans, Span.FIVE_YEARS).high());
        assertEquals(LocalDate.of(2025, 1, 1), move(spans, Span.FIVE_YEARS).highOn());
        assertEquals(new BigDecimal("89.0"), move(spans, Span.WEEK).low());
        assertEquals(new BigDecimal("91.0"), move(spans, Span.WEEK).high(), "das Hoch der Woche liegt nach dem Kurs, von dem aus gemessen wird");
        assertFalse(spans.compared());
    }

    @Test void theLivePriceCountsAndTheIndexIsMeasuredOverTheSameDays() {
        List<DailyBar> bars = bars(LocalDate.of(2020, 12, 1), day -> 100), index = bars(LocalDate.of(2024, 6, 3), day -> day.isBefore(LocalDate.of(2026, 1, 5)) ? 5_000 : 5_500);
        PriceSpans spans = PriceSpans.of(bars, index, new BigDecimal("104"), TODAY);
        assertEquals(4, move(spans, Span.WEEK).percent(), 1e-9);
        assertEquals(0, move(spans, Span.WEEK).index(), 1e-9);
        assertEquals(new BigDecimal("104"), move(spans, Span.MONTH).high());
        assertEquals(10, move(spans, Span.QUARTER).index(), 1e-9);
        assertEquals(-6, move(spans, Span.QUARTER).lead().orElseThrow(), 1e-9);
        assertNull(move(spans, Span.THREE_YEARS).index(), "so weit reichen die Kurse des Index nicht zurück");
        assertTrue(move(spans, Span.THREE_YEARS).lead().isEmpty());
        assertTrue(spans.compared());
    }

    @Test void aYoungShareSaysWhichSpansItDoesNotKnow() {
        PriceSpans spans = PriceSpans.of(bars(LocalDate.of(2025, 11, 20), day -> 50), List.of(), null, TODAY);
        assertEquals(List.of(true, true, true, false, false, false), spans.moves().stream().map(Move::known).toList());
        assertEquals(List.of(5, 30), spans.averages().stream().map(PriceSpans.Average::sessions).toList());
        assertFalse(spans.isEmpty());
        PriceSpans none = PriceSpans.of(List.of(), List.of(), null, TODAY);
        assertTrue(none.isEmpty());
        assertTrue(PriceSpans.of(bars(TODAY, day -> 50), List.of(), null, TODAY).isEmpty(), "der erste Handelstag hat keinen Kurs davor");
    }

    @Test void oneSentenceSaysHowTheYearWentAndWhetherTheIndexDidBetter() {
        List<DailyBar> bars = bars(LocalDate.of(2020, 12, 1), day -> 100), index = bars(LocalDate.of(2020, 12, 1), day -> day.isBefore(LocalDate.of(2026, 1, 5)) ? 5_000 : 5_500);
        assertEquals("In einem Jahr +15 %, besser als der DEMO 30 mit +10 %", PriceSpans.of(bars, index, new BigDecimal("115"), TODAY).sentence("DEMO 30"));
        assertEquals("In einem Jahr −4 %, schlechter als der DEMO 30 mit +10 %", PriceSpans.of(bars, index, new BigDecimal("96"), TODAY).sentence("DEMO 30"));
        assertEquals("In einem Jahr +10,2 %, so viel wie der DEMO 30", PriceSpans.of(bars, index, new BigDecimal("110.2"), TODAY).sentence("DEMO 30"));
        assertEquals("In einem Jahr unverändert", PriceSpans.of(bars, List.of(), null, TODAY).sentence(""));
        assertEquals("In drei Monaten +4 %", PriceSpans.of(bars(LocalDate.of(2025, 11, 20), day -> 50), List.of(), new BigDecimal("52"), TODAY).sentence(""));
        assertEquals("", PriceSpans.of(List.of(), List.of(), null, TODAY).sentence("DEMO 30"));
    }

    @Test void averagesCountTheRunningDayInThePriceButNotInTheVolume() {
        List<DailyBar> bars = bars(LocalDate.of(2024, 6, 3), day -> day.equals(TODAY) ? 110 : 100);
        PriceSpans spans = PriceSpans.of(bars, List.of(), null, TODAY);
        assertEquals(List.of(5, 30, 100, 250), spans.averages().stream().map(PriceSpans.Average::sessions).toList());
        PriceSpans.Average week = spans.averages().getFirst();
        assertEquals(0, new BigDecimal("102").compareTo(week.price()));
        assertEquals((110 / 102.0 - 1) * 100, week.percent(), 1e-9);
        assertEquals(1_000, week.volume(), 1e-9, "von heute ist erst ein Teil gehandelt");
        assertEquals(802, PriceSpans.of(bars, List.of(), null, TODAY.plusDays(1)).averages().getFirst().volume(), 1e-9, "am nächsten Tag zählt der Tag ganz");
    }
}
