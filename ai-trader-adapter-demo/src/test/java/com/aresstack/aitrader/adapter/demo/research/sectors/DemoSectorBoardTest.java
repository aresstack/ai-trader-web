package com.aresstack.aitrader.adapter.demo.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class DemoSectorBoardTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T08:00:00Z"), ZoneOffset.UTC);

    @Test void isDeterministicSyntheticAndHoldsTheReferenceCases() {
        SectorBoard board = new DemoSectorBoard(CLOCK).load(DemoSectorBoard.UNIVERSE);
        assertEquals(board, new DemoSectorBoard(CLOCK).load(DemoSectorBoard.UNIVERSE));
        assertTrue(board.synthetic());
        assertTrue(board.stocks().stream().allMatch(stock -> stock.name().startsWith("Demo ") && stock.symbol().startsWith("D")));
        assertTrue(board.stocks().size() > 100);
        assertEquals(11, board.groups().stream().filter(group -> group.level() == GroupLevel.SECTOR).count());
        assertEquals(LocalDate.of(2026, 12, 21), board.benchmark(ReturnPeriod.DAY).orElseThrow().session());

        assertEquals(0, new BigDecimal("-4").compareTo(board.stock(DemoSectorBoard.LAGGARD).orElseThrow().performance(ReturnPeriod.DAY).orElseThrow().percent()));
        assertEquals(0, new BigDecimal("-0.5").compareTo(board.group(GroupLevel.INDUSTRY, "Halbleiter").orElseThrow().performance(ReturnPeriod.DAY).orElseThrow().percent()));
        assertEquals(0, new BigDecimal("-4.5").compareTo(board.group(GroupLevel.INDUSTRY, "Spielwaren").orElseThrow().performance(ReturnPeriod.DAY).orElseThrow().percent()));
        assertTrue(board.stock(DemoSectorBoard.MISSING_RETURN).orElseThrow().returns().isEmpty());
        assertNull(board.stock(DemoSectorBoard.MISSING_CAP).orElseThrow().marketCap());
        assertEquals(board.stock("DSW1").orElseThrow().company(), board.stock(DemoSectorBoard.SECOND_CLASS).orElseThrow().company());
        assertTrue(DemoSectorBoard.hits(board).contains(DemoSectorBoard.LAGGARD));
        assertTrue(DemoSectorBoard.events(board).next(board.stocks().getFirst().symbol(), LocalDate.of(2026, 12, 22)).isPresent());
    }
}
