package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The source hands out a few reports at a time, the newest first; older ones are asked for until a day is reached. */
class InsiderTradesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Instrument SHARE = new Instrument("DEMO1", "Demo AG", "TST", "USD");

    /** A company whose insiders report every ten days; two reports are handed out at a time. */
    private static final class Portions implements InsiderTradesPort {
        private final List<Integer> days;
        private int asked;
        private boolean broken;

        private Portions(int reports) {
            days = IntStream.rangeClosed(1, reports).map(number -> number * 10).boxed().toList();
        }

        @Override public String provider() {
            return "test";
        }

        @Override public String label() {
            return "Testquelle";
        }

        @Override public List<InsiderTransaction> load(String symbol, Set<String> known) {
            asked++;
            if (broken) throw new IllegalStateException("HTTP 503");
            return days.stream().filter(day -> !known.contains("F" + day)).limit(2).map(day -> new InsiderTransaction("F" + day, 1, symbol, "Test A", "1", "Director", InsiderTransactionType.PURCHASE, "P",
                    BigDecimal.TEN, BigDecimal.TEN, null, "USD", null, TODAY.minusDays(day), TODAY.minusDays(day).atTime(20, 0).toInstant(ZoneOffset.UTC), "", false, null, false)).toList();
        }
    }

    private static InsiderTrades trades(Portions source) {
        return new InsiderTrades(source, null, instrument -> new SymbolMatch("DEMO", true, "Test"), Clock.fixed(NOW, ZoneOffset.UTC), null);
    }

    @Test void olderReportsAreAskedForUntilTheDayIsReached() {
        Portions source = new Portions(20);
        InsiderTrades trades = trades(source);
        List<Integer> told = new ArrayList<>();
        InsiderTrades.Result result = trades.loadBackTo(SHARE, TODAY.minusDays(60), () -> true, further -> told.add(further.ledger().lines().size())).orElseThrow();
        assertTrue(result.reaches(TODAY.minusDays(60)));
        assertEquals(List.of(4, 6, 8), told, "one report from before the day is needed to be sure that none is missing");
        assertEquals(4, source.asked);
        assertFalse(result.reaches(TODAY.minusDays(80)), "a report of that very day may have a neighbour");

        source.asked = 0;
        trades.loadBackTo(SHARE, TODAY.minusDays(60), () -> true, further -> told.add(0));
        assertEquals(0, source.asked, "what is there is not asked for again");
    }

    @Test void readingEndsWhereTheSourceHasNoMore() {
        Portions source = new Portions(3);
        List<Integer> told = new ArrayList<>();
        InsiderTrades.Result result = trades(source).loadBackTo(SHARE, TODAY.minusDays(365), () -> true, further -> told.add(further.ledger().lines().size())).orElseThrow();
        assertEquals(3, result.ledger().lines().size());
        assertEquals(List.of(3), told);
        assertEquals(3, source.asked, "the last round has brought nothing new");
    }

    @Test void aCompanyWithVeryManyReportsEndsAsWell() {
        Portions source = new Portions(100);
        InsiderTrades.Result result = trades(source).loadBackTo(SHARE, TODAY.minusDays(365), () -> true, further -> { }).orElseThrow();
        assertFalse(result.reaches(TODAY.minusDays(365)));
        assertTrue(source.asked < 10, source.asked + " questions");
    }

    @Test void readingStopsWhenNobodyWantsItAnyMoreOrTheSourceFails() {
        Portions source = new Portions(20);
        InsiderTrades trades = trades(source);
        assertEquals(2, trades.loadBackTo(SHARE, TODAY.minusDays(365), () -> false, further -> { }).orElseThrow().ledger().lines().size());
        assertEquals(1, source.asked);
        source.broken = true;
        InsiderTrades.Result stale = trades.loadBackTo(SHARE, TODAY.minusDays(365), () -> true, further -> { }).orElseThrow();
        assertEquals(NewsSourceState.Status.STALE, stale.state().status());
        assertEquals(2, stale.ledger().lines().size(), "what is known stays");
        assertEquals(2, source.asked);
        assertEquals(Optional.empty(), new InsiderTrades(source, null, null, Clock.systemUTC(), null).loadBackTo(SHARE, TODAY, () -> true, further -> { }), "without a symbol nothing is asked");
    }
}
