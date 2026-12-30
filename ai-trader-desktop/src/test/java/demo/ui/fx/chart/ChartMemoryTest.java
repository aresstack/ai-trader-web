package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChartMemoryTest {
    private static final Listing LISTING = new Listing(new ListingId("DE0008469008.IX"), "DE0008469008", "IX", "Index", "XXP", BigDecimal.ONE);
    private static final Instant START = Instant.parse("2026-12-28T08:00:00Z");

    @AfterEach void forget() {
        ChartMemory.get().install(null);
    }

    private static List<Candle> candles(int count) {
        List<Candle> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            result.add(new Candle(START.plusSeconds(i * 60L), new BigDecimal("26320.8008"), new BigDecimal("26326.4004"),
                    new BigDecimal("26320.6992"), new BigDecimal("26326.4004"), new BigDecimal("10100")));
        }
        return result;
    }

    @Test void recallsWhatAChartShowedLastForItsListingRangeAndInterval(@TempDir Path home) {
        ChartMemory memory = ChartMemory.get();
        memory.install(home);
        var state = new ChartMemory.State(LISTING, "GERMANY DAX(TR)  846900", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE,
                null, candles(512), Instant.parse("2026-12-28T16:51:00Z"), new java.math.BigDecimal("26351.20"),
                java.time.LocalDate.of(2026, 12, 23));
        memory.remember(state);
        memory.flush();
        assertEquals(state, memory.recall("DE0008469008.IX", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).orElseThrow(),
                "prices come back digit for digit");
        assertTrue(memory.recall("DE0008469008.IX", ChartRange.TODAY, AggregationPeriod.FIVE_MINUTES).isEmpty(), "another interval");
        assertTrue(memory.recall("DE0007100000.XETR", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).isEmpty(), "another listing");
    }

    @Test void theNewestStateOfAChartWinsAndTheDeliveredIntervalIsKept(@TempDir Path home) {
        ChartMemory memory = ChartMemory.get();
        memory.install(home);
        memory.remember(new ChartMemory.State(LISTING, "DAX", ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES, null, candles(10), START));
        memory.remember(new ChartMemory.State(LISTING, "DAX", ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES,
                AggregationPeriod.ONE_HOUR, candles(20), START.plusSeconds(60)));
        memory.flush();
        var recalled = memory.recall("DE0008469008.IX", ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES).orElseThrow();
        assertEquals(20, recalled.candles().size());
        assertEquals(AggregationPeriod.ONE_HOUR, recalled.delivered());
    }

    @Test void whoKnowsOnlyTheInstrumentLearnsWhereItWasShownLast(@TempDir Path home) throws Exception {
        ChartMemory memory = ChartMemory.get();
        assertTrue(memory.lastVenue("DE000DEMO001", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).isEmpty(), "no place");
        memory.install(home.resolve("not-there-yet"));
        assertTrue(memory.lastVenue("DE000DEMO001", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).isEmpty());
        memory.install(home);
        for (String venue : List.of("XETR", "TGT", "FRA")) {
            Listing listing = new Listing(new ListingId("DE000DEMO001." + venue), "DE000DEMO001", venue, venue, "EUR", null);
            memory.remember(new ChartMemory.State(listing, "Demo AG", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, null, candles(3), START));
        }
        memory.remember(new ChartMemory.State(new Listing(new ListingId("DE000DEMO0011.XETR"), "DE000DEMO0011", "XETR", "Xetra", "EUR", null),
                "Demo 11", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, null, candles(3), START));
        memory.flush();
        Files.setLastModifiedTime(home.resolve("DE000DEMO001.XETR-TODAY-1m.json"), FileTime.from(START));
        Files.setLastModifiedTime(home.resolve("DE000DEMO001.TGT-TODAY-1m.json"), FileTime.from(START.plusSeconds(60)));
        Files.setLastModifiedTime(home.resolve("DE000DEMO001.FRA-TODAY-1m.json"), FileTime.from(START.plusSeconds(30)));
        assertEquals("DE000DEMO001.TGT", memory.lastVenue("DE000DEMO001", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).orElseThrow());
        assertTrue(memory.lastVenue("DE000DEMO001", ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY).isEmpty(), "another range");
    }

    @Test void withoutAPlaceOrWithAnUnreadableFileNothingIsRecalled(@TempDir Path home) throws Exception {
        ChartMemory memory = ChartMemory.get();
        memory.remember(new ChartMemory.State(LISTING, "DAX", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, null, candles(3), START));
        assertTrue(memory.recall("DE0008469008.IX", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).isEmpty());
        memory.install(home);
        Files.writeString(home.resolve("DE0008469008.IX-TODAY-1m.json"), "{ not json");
        assertTrue(memory.recall("DE0008469008.IX", ChartRange.TODAY, AggregationPeriod.ONE_MINUTE).isEmpty());
    }
}
