package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint.Symbol;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static com.aresstack.aitrader.application.watchlist.Watching.texts;
import static com.aresstack.aitrader.application.watchlist.Watching.watched;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceHintsTest {
    private final PriceHints source = new PriceHints(null, null, null);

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
        assertEquals("nahe am Jahrestief", hints(price("80.9", "81")).getFirst().text());
        assertEquals(List.of(), hints(price("85", "85")));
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
