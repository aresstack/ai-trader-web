package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WatchFiguresTest {
    private final WatchFigures figures = Watching.figures(TODAY.minusDays(1));

    @Test void readsRangeLineVolumeAndUsualMoveFromDailyPrices() {
        PriceRange year = figures.rangeBefore(TODAY).orElseThrow();
        assertEquals(d("80"), year.low());
        assertEquals(LocalDate.of(2026, 5, 4), year.lowOn());
        assertEquals(d("130"), year.high());
        assertTrue(year.wholeYear(TODAY));
        assertEquals(20, figures.weeks().size(), "four weeks of trading");
        assertEquals(d("1000000"), figures.volume());
        assertEquals(1.0, figures.move(), 0.02);
        assertEquals(1.8, figures.volumeRatio(d("1800000")).orElseThrow(), 1e-9);
        assertTrue(figures.volumeRatio(null).isEmpty());
        assertTrue(WatchFigures.of(List.of(), List.of(), Instant.EPOCH).isEmpty());
    }

    @Test void aDayIsJudgedByWhatWasKnownBeforeIt() {
        DailyBar low = new DailyBar(TODAY, d("79"), d("79"), d("78"), d("78.5"), null);
        List<DailyBar> bars = new java.util.ArrayList<>(Watching.bars(TODAY.minusDays(1)));
        bars.add(low);
        WatchFigures running = WatchFigures.of(bars, List.of(), Instant.EPOCH).orElseThrow();
        assertEquals(d("80"), running.rangeBefore(TODAY).orElseThrow().low(), "today's own low does not count against today");
        assertEquals(d("78"), running.rangeBefore(TODAY.plusDays(1)).orElseThrow().low(), "but it does tomorrow");
        assertEquals(d("77"), running.range(TODAY, d("77"), null).low(), "a newer price widens the range");
        assertEquals(TODAY, running.range(TODAY, d("77"), null).lowOn());
    }

    @Test void theLastPriceEndsTheLineOfFourWeeks() {
        List<java.math.BigDecimal> tomorrow = figures.weeksWith(TODAY, d("105"));
        assertEquals(21, tomorrow.size());
        assertEquals(d("105"), tomorrow.getLast());
        List<java.math.BigDecimal> sameDay = figures.weeksWith(TODAY.minusDays(1), d("105"));
        assertEquals(20, sameDay.size(), "a price of the newest day replaces its close");
        assertEquals(d("105"), sameDay.getLast());
        assertEquals(figures.weeks(), figures.weeksWith(TODAY, null));
    }

    @Test void theLastCloseStandsInUntilAPriceComes() {
        MarketDataSnapshot price = figures.remembered(Watching.NEW_YORK);
        assertEquals(figures.newest().close(), price.last().orElseThrow().price());
        assertEquals(figures.weeks().get(18), price.previousClose().orElseThrow(), "the close of the day before");
        Watched value = Watching.watched(price);
        assertTrue(value.remembered());
        assertEquals(TODAY.minusDays(1), value.session(), "it is a price of its own day, not of today");
        assertFalse(value.today());
        assertFalse(Watching.watched(Watching.price("100", "99")).remembered());

        WatchFigures single = WatchFigures.of(Watching.bars(TODAY).subList(0, 1), List.of(), Instant.EPOCH).orElseThrow();
        assertTrue(single.remembered(Watching.NEW_YORK).previousClose().isEmpty(), "one day has no day before");
    }

    @Test void aYoungSecurityHasNoYear() {
        List<DailyBar> few = Watching.bars(TODAY).subList(0, 5).stream()
                .map(bar -> new DailyBar(bar.session(), bar.open(), bar.high(), bar.low(), bar.close(), null)).toList();
        WatchFigures young = WatchFigures.of(few, List.of(), Instant.EPOCH).orElseThrow();
        assertFalse(young.rangeBefore(TODAY).orElseThrow().wholeYear(few.getLast().session()));
        assertNull(young.volume(), "no volume, no usual volume");
        assertNull(young.move(), "five days do not tell what is usual");
        WatchFigures single = WatchFigures.of(few.subList(0, 1), List.of(), Instant.EPOCH).orElseThrow();
        assertTrue(single.rangeBefore(few.getFirst().session()).isEmpty());
        assertEquals(d("99"), single.rangeBefore(TODAY).orElseThrow().low());
    }
}
