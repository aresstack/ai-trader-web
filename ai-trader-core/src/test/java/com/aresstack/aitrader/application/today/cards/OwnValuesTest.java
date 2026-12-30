package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Watchlist;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnValuesTest {
    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02", CALL = "XX000000DE04", SHARE = "XX000000US01";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");

    OwnValuesTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
        market.add(CALL, "Demo Call 120", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
    }

    private static List<String> names(List<OwnValues.Own> values) {
        return values.stream().map(value -> value.instrument().name()).toList();
    }

    @Test
    void theDepotComesFirstAndEachSecurityOnce() {
        DepotSource depot = () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position(BETA, 5, 10), TodayMarket.position(CALL, 5, 1),
                TodayMarket.position(ALPHA, 0, 10)), List.of(), List.of(), null));
        Watchlist index = new Watchlist("i", "DAX", market.watchlist("x", ALPHA).entries(), new IndexWatchlistLink("DE0008469008", "DAX", market.now, market.now));
        Map<String, Underlyings.Behind> behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), null, null));
        OwnValues own = new OwnValues(() -> List.of(index, market.watchlist("Meine", SHARE, BETA)), depot, DepotSource.none(), market.instruments(),
                (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
        OwnValues.Values values = own.values();
        // A sold position is none any more, and the shares of an index are not the user's own.
        assertEquals(List.of("Demo Beta AG", "Demo Call 120", "Demo Chip Corp."), names(values.own()));
        assertEquals(List.of("Demo Beta AG", "Demo Chip Corp."), names(values.subjects()));
        assertTrue(values.keys().containsAll(List.of(BETA, SHARE, "I-" + SHARE)));
        assertEquals("DAX", own.standIn().orElseThrow().index());
        assertEquals(List.of("Demo Alpha AG"), names(own.standIn().orElseThrow().shares()));
    }

    @Test
    void whatIsPractisedWithIsFollowedButNotCalledADepotsOwn() {
        DepotSource depot = () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position(BETA, 5, 10)), List.of(), List.of(), null));
        // The practice account names its securities itself; the broker need not know them.
        Instrument unknown = new Instrument("I-XX0000009999", "Demo Übung AG", "", "EUR", "XX0000009999", "", null, List.of("ETR"));
        DepotSource practice = () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position("XX0000009999", 5, 10), TodayMarket.position(BETA, 1, 10)),
                List.of(), List.of(new TodayInstruments.Found(unknown, market.listings.get(ALPHA))), null));
        OwnValues.Values values = new OwnValues(() -> List.of(market.watchlist("Meine", ALPHA)), depot, practice, market.instruments(), Underlyings.none()).values();
        assertEquals(List.of("Demo Beta AG", "Demo Übung AG", "Demo Alpha AG"), names(values.own()));
        assertEquals(List.of(true, false, false), values.own().stream().map(OwnValues.Own::held).toList());
        assertFalse(values.pending());
    }

    @Test
    void anUnknownPositionIsLeftOutUntilItIsFound() {
        DepotSource depot = () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position("XX0000009999", 5, 10)), List.of(), List.of(), null));
        assertTrue(new OwnValues(List::of, depot, DepotSource.none(), market.instruments(), Underlyings.none()).values().own().isEmpty());
        List<Runnable> waiting = new ArrayList<>();
        OwnValues later = new OwnValues(List::of, () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position(ALPHA, 5, 10)), List.of(), List.of(), null)),
                DepotSource.none(), new TodayInstruments(market.overview, null, waiting::add, market.nanos::get), Underlyings.none());
        assertTrue(later.values().pending());
        List.copyOf(waiting).forEach(Runnable::run);
        assertEquals(List.of("Demo Alpha AG"), names(later.values().own()));
    }

    @Test
    void onlyAFewTasksRunAtTheSameTime() {
        List<Runnable> handed = new ArrayList<>();
        FewAtATime few = new FewAtATime(handed::add, 2);
        List<Integer> done = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            int number = i;
            few.execute(() -> {
                done.add(number);
                if (number == 1) throw new IllegalStateException("fällt aus");
            });
        }
        assertEquals(2, handed.size());
        handed.get(0).run();
        assertEquals(List.of(0, 1, 2, 3, 4), done);
        handed.get(1).run();
        few.execute(() -> done.add(5));
        assertEquals(3, handed.size());
    }
}
