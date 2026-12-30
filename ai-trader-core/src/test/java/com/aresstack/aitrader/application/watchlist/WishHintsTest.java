package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.watchlist.WatchHint.Symbol;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WishHintsTest {
    private static final Instant LAST_WEEK = EVENING.minusDays(7).toInstant(), THIS_MORNING = EVENING.withHour(9).toInstant();

    private final WishHints source = new WishHints(new PersonalBook(new SecurityNotes(SecurityNotes.Store.inMemory(), Clock.systemUTC()),
            new WishPrices(WishPrices.Store.inMemory()), null, Clock.systemUTC()));

    private static Watched waiting(MarketDataSnapshot price, String wish, String from, Instant set) {
        return waiting(price, wish, "USD", from, set, 1.0);
    }

    /** @param move how far the price moves on a usual day, in percent; null while unknown */
    private static Watched waiting(MarketDataSnapshot price, String wish, String currency, String from, Instant set, Double move) {
        WishPrice wanted = new WishPrice(Watching.ISIN, "Demo Corp", d(wish), currency, from == null ? null : d(from), set);
        WatchFigures known = Watching.figures(TODAY.minusDays(1));
        WatchFigures figures = move == null ? null : new WatchFigures(known.newest(), known.before(), known.weeks(), null, move, List.of(), known.readAt());
        return new Watched(Watching.ENTRY, price, figures, null, new Personal("", wanted, false), List.of(), EVENING);
    }

    private List<WatchHint> hints(Watched value) {
        return source.hints(value);
    }

    @Test void aPriceThatFallsToTheWishAsksForAttention() {
        WatchHint hint = hints(waiting(price("98.20", "101"), "98.5", "110", LAST_WEEK)).getFirst();
        assertEquals("Wunschkurs erreicht", hint.text());
        assertEquals("Der Kurs ist auf 98,20 $ gefallen und hat deinen Wunschkurs von 98,50 $ erreicht.", hint.detail());
        assertEquals(Symbol.WISH, hint.symbol());
        assertTrue(hint.attention());
        assertEquals("Der Kurs ist auf 121,00 $ gestiegen und hat deinen Wunschkurs von 120,00 $ erreicht.",
                hints(waiting(price("121", "118"), "120", "110", LAST_WEEK)).getFirst().detail());
    }

    @Test void theNextDayItIsNoNewsAnyMore() {
        WatchHint hint = hints(waiting(price("95", "98"), "98.5", "110", LAST_WEEK)).getFirst();
        assertEquals("unter Wunschkurs", hint.text());
        assertEquals("Der Kurs steht bei 95,00 $, 3,6 % unter deinem Wunschkurs von 98,50 $.", hint.detail());
        assertFalse(hint.attention(), "it has been there for days");
        assertEquals("über Wunschkurs", hints(waiting(price("121", "121"), "120", "110", LAST_WEEK)).getFirst().text());
        assertEquals("Der Kurs steht bei 98,50 $ und damit an deinem Wunschkurs von 98,50 $.",
                hints(waiting(price("98.5", "98"), "98.5", "110", LAST_WEEK)).getFirst().detail());
        assertEquals("Wunschkurs erreicht", hints(waiting(price("98", "97"), "98.5", "99", THIS_MORNING)).getFirst().text(),
                "noted down today, so yesterday says nothing");
    }

    @Test void aShortVisitCountsAsWell() {
        MarketDataSnapshot turned = price("101", "102", "98.40", "103", null, EVENING.toInstant());
        WatchHint hint = hints(waiting(turned, "98.5", "110", LAST_WEEK)).getFirst();
        assertEquals("Wunschkurs erreicht", hint.text());
        assertEquals("Der Kurs war heute schon bei 98,40 $ und hat deinen Wunschkurs von 98,50 $ erreicht. Jetzt steht er bei 101,00 $.", hint.detail());
        assertTrue(hint.attention());
        assertEquals(List.of(), hints(waiting(turned, "98.5", "101", THIS_MORNING)), "nobody knows whether it was there before the wish or after it");
        ZonedDateTime saturday = EVENING.plusDays(3);
        Watched weekend = waiting(price("101", "102", "98.40", "103", null, EVENING.plusDays(2).toInstant()), "98.5", "110", LAST_WEEK);
        assertEquals("Der Kurs war gestern schon bei 98,40 $ und hat deinen Wunschkurs von 98,50 $ erreicht. Zuletzt stand er bei 101,00 $.",
                hints(weekend.withPrice(weekend.price(), saturday)).getFirst().detail());
    }

    @Test void nearIsWhatThePriceMakesUpOnAUsualDay() {
        WatchHint hint = hints(waiting(price("100", "101"), "98.5", "110", LAST_WEEK)).getFirst();
        assertEquals("Wunschkurs nah, 1,5 %", hint.text());
        assertEquals("Bis zu deinem Wunschkurs von 98,50 $ fehlen noch 1,5 %.", hint.detail(), "a quiet value does not often go that far in a day");
        assertTrue(hint.attention());
        assertEquals(List.of(), hints(waiting(price("100", "101"), "97.5", "110", LAST_WEEK)));
        WatchHint lively = hints(waiting(price("100", "101"), "97.5", "USD", "110", LAST_WEEK, 2.8)).getFirst();
        assertEquals("Bis zu deinem Wunschkurs von 97,50 $ fehlen noch 2,5 %. So weit bewegt sich der Kurs an einem üblichen Tag.", lively.detail());
        assertEquals(List.of(), hints(waiting(price("100", "101"), "96", "USD", "110", LAST_WEEK, 6.0)), "or half of the list would be near every day");
        assertEquals("Wunschkurs nah, 1,5 %", hints(waiting(price("100", "101"), "98.5", "USD", "110", LAST_WEEK, null)).getFirst().text());
    }

    @Test void onlyWhatCanBeComparedIsCompared() {
        assertEquals(List.of(), hints(waiting(null, "98.5", "110", LAST_WEEK)));
        assertEquals(List.of(), hints(waiting(price("98", "101"), "98.5", "EUR", "110", LAST_WEEK, 1.0)), "euros and dollars");
        assertEquals(List.of(), source.hints(Watching.watched(price("98", "101"))), "nobody waits for anything");
    }

    @Test void withoutAPriceAtTheBeginningTheDayBeforeTellsTheSide() {
        assertEquals("Der Kurs ist auf 98,20 $ gefallen und hat deinen Wunschkurs von 98,50 $ erreicht.",
                hints(waiting(price("98.20", "101"), "98.5", null, LAST_WEEK)).getFirst().detail());
        assertEquals("Wunschkurs erreicht", hints(waiting(price("100", "101"), "100", "100", LAST_WEEK)).getFirst().text(),
                "whoever wishes for the price of the moment wants to buy there");
    }

    @Test void theNearestStandsFirstAndOneThatIsThereBeforeAll() {
        List<WishWay> ways = new ArrayList<>(List.of(way("80"), way("105"), way("101"), way("90")));
        ways.add(waiting(null, "50", "60", LAST_WEEK).wish().orElseThrow());
        ways.sort(null);
        assertEquals(List.of("101", "105", "90", "80", "50"), ways.stream().map(way -> way.wish().price().toPlainString()).toList(),
                "reached from above at 100, then five, ten and twenty percent; nothing is known about the last one");
    }

    private static WishWay way(String wish) {
        String from = wish.equals("101") ? "110" : "100";
        return waiting(price("100", "102"), wish, from, LAST_WEEK).wish().orElseThrow();
    }

    @Test void aWishIsAPriceAboveZero() {
        assertEquals("Der Wunschkurs muss größer als null sein.", org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new WishPrice("X", "", BigDecimal.ZERO, "EUR", null, LAST_WEEK)).getMessage());
    }
}
