package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class TimeAndSalesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 18, 10, 17, 42, 0, BERLIN);

    @Test void windowsStartAtLocalMinuteOrMidnight() {
        assertEquals(ZonedDateTime.of(2026, 12, 18, 10, 7, 0, 0, BERLIN).toInstant(), TimeAndSalesWindow.TEN_MINUTES.start(NOW));
        assertEquals(ZonedDateTime.of(2026, 12, 18, 9, 17, 0, 0, BERLIN).toInstant(), TimeAndSalesWindow.SIXTY_MINUTES.start(NOW));
        assertEquals(Instant.parse("2026-12-17T23:00:00Z"), TimeAndSalesWindow.TODAY.start(NOW));
        assertEquals(Instant.parse("2026-12-16T23:00:00Z"), TimeAndSalesWindow.SINCE_YESTERDAY.start(NOW));
    }

    @Test void followRequestsTheWindowWithTheWidgetLimit() {
        AtomicReference<TickHistoryRequest> requested = new AtomicReference<>();
        TimeAndSales timeAndSales = new TimeAndSales((listing, request, onSnapshot, onError) -> {
            requested.set(request);
            return () -> { };
        }, Clock.fixed(NOW.toInstant(), BERLIN));
        Listing listing = new Listing(new ListingId("SYNTH.X"), "SYNTH", "X", "Synth", "EUR", null);
        timeAndSales.follow(listing, TimeAndSalesWindow.TODAY, snapshot -> { }, error -> { }).close();
        assertEquals(new TickHistoryRequest(Instant.parse("2026-12-17T23:00:00Z"), 2000), requested.get());
    }
}
