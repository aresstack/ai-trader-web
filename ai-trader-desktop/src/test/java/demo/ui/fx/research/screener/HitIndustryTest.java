package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The two industry columns of the screener list, on the synthetic sector board. */
class HitIndustryTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);

    @Test void aHitShowsItsIndustryAndTheGapOfTheSectorComparison() {
        SectorBoards boards = new SectorBoards(new DemoSectorBoard(CLOCK), CLOCK);
        // Nothing loaded yet: the columns stay empty and no source is contacted for them.
        assertSame(HitIndustry.NONE, HitIndustry.of(boards, DemoSectorBoard.LAGGARD));

        boards.refresh(DemoSectorBoard.UNIVERSE);
        HitIndustry laggard = HitIndustry.of(boards, DemoSectorBoard.LAGGARD.toLowerCase());
        assertEquals("Halbleiter", laggard.industry());
        assertEquals(0, new BigDecimal("-3.5").compareTo(laggard.points()));
        assertEquals("−3,5 PP", laggard.gap());
        assertTrue(laggard.detail().contains("Aktie −4,00 %") && laggard.detail().contains("Branche −0,50 %"), laggard.detail());
        assertTrue(laggard.detail().contains("Beispieldaten"), "the tooltip names the board's source");

        // A stock without a day return has an industry but no invented gap.
        HitIndustry silent = HitIndustry.of(boards, DemoSectorBoard.MISSING_RETURN);
        assertTrue(!silent.industry().isEmpty());
        assertNull(silent.points());
        assertEquals("k. A.", silent.gap());

        assertSame(HitIndustry.NONE, HitIndustry.of(boards, "UNKNOWN"));
        assertSame(HitIndustry.NONE, HitIndustry.of(new SectorBoards(SectorBoardPort.unavailable("keine Quelle"), CLOCK), DemoSectorBoard.LAGGARD));
    }
}
