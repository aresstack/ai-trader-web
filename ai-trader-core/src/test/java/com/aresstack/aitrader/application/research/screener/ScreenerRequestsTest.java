package com.aresstack.aitrader.application.research.screener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScreenerRequestsTest {
    /** S6-09: a run that ends after the user switched profiles must not replace the new profile's result. */
    @Test void resultOfAnAbandonedProfileIsStale() {
        ScreenerRequests requests = new ScreenerRequests();
        requests.select("a");
        ScreenerRequests.Ticket slow = requests.begin("a");
        requests.select("b");
        assertFalse(requests.current(slow));
        ScreenerRequests.Ticket next = requests.begin("b");
        assertTrue(requests.current(next));
    }

    @Test void onlyTheNewestRequestOfAProfileCounts() {
        ScreenerRequests requests = new ScreenerRequests();
        requests.select("a");
        ScreenerRequests.Ticket first = requests.begin("a");
        ScreenerRequests.Ticket second = requests.begin("a");
        assertFalse(requests.current(first));
        assertTrue(requests.current(second));
    }
}
