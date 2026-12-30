package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WishOfferTest {
    private static List<String> offered(Watched value) {
        return WishOffer.below(value).stream().map(offer -> offer.label() + " " + offer.price().stripTrailingZeros().toPlainString()).toList();
    }

    /** @param low  the lowest close of the last four weeks */
    private static Watched value(MarketDataSnapshot price, String low, Double move) {
        WatchFigures known = Watching.figures(TODAY.minusDays(1));
        return new Watched(Watching.ENTRY, price, new WatchFigures(known.newest(), known.before(), List.of(d("104"), d(low), d("105")), null, move, List.of(),
                known.readAt()), null, List.of(), EVENING);
    }

    @Test void theLowsOfTheValueStandBesideTheNextRoundMark() {
        // The lowest price of the 52 weeks was 80.
        assertEquals(List.of("Vier-Wochen-Tief 101.2", "Runde Marke 100", "Jahrestief 80"), offered(value(price("106.40", "106"), "101.2", 1.8)), "the nearest one first");
    }

    @Test void whatSaysNearlyTheSameIsOfferedOnce() {
        assertEquals(List.of("Vier-Wochen-Tief 100.1", "−5 % 97.28", "Jahrestief 80"), offered(value(price("102.40", "102"), "100.1", 1.8)),
                "a round mark right below the low says nothing new");
        assertEquals(List.of("Runde Marke 100", "−5 % 97.28", "Jahrestief 80"), offered(value(price("102.40", "102"), "102.3", 1.8)),
                "a low the price is at already is none to wait for");
    }

    @Test void aStepIsWorthMoreThanTheUsualBackAndForth() {
        assertEquals(List.of("−5 % 1.33", "Runde Marke 1.3"), offered(new Watched(Watching.ENTRY, price("1.40", "1.5"), null, null, List.of(), EVENING)));
        WatchFigures known = Watching.figures(TODAY.minusDays(1));
        WatchFigures warrant = new WatchFigures(known.newest(), null, List.of(), null, 12.0, List.of(), known.readAt());
        assertEquals(List.of("Runde Marke 1.3", "−30 % 0.98"), offered(new Watched(Watching.ENTRY, price("1.40", "1.5"), warrant, null, List.of(), EVENING)));
    }

    @Test void withoutAPriceThereIsNothingToOffer() {
        assertEquals(List.of(), offered(Watched.of(Watching.ENTRY, null)));
    }
}
