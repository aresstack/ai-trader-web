package com.aresstack.aitrader.application.watchlist;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static com.aresstack.aitrader.application.watchlist.Watching.watched;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WatchSummaryTest {
    private static WatchSummary of(String... changes) {
        return WatchSummary.of(Arrays.stream(changes).map(change -> watched(change == null ? null : price(change, "100"))).toList());
    }

    @Test void countsBothSidesAndNamesTheirLeaders() {
        WatchSummary summary = of("103", "101", "100", "98", null);
        assertEquals("2 steigen, 1 fällt, im Mittel +0,5 %", summary.text());
        assertEquals("2 steigen, 1 fällt, Ø +0,5 %", summary.brief());
        assertEquals("▲ 2  ▼ 1  Ø +0,5 %", summary.signs());
        assertEquals(5, summary.values());
        assertEquals(4, summary.priced());
        assertEquals("Demo Corp +3 %", summary.strongest().text());
        assertEquals("Demo Corp −2 %", summary.weakest().text());
    }

    @Test void saysOnlyWhatThereIsToSay() {
        assertEquals("Noch kein Wert auf der Liste", of().text());
        assertEquals("1 Wert", of((String) null).text());
        assertEquals("2 Werte", of(null, null).text());
        assertEquals("1 steigt", of("104").text());
        assertEquals("1 steigt", of("104").signs());
        assertEquals("alle unverändert, im Mittel ±0 %", of("100", "100").text());
        assertNull(of("104").weakest());
        WatchHint hint = new WatchHint(WatchHint.TODAY, WatchHint.Symbol.DATE, "Zahlen heute", "");
        assertEquals(1, WatchSummary.of(List.of(watched(null).withHints(List.of(hint)), watched(null))).urgent());
    }
}
