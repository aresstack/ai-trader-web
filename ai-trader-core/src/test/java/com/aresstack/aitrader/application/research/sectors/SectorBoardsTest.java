package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** A failing or empty source never clears the last valid board and never throws (acceptance T14, core part). */
class SectorBoardsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T08:00:00Z"), ZoneOffset.UTC);

    private static SectorBoard board(String percent) {
        return new SectorBoard("sp500", "S&P 500", "Test", "Fixture", Instant.parse("2026-12-21T22:00:00Z"), true, null, null, Map.of(),
                List.of(new SectorGroup(GroupLevel.SECTOR, "Testsektor", null,
                        Map.of(ReturnPeriod.DAY, PeriodReturn.price(percent, LocalDate.of(2026, 12, 21))), null, null)), List.of());
    }

    private static SectorBoardPort port(AtomicReference<Object> answer) {
        return new SectorBoardPort() {
            @Override public String name() {
                return "Testquelle";
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                if (answer.get() instanceof RuntimeException failure) throw failure;
                return (SectorBoard) answer.get();
            }
        };
    }

    @Test void t14_failureKeepsTheLastValidBoardAndWarns() {
        AtomicReference<Object> answer = new AtomicReference<>(board("-0.5"));
        SectorBoards boards = new SectorBoards(port(answer), CLOCK);
        List<SectorBoards.View> seen = new ArrayList<>();
        boards.observe(seen::add);

        SectorBoards.View first = boards.refresh(MarketUniverse.SP500);
        assertEquals(SectorBoards.State.CURRENT, first.state());
        assertNull(first.warning());

        answer.set(new IllegalStateException("Zugriff abgelehnt (HTTP 403)."));
        SectorBoards.View failed = assertDoesNotThrow(() -> boards.refresh(MarketUniverse.SP500));
        assertEquals(SectorBoards.State.KEPT, failed.state());
        assertSame(first.board(), failed.board(), "the last valid board stays");
        assertTrue(failed.warning().contains("HTTP 403") && failed.warning().contains("letzte gültige Stand"), failed.warning());
        assertEquals(2, seen.size());
        assertEquals(10, boards.age(MarketUniverse.SP500).orElseThrow().toHours());
    }

    @Test void t14_dynamicallyEmptyAnswerDoesNotReplaceValidData() {
        AtomicReference<Object> answer = new AtomicReference<>(board("-0.5"));
        SectorBoards boards = new SectorBoards(port(answer), CLOCK);
        SectorBoard valid = boards.refresh(MarketUniverse.SP500).board();
        answer.set(new SectorBoard("sp500", "S&P 500", "Test", "Fixture", Instant.now(), true, null, null, Map.of(), List.of(), List.of()));
        SectorBoards.View view = boards.refresh(MarketUniverse.SP500);
        assertEquals(SectorBoards.State.KEPT, view.state());
        assertSame(valid, view.board());
        assertTrue(view.warning().contains("keine Daten"), view.warning());
    }

    @Test void t14_withoutAnySourceTheViewIsUnavailableNotBroken() {
        SectorBoards boards = new SectorBoards(SectorBoardPort.unavailable("Keine Quelle für Branchendaten angebunden."), CLOCK);
        SectorBoards.View view = boards.refresh(MarketUniverse.SP500);
        assertEquals(SectorBoards.State.UNAVAILABLE, view.state());
        assertTrue(view.current().isEmpty());
        assertEquals("Keine Quelle für Branchendaten angebunden.", view.warning());
        assertEquals(SectorBoards.State.UNAVAILABLE, boards.view(MarketUniverse.DAX).state());
    }

    @Test void aBrokenListenerDoesNotStopTheOthers() {
        SectorBoards boards = new SectorBoards(port(new AtomicReference<>(board("1"))), CLOCK);
        List<SectorBoards.View> seen = new ArrayList<>();
        boards.observe(view -> {
            throw new IllegalStateException("view broke");
        });
        boards.observe(seen::add);
        boards.refresh(MarketUniverse.SP500);
        assertEquals(1, seen.size());
    }

    @Test void focusKeepsPeriodUniverseAndSelectionAcrossViews() {
        MarketFocus focus = new MarketFocus();
        List<MarketFocus.State> seen = new ArrayList<>();
        focus.observe(seen::add);
        focus.period(ReturnPeriod.WEEK);
        focus.stock("TESTA", GroupLevel.INDUSTRY, "Testchips");
        focus.stock("TESTA", GroupLevel.INDUSTRY, "Testchips");
        assertEquals(2, seen.size(), "no event without a change");
        assertEquals(new MarketFocus.State(MarketUniverse.SP500, ReturnPeriod.WEEK, GroupLevel.INDUSTRY, "Testchips", "TESTA"), focus.state());
        focus.universe(MarketUniverse.DAX);
        assertNull(focus.state().symbol(), "a new universe clears the selection that belonged to the old one");
        assertEquals(ReturnPeriod.WEEK, focus.state().period());
    }
}
