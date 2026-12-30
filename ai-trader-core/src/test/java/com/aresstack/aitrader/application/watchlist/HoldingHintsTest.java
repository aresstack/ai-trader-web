package com.aresstack.aitrader.application.watchlist;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoldingHintsTest {
    private final HoldingHints hints = new HoldingHints();
    private final Watched value = Watching.watched(Watching.price("110", "100"));

    @Test void aHeldValueSaysHowManyPiecesAndHowTheyStand() {
        hints.held(Map.of("DEMO", new HoldingHints.Holding(d("25"), d("100"), "USD")));
        WatchHint hint = hints.hints(value).getFirst();
        assertEquals("im Depot, +10 %", hint.text(), "how it stands is what one wants to know at a glance");
        assertTrue(hint.detail().startsWith("Du hältst 25 Stück, gekauft zu im Mittel 100"), hint.detail());
        assertTrue(hint.detail().contains("+10"), hint.detail());
        assertFalse(hint.attention(), "a holding alone is no reason to look");
    }

    @Test void pricesOfTwoCurrenciesAreNotHeldAgainstEachOther() {
        hints.held(Map.of("DEMO", new HoldingHints.Holding(d("2.5"), d("90"), "EUR")));
        assertEquals("im Depot", hints.hints(value).getFirst().text());
        String detail = hints.hints(value).getFirst().detail();
        assertTrue(detail.contains("2,5 Stück"), detail);
        assertFalse(detail.contains("der Kurs steht"), detail);
    }

    @Test void nothingIsSaidAboutWhatIsNotHeld() {
        assertEquals(List.of(), hints.hints(value));
        hints.held(Map.of("OTHER", new HoldingHints.Holding(d("1"), null, "USD"), "DEMO", new HoldingHints.Holding(d("0"), null, "USD")));
        assertEquals(List.of(), hints.hints(value), "a position of nothing is none");
    }

    @Test void aNewPositionIsAnnouncedOnce() {
        AtomicInteger told = new AtomicInteger();
        hints.onChange(told::incrementAndGet);
        Map<String, HoldingHints.Holding> depot = Map.of("DEMO", new HoldingHints.Holding(d("1"), null, "USD"));
        hints.held(depot);
        hints.held(Map.copyOf(depot));
        assertEquals(1, told.get());
    }
}
