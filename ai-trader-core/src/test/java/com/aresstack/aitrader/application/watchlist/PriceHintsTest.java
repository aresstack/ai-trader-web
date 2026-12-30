package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint.Symbol;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static com.aresstack.aitrader.application.watchlist.Watching.texts;
import static com.aresstack.aitrader.application.watchlist.Watching.watched;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceHintsTest {
    private final PriceHints source = new PriceHints(null, null, null, null);

    private List<WatchHint> hints(MarketDataSnapshot price) {
        return source.hints(watched(price)).stream().sorted(java.util.Comparator.reverseOrder()).toList();
    }

    @Test void anOrdinaryDaySaysNothing() {
        assertEquals(List.of(), hints(price("101.5", "101")));
        assertEquals(List.of(), source.hints(new Watched(Watching.ENTRY, price("50", "101"), null, null, List.of(), EVENING)),
                "without daily prices nobody knows what is usual");
        assertEquals(List.of(), source.hints(watched(null)));
    }

    @Test void aMoveFarBeyondTheUsualOneStandsOut() {
        List<WatchHint> hints = hints(price("93", "101"));
        assertEquals(List.of("fällt ungewöhnlich stark"), texts(hints));
        assertTrue(hints.getFirst().attention());
        assertEquals("−7,9 % heute, üblich sind an einem ruhigen Tag 1 %.", hints.getFirst().detail());
        assertEquals(List.of("steigt ungewöhnlich stark"), texts(hints(price("106", "101"))));
        assertEquals(List.of(), hints(price("99", "101")), "two percent are not three times the usual one");
    }

    @Test void newLowsAndHighsOfTheYearAreMeasuredByTheDaysBefore() {
        List<WatchHint> low = hints(price("81", "81", "79.5", "82", null, EVENING.toInstant()));
        assertEquals("neues Jahrestief", low.getFirst().text());
        assertEquals(Symbol.LOW, low.getFirst().symbol());
        assertEquals("Heute so billig wie nie in den letzten 52 Wochen: 79,50 $. Das Tief davor waren 80,00 $ am 4. Mai.", low.getFirst().detail());
        assertEquals("neues Jahreshoch", hints(price("130.5", "130")).getFirst().text());
        assertEquals(List.of("−19,1 % in vier Wochen", "nahe am Jahrestief"), texts(hints(price("80.9", "81"))));
        assertEquals(List.of(), hints(price("93", "93")));
    }

    @Test void yesterdaysMoveIsToldAsPast() {
        var yesterday = EVENING.minusDays(1).toInstant();
        Watched morning = new Watched(Watching.ENTRY, price("93", "101", "93", "101", null, yesterday),
                Watching.figures(TODAY.minusDays(2)), null, List.of(), EVENING.withHour(8));
        WatchHint hint = source.hints(morning).getFirst();
        assertEquals("fiel ungewöhnlich stark", hint.text());
        assertEquals("−7,9 % gestern, üblich sind an einem ruhigen Tag 1 %.", hint.detail());
        assertTrue(!hint.attention(), "it is not today's business any more");
    }

    @Test void muchMoreTradingThanUsual() {
        assertEquals(List.of("doppelt so viel Handel"), texts(hints(price("101", "101", "101", "101", "2100000", EVENING.toInstant()))));
        WatchHint hint = hints(price("101", "101", "101", "101", "4200000", EVENING.toInstant())).getFirst();
        assertEquals("4× so viel Handel", hint.text());
        assertEquals("Schon 4,2 Mio. Stück gehandelt heute, an einem üblichen ganzen Tag sind es 1 Mio. Stück.", hint.detail());
        assertEquals(List.of(), hints(price("101", "101", "101", "101", "1500000", EVENING.toInstant())));
    }

    @Test void aFallOverWeeksIsTold() {
        WatchHint hint = hints(price("88", "88.5")).getFirst();
        assertEquals("−12 % in vier Wochen", hint.text());
        assertEquals(Symbol.PULLBACK, hint.symbol());
        assertFalse(hint.attention(), "it is no matter of today");
        assertEquals(List.of(), hints(price("92", "92.5")), "that much comes and goes");
        List<BigDecimal> weeks = Watching.figures(TODAY.minusDays(1)).weeks();
        WatchFigures lively = new WatchFigures(Watching.figures(TODAY.minusDays(1)).newest(), null, weeks, null, 2.5, List.of(), EVENING.toInstant());
        assertEquals(List.of(), source.hints(new Watched(Watching.ENTRY, price("88", "88.5"), lively, null, List.of(), EVENING)),
                "a price that moves 2.5 % every day has often lost 12 % in a month");
    }

    @Test void whatTheRadarKnowsAboutAFallIsToldWithItsReason() {
        FallsForTest falls = new FallsForTest();
        PriceHints informed = new PriceHints(null, null, falls.falls, null);
        falls.tell(falls.fall(-8.4, PullbackTrend.Turn.FALLING, null));
        WatchHint hint = informed.hints(watched(price("101", "101"))).getFirst();
        assertEquals("−8,4 % in einer Woche", hint.text());
        assertEquals("−8,4 % in einer Woche, fällt noch.", hint.detail());
        falls.tell(falls.fall(-8.4, PullbackTrend.Turn.TURNED, "Analysten stufen ab"));
        hint = informed.hints(watched(price("101", "101"))).getFirst();
        assertEquals("dreht nach −8,4 %", hint.text());
        assertEquals("−8,4 % in einer Woche, hat gedreht. Grund: Analysten stufen ab. Einschätzung: einen Blick wert: fängt sich.", hint.detail());
        falls.tell();
        assertEquals(List.of(), informed.hints(watched(price("101", "101"))));
    }

    @Test void aFreshPatternIsNamed() {
        var bars = Watching.bars(TODAY.minusDays(1));
        var pattern = new WatchFigures.Pattern("Doppelboden", "Danach steigt der Kurs oft.", TODAY.minusDays(1), "");
        WatchFigures figures = WatchFigures.of(bars, List.of(pattern), EVENING.toInstant()).orElseThrow();
        WatchHint hint = source.hints(new Watched(Watching.ENTRY, null, figures, null, List.of(), EVENING)).getFirst();
        assertEquals("Doppelboden erkannt", hint.text());
        assertEquals("Doppelboden im Tageschart, vollendet gestern. Danach steigt der Kurs oft.", hint.detail());
        assertEquals(List.of(), source.hints(new Watched(Watching.ENTRY, null, figures, null, List.of(), EVENING.plusDays(9))), "an old one is not news");
    }
}
