package demo.ui.fx.panel;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.depth.MarketDepthBook;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarketDepthPanelTest {
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "Test", "EUR", null);

    @Test void pairsSidesRowByRowAndLeavesTheShorterSideEmpty() {
        MarketDepth depth = new MarketDepthBook(listing).apply(new MarketDepthUpdate.Snapshot(
                List.of(BookEntry.priced(BookSide.BID, BigDecimal.TEN, BigDecimal.ONE),
                        BookEntry.priced(BookSide.BID, BigDecimal.ONE, BigDecimal.ONE)),
                List.of(BookEntry.priced(BookSide.ASK, BigDecimal.valueOf(11), BigDecimal.ONE)),
                "realtime", Instant.EPOCH));
        List<MarketDepthPanel.Line> lines = MarketDepthPanel.lines(depth);
        assertEquals(2, lines.size());
        assertNotNull(lines.get(0).side(BookSide.ASK));
        assertNotNull(lines.get(1).side(BookSide.BID));
        assertNull(lines.get(1).side(BookSide.ASK));
        assertTrue(MarketDepthPanel.lines(MarketDepth.pending(listing)).isEmpty());
    }
}
