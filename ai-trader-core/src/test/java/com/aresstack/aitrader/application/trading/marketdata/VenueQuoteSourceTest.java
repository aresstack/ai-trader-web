package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aresstack.aitrader.application.trading.marketdata.FakeData.live;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VenueQuoteSourceTest {
    private static final InstrumentRef STOCK = new InstrumentRef("TEST-S", "TESTS1", "", "Test Getränke Inc.");
    private static final UnderlyingRequest REQUEST = UnderlyingRequest.of(new UnderlyingId("TEST-UL"), STOCK);

    /** Venues that answer only when somebody opens the gate in front of them. */
    private static final class SlowData extends FakeData {
        private final Map<String, CountDownLatch> gates = new ConcurrentHashMap<>();
        private final CountDownLatch answered = new CountDownLatch(1);

        @Override public QuoteSnapshot quote(Listing listing) {
            CountDownLatch gate = gates.get(listing.exchangeId());
            if (gate == null) return super.quote(listing);
            gate.countDown();
            try {
                if (!gate.await(5, TimeUnit.SECONDS)) return QuoteSnapshot.unavailable(listing, "allein gefragt");
                answered.countDown();
                return super.quote(listing);
            } catch (InterruptedException stopped) {
                throw new IllegalStateException("Abruf abgebrochen.", stopped);
            }
        }
    }

    private final SlowData data = new SlowData();

    @Test void allVenuesAreAskedAtTheSameTime() {
        CountDownLatch together = new CountDownLatch(3);
        for (String venue : List.of("XETRA", "TGT", "STU")) {
            data.quote(STOCK, venue, "EUR", live("99.98", 2), live("100.02", 2), null);
            data.gates.put(venue, together);
        }
        List<PriceCandidate> found = new VenueQuoteSource(data).candidates(REQUEST);
        assertTrue(found.stream().allMatch(PriceCandidate::available), "none was asked alone");
        assertEquals(List.of("venue:TEST-S.XETRA", "venue:TEST-S.TGT", "venue:TEST-S.STU"), found.stream().map(PriceCandidate::sourceId).toList(), "in the order of the venues");
    }

    @Test void aSilentVenueHoldsNobodyUp() throws InterruptedException {
        data.quote(STOCK, "SILENT", "EUR", live("99.98", 2), live("100.02", 2), null);
        data.quote(STOCK, "XETRA", "EUR", live("99.98", 2), live("100.02", 2), null);
        CountDownLatch silent = new CountDownLatch(2);
        data.gates.put("SILENT", silent);
        long before = System.nanoTime();
        List<PriceCandidate> found = new VenueQuoteSource(data, Duration.ofMillis(200)).candidates(REQUEST);
        assertTrue(Duration.ofNanos(System.nanoTime() - before).toMillis() < 3000, "not as long as the venue takes");
        assertFalse(found.get(0).available());
        assertEquals("Der Handelsplatz antwortet nicht.", found.get(0).note());
        assertTrue(found.get(1).available());
        silent.countDown();
        assertTrue(data.answered.await(5, TimeUnit.SECONDS), "it may still answer; an interrupted question could cut the connection of all others");
    }

    @Test void aVenueThatFailsSaysWhy() {
        FakeData failing = new FakeData() {
            @Override public QuoteSnapshot quote(Listing listing) {
                throw new IllegalStateException("keine Verbindung");
            }
        };
        failing.quote(STOCK, "XETRA", "EUR", null, null, null);
        assertEquals("Kurs nicht lesbar: keine Verbindung", new VenueQuoteSource(failing).candidates(REQUEST).getFirst().note());
    }
}
